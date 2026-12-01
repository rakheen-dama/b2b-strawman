package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Phase 95 678A (§20.3.1.7, ADR-405): the account list — closed accounts on request, one fixed
 * order, at most one default, the masked number — and a closed account's reads and writes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustAccountListIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;

  /** ACTIVE before CLOSED, the primary first, banking before investment, opened date, then id. */
  @Test
  void theOrderIsFixed_andClosedAccountsFollowOnRequest() throws Exception {
    var firm = firm("org_tal_order");
    firm.account("5 investment, opened first", "INVESTMENT", null, "2023-01-01");
    firm.account("1 primary, opened last", "SECTION_86", true, "2026-05-01");
    var sameDayA = firm.account("same day", "GENERAL", false, "2025-02-01");
    var sameDayB = firm.account("same day", "GENERAL", false, "2025-02-01");
    firm.account("2 banking, opened earlier", "GENERAL", false, "2025-01-01");
    var closedLater = firm.account("7 closed, opened later", "GENERAL", false, "2025-01-02");
    var closedFirst = firm.account("6 closed, opened first", "GENERAL", false, "2022-01-01");
    firm.close(closedLater).andExpect(status().isOk());
    firm.close(closedFirst).andExpect(status().isOk());
    // PostgreSQL orders uuids bytewise — the order of their lowercase text (not UUID.compareTo)
    boolean aFirst = sameDayA.toString().compareTo(sameDayB.toString()) < 0;
    var lower = aFirst ? sameDayA : sameDayB;
    var higher = aFirst ? sameDayB : sameDayA;

    firm.list(true)
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$[*].accountName")
                .value(
                    contains(
                        "1 primary, opened last",
                        "2 banking, opened earlier",
                        "same day",
                        "same day",
                        "5 investment, opened first",
                        "6 closed, opened first",
                        "7 closed, opened later")))
        .andExpect(jsonPath("$[2].id").value(lower.toString()))
        .andExpect(jsonPath("$[3].id").value(higher.toString()))
        .andExpect(jsonPath("$[5].status").value("CLOSED"))
        .andExpect(jsonPath("$[5].closedDate").isNotEmpty());
    firm.list(false)
        .andExpect(jsonPath("$", hasSize(5)))
        .andExpect(jsonPath("$[?(@.status == 'CLOSED')]").isEmpty());
    // Without the parameter: ACTIVE only, as before
    mockMvc
        .perform(get("/api/trust-accounts").with(firm.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(5)));
  }

  @Test
  void exactlyOneRowIsTheDefault_thePrimaryElseTheFirstOpenBankingAccount() throws Exception {
    var firm = firm("org_tal_default");
    firm.account("Investment", "INVESTMENT", null, "2023-01-01");
    var later = firm.account("Later", "GENERAL", false, "2025-06-01");
    firm.account("Earlier", "SECTION_86", false, "2025-01-01");

    for (boolean includeClosed : new boolean[] {false, true}) {
      firm.list(includeClosed)
          .andExpect(jsonPath("$[?(@.isDefault == true)].accountName").value(contains("Earlier")));
    }
    firm.makePrimary(later, null).andExpect(status().isOk());
    firm.list(true)
        .andExpect(jsonPath("$[?(@.isDefault == true)].accountName").value(contains("Later")))
        .andExpect(jsonPath("$[?(@.isPrimary == true)].accountName").value(contains("Later")));
  }

  @Test
  void withNoOpenBankingAccount_noRowIsTheDefault() throws Exception {
    var firm = firm("org_tal_no_default");
    firm.account("Investment", "INVESTMENT", null);
    var only = firm.account("Only", "GENERAL", null);
    firm.close(only).andExpect(status().isOk());

    firm.list(true)
        .andExpect(jsonPath("$", hasSize(2)))
        .andExpect(jsonPath("$[?(@.isDefault == true)]").isEmpty())
        .andExpect(jsonPath("$[?(@.isPrimary == true)]").isEmpty());
  }

  @Test
  void everyRowCarriesTheMaskedNumber_nullWhenTooShort() throws Exception {
    var firm = firm("org_tal_masked");
    var account = firm.account("Account", "GENERAL", null);
    firm.account(account).andExpect(jsonPath("$.accountNumberLast4").value("4821"));
    firm.update(account, "{\"accountNumber\":\" 9999 \"}").andExpect(status().isOk());
    firm.list(false).andExpect(jsonPath("$[0].accountNumberLast4").isEmpty());
  }

  @Test
  void aClosedAccountIsStillRead_andTakesNoWrite() throws Exception {
    var firm = firm("org_tal_closed");
    var approver =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, firm.orgId(), "user_tal_appr", "tal_appr@test.com", "Tal", "owner"));
    var books = fixture.tenant(firm.schema(), firm.orgId(), firm.ownerId());
    var account = books.freshAccount(false);
    var client = books.newClient("History");
    books.deposit(account, client, "100.00");
    var payment = books.requestPayment(account, client, "100.00");
    books.approve(account, payment, approver, Expected.cashbookAndClient("-100.00"));
    firm.close(account).andExpect(status().isOk());

    var path = "/api/trust-accounts/" + account;
    firm.account(account)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"));
    for (var read : new String[] {"/client-ledgers", "/transactions", "/integrity"}) {
      mockMvc.perform(get(path + read).with(firm.owner())).andExpect(status().isOk());
    }

    firm.update(account, "{\"notes\":\"x\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot update trust account"))
        .andExpect(jsonPath("$.detail").value("Account is closed and cannot be modified"));
    mockMvc
        .perform(
            post(path + "/transactions/deposit")
                .with(TestJwtFactory.ownerJwt(firm.orgId(), "user_tal_appr"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clientId":"%s","matterId":"%s","amount":1.00,"reference":"TAL-1",
                     "description":"Deposit","transactionDate":"2026-03-01"}
                    """
                        .formatted(client.id(), client.matter())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot record deposit"))
        .andExpect(jsonPath("$.detail").value("Trust account is closed"));
  }

  private TestTrustFirm firm(String orgId) throws Exception {
    return TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
  }
}
