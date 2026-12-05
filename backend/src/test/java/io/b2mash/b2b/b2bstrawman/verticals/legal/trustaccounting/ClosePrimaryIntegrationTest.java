package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Phase 95 678A (FD-5, ADR-404): closing the primary trust account — the only other open banking
 * account is promoted, two or more need a choice first, none leaves the firm without a primary.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosePrimaryIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void theOnlyOtherOpenBankingAccountIsPromoted_andAudited() throws Exception {
    var firm = firm("org_cp_promote");
    var primary = firm.account("Old primary", "GENERAL", true);
    var next = firm.account("Next", "SECTION_86", false);
    // Neither an investment account nor a closed banking account is a successor
    firm.account("Investment", "INVESTMENT", null);
    var closed = firm.account("Closed", "GENERAL", false);
    firm.close(closed).andExpect(status().isOk());

    firm.closeCheck(primary)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canClose").value(true))
        .andExpect(jsonPath("$.wasPrimary").value(true))
        .andExpect(jsonPath("$.successor.required").value(false))
        .andExpect(jsonPath("$.successor.activeBankingAccounts").value(1))
        .andExpect(jsonPath("$.successor.promotes.id").value(next.toString()))
        .andExpect(jsonPath("$.successor.promotes.label").value("Next · ••••4821"))
        .andExpect(jsonPath("$.blockers").isEmpty())
        // RG-a rule (c): a never-reconciled account warns (never a blocker); its wording is
        // TrustAccountCloseGuardIntegrationTest's
        .andExpect(jsonPath("$.warnings.length()").value(1));
    assertThat(primaries(firm)).as("the check changes nothing").containsExactly("Old primary");

    firm.close(primary)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.isPrimary").value(false))
        .andExpect(jsonPath("$.isDefault").value(false));

    assertThat(primaries(firm)).containsExactly("Next");
    firm.account(next)
        .andExpect(jsonPath("$.isPrimary").value(true))
        .andExpect(jsonPath("$.isDefault").value(true));
    assertThat(audits(firm, "trust_account.primary_changed", next))
        .singleElement()
        .satisfies(
            details ->
                assertThat(details)
                    .contains("\"from_account_id\": \"" + primary + "\"")
                    .contains("\"to_account_name\": \"Next\"")
                    .contains("\"reason\": \"closed_previous_primary\""));
    assertThat(audits(firm, "trust_account.closed", primary))
        .singleElement()
        .satisfies(details -> assertThat(details).contains("\"was_primary\": true"));
  }

  @Test
  void twoOrMoreOtherOpenBankingAccounts_needASuccessorFirst() throws Exception {
    var firm = firm("org_cp_successor");
    var primary = firm.account("Old primary", "GENERAL", true);
    var second = firm.account("Second", "GENERAL", false);
    firm.account("Third", "SECTION_86", false);

    firm.closeCheck(primary)
        .andExpect(jsonPath("$.canClose").value(false))
        .andExpect(jsonPath("$.successor.required").value(true))
        .andExpect(jsonPath("$.successor.activeBankingAccounts").value(2))
        .andExpect(jsonPath("$.successor.promotes").isEmpty())
        .andExpect(jsonPath("$.blockers").isEmpty());
    firm.close(primary)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.status").value(409))
        .andExpect(jsonPath("$.code").value("PRIMARY_NEEDS_SUCCESSOR"))
        .andExpect(jsonPath("$.activeBankingAccounts").value(2))
        .andExpect(jsonPath("$.title").value("Choose a new primary account first"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "This is the primary account and 2 other banking accounts are open. Make one of"
                        + " them primary, then close this one."));
    assertThat(primaries(firm)).containsExactly("Old primary");

    // With a successor chosen it is a plain close
    firm.makePrimary(second, primary).andExpect(status().isOk());
    firm.close(primary).andExpect(status().isOk());
    assertThat(primaries(firm)).containsExactly("Second");
    assertThat(audits(firm, "trust_account.closed", primary))
        .singleElement()
        .satisfies(details -> assertThat(details).contains("\"was_primary\": false"));
  }

  @Test
  void closingTheLastBankingAccount_leavesNoPrimaryAndNoDefault() throws Exception {
    var firm = firm("org_cp_last");
    var primary = firm.account("Only", "GENERAL", true);
    firm.account("Investment", "INVESTMENT", null);

    firm.closeCheck(primary)
        .andExpect(jsonPath("$.canClose").value(true))
        .andExpect(jsonPath("$.successor.required").value(false))
        .andExpect(jsonPath("$.successor.activeBankingAccounts").value(0))
        .andExpect(jsonPath("$.successor.promotes").isEmpty());
    firm.close(primary).andExpect(status().isOk());

    assertThat(primaries(firm)).isEmpty();
    firm.list(true)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[?(@.isDefault == true)]").isEmpty());
  }

  @Test
  void closingTheFirmsOnlyAccount_theDashboardHasNoTrustAccount() throws Exception {
    var firm = firm("org_cp_dashboard");
    var primary = firm.account("Only", "GENERAL", true);
    firm.close(primary).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/dashboard/trust-position").with(firm.owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("No trust account"))
        .andExpect(jsonPath("$.detail").value("No open trust banking account has been configured"));
  }

  // --- helpers ---

  private TestTrustFirm firm(String orgId) throws Exception {
    return TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
  }

  private List<String> primaries(TestTrustFirm firm) {
    return jdbc.queryForList(
        "SELECT account_name FROM \"%s\".trust_accounts WHERE is_primary".formatted(firm.schema()),
        String.class);
  }

  private List<String> audits(TestTrustFirm firm, String eventType, UUID accountId) {
    return jdbc.queryForList(
        ("SELECT details::text FROM \"%s\".audit_events WHERE event_type = ? AND entity_id = ?"
                + " ORDER BY occurred_at")
            .formatted(firm.schema()),
        String.class,
        eventType,
        accountId);
  }
}
