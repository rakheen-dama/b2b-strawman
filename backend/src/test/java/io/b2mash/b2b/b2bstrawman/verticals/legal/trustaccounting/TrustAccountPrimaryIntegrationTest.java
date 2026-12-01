package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Phase 95 678A (ADR-404): who becomes the firm's primary trust account when one is opened, and
 * moving the flag. A duplicate or stale primary is a 409, never a 500 (HB-6). Each case has a firm
 * of its own.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustAccountPrimaryIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void theFirstBankingAccountIsPrimaryByDefault_theSecondIsNot() throws Exception {
    var firm = firm("org_tap_defaults");

    // An investment account neither takes nor fills the slot
    firm.create("Investment", "INVESTMENT", null, "2026-01-01")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.isPrimary").value(false))
        .andExpect(jsonPath("$.isDefault").value(false));
    firm.create("First", "GENERAL", null, "2026-01-01")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.isPrimary").value(true))
        .andExpect(jsonPath("$.isDefault").value(true))
        .andExpect(jsonPath("$.accountNumberLast4").value("4821"));
    var second =
        firm.create("Second", "GENERAL", null, "2026-01-01")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.isPrimary").value(false))
            .andExpect(jsonPath("$.isDefault").value(false))
            .andReturn();

    assertThat(primaries(firm)).containsExactly("First");
    assertThat(
            audits(
                firm, "trust_account.created", UUID.fromString(TestEntityHelper.extractId(second))))
        .singleElement()
        .satisfies(details -> assertThat(details).contains("\"is_primary\": false"));
  }

  @Test
  void anExplicitFalseIsHonoured_andTheNextAccountFillsTheEmptySlot() throws Exception {
    var firm = firm("org_tap_explicit_false");

    var first = firm.account("Declined", "GENERAL", false);
    firm.account(first)
        .andExpect(jsonPath("$.isPrimary").value(false))
        // No primary: the default rule picks the first open banking account
        .andExpect(jsonPath("$.isDefault").value(true));
    assertThat(primaries(firm)).isEmpty();

    firm.create("Next", "GENERAL", null, "2026-01-01")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.isPrimary").value(true));
    assertThat(primaries(firm)).containsExactly("Next");
  }

  @Test
  void aSecondExplicitPrimary_isRefused409() throws Exception {
    var firm = firm("org_tap_duplicate");
    firm.account("First", "GENERAL", true);

    for (var type : List.of("GENERAL", "SECTION_86")) {
      firm.create("Second", type, true, "2026-01-01")
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.status").value(409))
          .andExpect(jsonPath("$.code").value("PRIMARY_EXISTS"))
          .andExpect(jsonPath("$.title").value("This firm already has a primary trust account"))
          .andExpect(
              jsonPath("$.detail")
                  .value(
                      "Create the account without \"Set as primary\", then use Make primary on"
                          + " it."));
    }
    assertThat(primaries(firm)).containsExactly("First");
  }

  @Test
  void aSection86AccountCanBePrimary_anInvestmentAccountCannot() throws Exception {
    var firm = firm("org_tap_types");

    firm.create("Investment", "INVESTMENT", true, "2026-01-01")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Investment accounts can't be primary"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "Only a trust banking account (general or section 86) can be the primary"
                        + " account."));
    var section86 = firm.account("Section 86", "SECTION_86", true);
    firm.account(section86).andExpect(jsonPath("$.isPrimary").value(true));

    var investment = firm.account("Investment", "INVESTMENT", null);
    firm.makePrimary(investment, section86)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Investment accounts can't be primary"))
        .andExpect(jsonPath("$.detail").value("Investment accounts can't be primary."));
    assertThat(primaries(firm)).containsExactly("Section 86");
  }

  @Test
  void makePrimaryMovesTheFlag_auditsIt_andIsIdempotent() throws Exception {
    var firm = firm("org_tap_make_primary");
    var first = firm.account("First", "GENERAL", true);
    var second = firm.account("Second", "SECTION_86", false);

    firm.makePrimary(second, first)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(second.toString()))
        .andExpect(jsonPath("$.isPrimary").value(true))
        .andExpect(jsonPath("$.isDefault").value(true));
    assertThat(primaries(firm)).containsExactly("Second");
    assertThat(audits(firm, "trust_account.primary_changed", second))
        .singleElement()
        .satisfies(
            details ->
                assertThat(details)
                    .contains("\"from_account_id\": \"" + first + "\"")
                    .contains("\"from_account_name\": \"First\"")
                    .contains("\"to_account_id\": \"" + second + "\"")
                    .contains("\"to_account_name\": \"Second\"")
                    .contains("\"reason\": \"user\""));

    // Already primary, even from the stale page: 200, nothing changes and nothing is audited
    firm.makePrimary(second, first)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isPrimary").value(true));
    assertThat(audits(firm, "trust_account.primary_changed", second)).hasSize(1);
  }

  @Test
  void makePrimaryFromAStalePage_isRefused409_andAClosedTargetIs400() throws Exception {
    var firm = firm("org_tap_stale");
    var first = firm.account("First", "GENERAL", true);
    var second = firm.account("Second", "GENERAL", false);
    var third = firm.account("Third", "GENERAL", false);
    firm.makePrimary(second, first).andExpect(status().isOk());

    assertPrimaryChanged(firm.makePrimary(third, first));
    assertThat(primaries(firm)).containsExactly("Second");

    firm.close(third).andExpect(status().isOk());
    firm.makePrimary(third, second)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("A closed account can't be primary"))
        .andExpect(jsonPath("$.detail").value("A closed account can't be primary."));

    // The first primary of a firm without one: no "from" account
    var empty = firm("org_tap_stale_none");
    var only = empty.account("Only", "GENERAL", false);
    empty.makePrimary(only, null).andExpect(status().isOk());
    assertThat(audits(empty, "trust_account.primary_changed", only))
        .singleElement()
        .satisfies(details -> assertThat(details).doesNotContain("from_account_id"));
  }

  /** Null = "there was none" (§20.4.1, D-41): a page that saw no primary is stale once one is. */
  @Test
  void expectingNoPrimary_isRefused409_onceThereIsOne() throws Exception {
    var firm = firm("org_tap_expect_none");
    var b = firm.account("B", "GENERAL", false);
    var c = firm.account("C", "GENERAL", false);

    // Both users saw a firm without a primary
    firm.makePrimary(b, null).andExpect(status().isOk());
    assertPrimaryChanged(firm.makePrimary(c, null));
    assertThat(primaries(firm)).containsExactly("B");

    // The same target is still idempotent, and an omitted field is the same as null
    firm.makePrimary(b, null).andExpect(status().isOk());
    assertPrimaryChanged(
        mockMvc.perform(
            post("/api/trust-accounts/" + c + "/make-primary")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")));
    assertThat(primaries(firm)).containsExactly("B");
    assertThat(audits(firm, "trust_account.primary_changed", b)).hasSize(1);
    assertThat(audits(firm, "trust_account.primary_changed", c)).isEmpty();
  }

  /** The other way round: the page showed a primary and there is none any more. */
  @Test
  void expectingAPrimary_isRefused409_whenThereIsNone() throws Exception {
    var firm = firm("org_tap_expect_gone");
    var gone = firm.account("Gone", "GENERAL", true);
    firm.close(gone).andExpect(status().isOk());
    var b = firm.account("B", "GENERAL", false);

    assertPrimaryChanged(firm.makePrimary(b, gone));
    assertThat(primaries(firm)).isEmpty();
  }

  @Test
  void managingThePrimaryNeedsManageTrust() throws Exception {
    var firm = firm("org_tap_capability");
    var account = firm.account("First", "GENERAL", false);
    TestMemberHelper.syncMember(
        mockMvc, firm.orgId(), "user_tap_member", "tap_member@test.com", "Tap Member", "member");
    var member = TestJwtFactory.memberJwt(firm.orgId(), "user_tap_member");

    mockMvc
        .perform(
            post("/api/trust-accounts/" + account + "/make-primary")
                .with(member)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));
    mockMvc
        .perform(get("/api/trust-accounts/" + account + "/close-check").with(member))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));
    assertThat(primaries(firm)).isEmpty();
  }

  // --- helpers ---

  private TestTrustFirm firm(String orgId) throws Exception {
    return TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
  }

  private static void assertPrimaryChanged(ResultActions result) throws Exception {
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.status").value(409))
        .andExpect(jsonPath("$.code").value("PRIMARY_CHANGED"))
        .andExpect(jsonPath("$.title").value("The primary account has changed"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "Someone else changed the primary trust account. Reload to see the current"
                        + " primary."));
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
