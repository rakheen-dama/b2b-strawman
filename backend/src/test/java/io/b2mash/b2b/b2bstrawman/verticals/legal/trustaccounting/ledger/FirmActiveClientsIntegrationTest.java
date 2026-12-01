package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * D-133: the trust dashboard's "Active Clients" figure counts clients across every trust account of
 * the firm, not only the primary one. A client is active on an account under the D-126 rule (the
 * client-ledgers list's "Non-zero balances only": general balance ≠ 0, or s86(4) money placed from
 * that account); firm-wide the figure is the number of distinct clients active on at least one
 * account — a client with money on two accounts counts once, and a client whose money is invested
 * in s86(4) is counted through its funding account, not again through the investment account.
 *
 * <p>Account scope matches the firm-wide tiles beside the card ({@code
 * TrustBooksService.firmPosition}): every trust account of the firm, open or closed.
 *
 * <p>Three trust banking accounts (one closed) and one s86(4) investment account in this test's own
 * tenant, seeded through the posting, investment and account services (TrustBooksFixture).
 * Read-only after setup.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FirmActiveClientsIntegrationTest {
  private static final String ORG_ID = "org_firm_active_clients_test";
  private static final String OWNER_SUB = "user_fac_owner";
  private static final String APPROVER_SUB = "user_fac_approver";
  private static final String NO_TRUST_SUB = "user_fac_no_trust";
  private static final String NO_MODULE_ORG_ID = "org_firm_active_clients_nomod";
  private static final String NO_MODULE_OWNER_SUB = "user_fac_nomod_owner";
  private static final String ENDPOINT = "/api/trust-active-clients";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TrustAccountRepository trustAccountRepository;

  private TrustBooksFixture.Tenant books;
  private UUID first;
  private UUID second;
  private UUID investmentAccount;
  private UUID closed;

  /** R1 000 on the first account only. */
  private TrustBooksFixture.Client onlyFirst;

  /** R1 000 on the second account only — the client the primary-only card missed. */
  private TrustBooksFixture.Client onlySecond;

  /** R500 on the first account and R700 on the second: counted once. */
  private TrustBooksFixture.Client onBoth;

  /** R20 000 deposited on the second account, all of it placed in s86(4): general R0 there. */
  private TrustBooksFixture.Client invested;

  /** R300 deposited on the first account and paid out: R0 everywhere, not counted. */
  private TrustBooksFixture.Client settled;

  /**
   * Paid R200 on the second account it never held (posted straight through the posting service,
   * past the sufficiency check): R200 in debit, a non-zero balance under D-126.
   */
  private TrustBooksFixture.Client inDebit;

  /**
   * R100 in credit on an account closed while another client there is R100 in debit (closed before
   * the 678A close guard, which refuses that): still holds money on a trust account of the firm.
   */
  private TrustBooksFixture.Client closedInCredit;

  /** R100 in debit on the closed account. */
  private TrustBooksFixture.Client closedInDebit;

  @BeforeAll
  void setup() throws Exception {
    var schema =
        provisioningService.provisionTenant(ORG_ID, "Firm Active Clients Org", null).schemaName();
    var ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER_SUB, "fac_owner@test.com", "FAC Owner", "owner"));
    // Single-approval mode refuses self-approval: a second owner approves
    var approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, APPROVER_SUB, "fac_approver@test.com", "FAC Approver", "owner"));
    var noTrustId =
        TestMemberHelper.syncMember(
            mockMvc, ORG_ID, NO_TRUST_SUB, "fac_no_trust@test.com", "FAC No Trust", "member");
    var owner = TestJwtFactory.ownerJwt(ORG_ID, OWNER_SUB);
    assignRole(owner, noTrustId, createCustomRole(owner, "FAC No Trust Role", "VIEW_LEGAL"));
    fixture.enableTrustModule(schema);
    books = fixture.tenant(schema, ORG_ID, ownerId);

    first = books.freshAccount(false);
    second = books.freshAccount(false);
    investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);

    onlyFirst = books.newClient("OnlyFirst");
    books.deposit(first, onlyFirst, "1000.00");

    onlySecond = books.newClient("OnlySecond");
    books.deposit(second, onlySecond, "1000.00");

    onBoth = books.newClient("OnBoth");
    books.deposit(first, onBoth, "500.00");
    books.deposit(second, onBoth, "700.00");

    invested = books.newClient("Invested");
    books.deposit(second, invested, "20000.00");
    var placed = books.requestPlacement(second, investmentAccount, invested, "20000.00");
    books.approvePlacement(
        second,
        Expected.cashbookAndClient("-20000.00"),
        investmentAccount,
        Expected.cashbookAndInvestment("20000.00"),
        placed.depositTransactionId(),
        approverId);

    settled = books.newClient("Settled");
    books.deposit(first, settled, "300.00");
    var payment = books.requestPayment(first, settled, "300.00");
    books.approve(first, payment, approverId, Expected.cashbookAndClient("-300.00"));

    inDebit = books.newClient("InDebit");
    books.postDirect(second, "PAYMENT", "200.00", inDebit);

    closed = books.freshAccount(false);
    closedInCredit = books.newClient("ClosedInCredit");
    books.deposit(closed, closedInCredit, "100.00");
    closedInDebit = books.newClient("ClosedInDebit");
    books.postDirect(closed, "PAYMENT", "100.00", closedInDebit);
    // An account closed before the close guard existed (678A): the service now refuses to close it
    // while a client holds money on it, so the status is written straight to the (non-primary) row.
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET status = 'CLOSED', closed_date = ? WHERE id = ?"
            .formatted(schema),
        books.today(),
        closed);

    // A tenant without the trust module, for the module guard
    provisioningService.provisionTenant(NO_MODULE_ORG_ID, "Firm Active Clients No Module", null);
    TestMemberHelper.syncMember(
        mockMvc,
        NO_MODULE_ORG_ID,
        NO_MODULE_OWNER_SUB,
        "fac_nomod@test.com",
        "FAC NoMod Owner",
        "owner");
  }

  @Test
  void countsDistinctClientsActiveOnAnyTrustAccount() throws Exception {
    mockMvc
        .perform(get(ENDPOINT).with(TestJwtFactory.ownerJwt(ORG_ID, OWNER_SUB)))
        .andExpect(status().isOk())
        // onlyFirst, onlySecond, onBoth (once), invested (via its funding account), inDebit, and
        // the two on the closed account
        .andExpect(jsonPath("$.activeClients").value(7));
  }

  @Test
  void isTheDistinctUnionOfEveryAccountsNonZeroList_notThePrimaryAccountsCount() throws Exception {
    var onFirst = nonZeroListIds(first);
    var onSecond = nonZeroListIds(second);
    var onInvestmentAccount = nonZeroListIds(investmentAccount);
    var onClosed = nonZeroListIds(closed);

    // The per-account lists (D-126) the firm-wide figure is built from
    assertThat(onFirst).containsExactlyInAnyOrder(id(onlyFirst), id(onBoth));
    assertThat(onSecond)
        .containsExactlyInAnyOrder(id(onlySecond), id(onBoth), id(invested), id(inDebit));
    // Nothing is placed from an investment account, and its CLIENT_INVESTMENT rows are not general
    // balances: the invested client is counted through its funding account only
    assertThat(onInvestmentAccount).isEmpty();
    assertThat(onClosed).containsExactlyInAnyOrder(id(closedInCredit), id(closedInDebit));

    var accounts = books.read(trustAccountRepository::findAll);
    assertThat(accounts)
        .extracting(TrustAccount::getId)
        .containsExactlyInAnyOrder(first, second, investmentAccount, closed);
    assertThat(accounts)
        .filteredOn(a -> a.getId().equals(closed))
        .extracting(TrustAccount::getStatus)
        .containsExactly(TrustAccountStatus.CLOSED);
    var everyAccount = new HashSet<String>();
    for (var account : accounts) {
      everyAccount.addAll(nonZeroListIds(account.getId()));
    }
    assertThat(everyAccount)
        .containsExactlyInAnyOrder(
            id(onlyFirst),
            id(onlySecond),
            id(onBoth),
            id(invested),
            id(inDebit),
            id(closedInCredit),
            id(closedInDebit))
        .doesNotContain(id(settled));
    assertThat(activeClients()).isEqualTo(everyAccount.size());
    // The old card read one account: 2 on the first, 4 on the second
    assertThat(activeClients()).isGreaterThan(onFirst.size()).isGreaterThan(onSecond.size());
  }

  @Test
  void requiresViewTrustAndTheTrustModule() throws Exception {
    mockMvc
        .perform(get(ENDPOINT).with(TestJwtFactory.memberJwt(ORG_ID, NO_TRUST_SUB)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get(ENDPOINT).with(TestJwtFactory.ownerJwt(NO_MODULE_ORG_ID, NO_MODULE_OWNER_SUB)))
        .andExpect(status().isForbidden());
  }

  // --- helpers ---

  private static String id(TrustBooksFixture.Client client) {
    return client.id().toString();
  }

  private long activeClients() throws Exception {
    String body =
        mockMvc
            .perform(get(ENDPOINT).with(TestJwtFactory.ownerJwt(ORG_ID, OWNER_SUB)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return ((Number) JsonPath.read(body, "$.activeClients")).longValue();
  }

  /** The client ids on an account's "Non-zero balances only" list — every page in one. */
  private Set<String> nonZeroListIds(UUID account) throws Exception {
    String body =
        mockMvc
            .perform(
                get("/api/trust-accounts/" + account + "/client-ledgers")
                    .param("nonZeroOnly", "true")
                    .param("size", "100")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER_SUB)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<String> ids = JsonPath.read(body, "$.content[*].clientId");
    assertThat(((Number) JsonPath.read(body, "$.page.totalElements")).intValue())
        .isEqualTo(ids.size());
    return ids.stream().collect(Collectors.toSet());
  }

  private String createCustomRole(JwtRequestPostProcessor owner, String name, String capability)
      throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(owner)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"%s","description":"Test role","capabilities":["%s"]}"""
                            .formatted(name, capability)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private void assignRole(JwtRequestPostProcessor owner, String member, String roleId)
      throws Exception {
    mockMvc
        .perform(
            put("/api/members/" + member + "/role")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}".formatted(roleId)))
        .andExpect(status().isOk());
  }
}
