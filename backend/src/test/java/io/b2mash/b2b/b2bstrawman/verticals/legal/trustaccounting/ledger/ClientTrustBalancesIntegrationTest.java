package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.ProblemDetailAssertions;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustBalancesService.AccountActivity;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

/**
 * {@code GET /api/clients/{clientId}/trust-balances} (Phase 95 681A, §20.3.4.1, ADR-406): what the
 * firm holds in trust for a client, one row per account, general and section 86(4) invested on the
 * account it was placed from, and the total of those rows. Each case has a firm of its own. The
 * firms are provisioned without a country, so their currency is USD.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClientTrustBalancesIntegrationTest {

  private static final LocalDate MARCH_1 = TrustBooksFixture.POSTING_DATE;
  private static final LocalDate MARCH_10 = LocalDate.of(2026, 3, 10);
  private static final LocalDate MARCH_20 = LocalDate.of(2026, 3, 20);
  private static final String FULL_NUMBER = "62000004821";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private ClientTrustBalancesService service;

  /** A firm, its books (the owner is the maker), and a second member who may approve. */
  private record Books(TestTrustFirm firm, TrustBooksFixture.Tenant tenant, UUID approverId) {}

  /**
   * Client with money on two accounts, part of A's in a section 86(4) investment: two rows, never
   * one for the investment account. The client with money only on B is the first assertion: its
   * card on the primary is nil and its card on B holds it.
   */
  @Test
  void moneyOnTwoAccounts_oneRowEach_andTheTotal() throws Exception {
    var books = books("org_ctb_two");
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var b = books.firm().account("Trust Account 2", "GENERAL", null);
    var onlyOnB = books.tenant().newClient("only on B");
    books.tenant().deposit(b, onlyOnB, "900.00");
    assertThat(money(body(books, card(a, onlyOnB)), "$.balance")).isEqualByComparingTo("0");
    assertThat(money(body(books, card(b, onlyOnB)), "$.balance")).isEqualByComparingTo("900.00");
    assertThat(money(body(books, url(onlyOnB)), "$.totalHeld")).isEqualByComparingTo("900.00");

    var client = books.tenant().newClient("two accounts");
    books.tenant().deposit(a, client, "142000.00");
    books.tenant().deposit(b, client, "7500.00");
    place(books, a, client, "100000.00", MARCH_1);

    var body =
        mockMvc
            .perform(get(url(client)).with(books.firm().owner()))
            .andExpect(status().isOk())
            .andExpect(
                content()
                    .json(
                        """
                        {"clientId":"%s","asAt":null,"currency":"USD","accounts":[
                          {"trustAccountId":"%s","accountName":"Trust Account 1",
                           "accountNumberLast4":"4821","accountType":"GENERAL","status":"ACTIVE",
                           "isPrimary":true,"generalBalance":42000.00,"investedBalance":100000.00,
                           "totalHeld":142000.00,"lastTransactionDate":"2026-03-01"},
                          {"trustAccountId":"%s","accountName":"Trust Account 2",
                           "accountNumberLast4":"4821","accountType":"GENERAL","status":"ACTIVE",
                           "isPrimary":false,"generalBalance":7500.00,"investedBalance":0,
                           "totalHeld":7500.00,"lastTransactionDate":"2026-03-01"}],
                         "generalTotal":49500.00,"investedTotal":100000.00,"totalHeld":149500.00,
                         "accountsHolding":2}
                        """
                            .formatted(client.id(), a, b),
                        JsonCompareMode.STRICT))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(body).doesNotContain(FULL_NUMBER);
  }

  /**
   * The primary first, then the opened date — whatever order the accounts were made and used in.
   */
  @Test
  void rowsAreOrderedByPrimaryThenOpenedDate() throws Exception {
    var books = books("org_ctb_order");
    var primary = books.firm().account("Primary", "GENERAL", true, "2026-02-01");
    var client = books.tenant().newClient("order");
    var byOpenedDate = new ArrayList<UUID>();
    for (int day = 16; day > 10; day--) {
      // each opened the day before the one created before it
      var type = day == 11 ? "SECTION_86" : "GENERAL";
      var account = books.firm().account("Opened " + day, type, null, "2026-01-" + day);
      books.tenant().deposit(account, client, "1.00");
      byOpenedDate.addFirst(account);
    }
    books.tenant().deposit(primary, client, "3.00");

    byOpenedDate.addFirst(primary);
    assertThat(accounts(body(books, url(client)))).containsExactlyElementsOf(byOpenedDate);
  }

  /**
   * Undated, like the cards (T2): a posted future-dated deposit counts in both. A client taken on
   * with nothing but an investment has no CLIENT row and is still a row.
   */
  @Test
  void rowsEqualTheLedgerCards() throws Exception {
    var books = books("org_ctb_cards");
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var b = books.firm().account("Trust Account 2", "GENERAL", null);
    var client = tenant.newClient("cards");
    tenant.deposit(a, client, "5000.00");
    place(books, a, client, "2000.00", MARCH_1);
    tenant.deposit(b, client, "300.00");
    var future = tenant.today().plusDays(30);
    depositOverHttp(books, b, client, "700.00", future);

    var body = body(books, url(client));
    assertThat(money(body, "$.totalHeld")).isEqualByComparingTo("6000.00");
    assertThat(JsonPath.<String>read(body, "$.accounts[1].lastTransactionDate"))
        .isEqualTo(future.toString());
    assertRowsEqualTheCards(books, client, a, b);

    var takenOn = tenant.newClient("taken on");
    var batch = tenant.takeOnBatch(a, MARCH_10);
    var i4 = tenant.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    tenant.takenOnInvestment(
        tenant.authority(batch, MARCH_10), a, i4, takenOn, "200000.00", MARCH_1);
    assertRowsEqualTheCards(books, takenOn, a);
    var invested = body(books, url(takenOn));
    assertThat(money(invested, "$.investedTotal")).isEqualByComparingTo("200000.00");
    assertThat(money(invested, "$.generalTotal")).isEqualByComparingTo("0");
    assertThat(JsonPath.<String>read(invested, "$.accounts[0].lastTransactionDate"))
        .isEqualTo("2026-03-10");
    // invested money alone keeps the account, without an entry since
    assertThat(accounts(body(books, url(takenOn) + "?activitySince=2026-03-11")))
        .containsExactly(a);
  }

  /** {@code asAt} bounds both balances, the last date and the listing; its own day is included. */
  @Test
  void asAtBoundsBothBalances() throws Exception {
    var books = books("org_ctb_as_at");
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var b = books.firm().account("Trust Account 2", "GENERAL", null);
    var client = tenant.newClient("as at");
    tenant.deposit(a, client, "1000.00", MARCH_1);
    tenant.deposit(a, client, "500.00", MARCH_10);
    tenant.deposit(a, client, "250.00", MARCH_20);
    tenant.deposit(b, client, "70.00", LocalDate.of(2026, 4, 1));
    place(books, a, client, "300.00", LocalDate.of(2026, 3, 25));

    var march10 = body(books, url(client) + "?asAt=2026-03-10");
    assertThat(JsonPath.<String>read(march10, "$.asAt")).isEqualTo("2026-03-10");
    assertThat(accounts(march10)).containsExactly(a);
    assertRow(march10, 0, "1500.00", "0", "2026-03-10");

    var march24 = body(books, url(client) + "?asAt=2026-03-24");
    assertThat(accounts(march24)).containsExactly(a);
    assertRow(march24, 0, "1750.00", "0", "2026-03-20");

    var march25 = body(books, url(client) + "?asAt=2026-03-25");
    assertThat(accounts(march25)).containsExactly(a);
    assertRow(march25, 0, "1450.00", "300.00", "2026-03-25");
    assertThat(money(march25, "$.totalHeld")).isEqualByComparingTo("1750.00");
    assertThat(JsonPath.<Integer>read(march25, "$.accountsHolding")).isEqualTo(1);

    var april1 = body(books, url(client) + "?asAt=2026-04-01");
    assertThat(accounts(april1)).containsExactly(a, b);
    assertThat(money(april1, "$.totalHeld")).isEqualByComparingTo("1820.00");
    assertThat(accounts(body(books, url(client) + "?asAt=2026-02-28"))).isEmpty();
  }

  /** The later of the two ledgers' last dates: an investment taken on after the last deposit. */
  @Test
  void theLastTransaction_isTheLaterOfTheTwoLedgers() throws Exception {
    var books = books("org_ctb_last");
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var client = tenant.newClient("last");
    var i4 = tenant.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    tenant.takenOnInvestment(
        tenant.authority(tenant.takeOnBatch(a, MARCH_20), MARCH_20),
        a,
        i4,
        client,
        "1000.00",
        MARCH_1);
    tenant.deposit(a, client, "100.00", MARCH_10);

    var body = body(books, url(client));
    assertRow(body, 0, "100.00", "1000.00", "2026-03-20");
    assertRow(body(books, url(client) + "?asAt=2026-03-19"), 0, "100.00", "0", "2026-03-10");
  }

  /** The service's own read (681B) is unfiltered, and counts the entries of both ledgers. */
  @Test
  void read_isUnfiltered_andCountsTheEntriesOfBothLedgers() throws Exception {
    var books = books("org_ctb_read");
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var b = books.firm().account("Trust Account 2", "GENERAL", null);
    var client = tenant.newClient("read");
    tenant.deposit(a, client, "100.00", MARCH_10);
    var i4 = tenant.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    tenant.takenOnInvestment(
        tenant.authority(tenant.takeOnBatch(a, MARCH_20), MARCH_20),
        a,
        i4,
        client,
        "1000.00",
        MARCH_1);
    emptyOut(books, b, client, "50.00", MARCH_1);

    var all = tenant.read(() -> service.read(client.id(), null, null));
    assertThat(all).extracting(AccountActivity::activityCount).containsExactly(2L, 2L);
    var since = tenant.read(() -> service.read(client.id(), null, MARCH_20));
    assertThat(since).extracting(r -> r.balance().trustAccountId()).containsExactly(a, b);
    assertThat(since).extracting(AccountActivity::activityCount).containsExactly(1L, 0L);
    assertThat(since).extracting(AccountActivity::included).containsExactly(true, false);
  }

  /** {@code activitySince}: money keeps an account, an old empty one drops out. */
  @Test
  void activitySince_keepsMoneyAndRecentEntries_dropsOldEmptyAccounts() throws Exception {
    var books = books("org_ctb_since");
    var tenant = books.tenant();
    var holding = books.firm().account("Holding", "GENERAL", true);
    var old = books.firm().account("Old", "GENERAL", null, "2026-01-02");
    var recent = books.firm().account("Recent", "GENERAL", null, "2026-01-03");
    var client = tenant.newClient("since");
    tenant.deposit(holding, client, "10.00", MARCH_1);
    emptyOut(books, old, client, "100.00", MARCH_10);
    emptyOut(books, recent, client, "100.00", MARCH_20);

    var all = body(books, url(client));
    assertThat(accounts(all)).containsExactly(holding, old, recent);
    assertRow(all, 1, "0", "0", "2026-03-10");
    assertThat(JsonPath.<Integer>read(all, "$.accountsHolding")).isEqualTo(1);
    assertThat(money(all, "$.totalHeld")).isEqualByComparingTo("10.00");

    var since = body(books, url(client) + "?activitySince=2026-03-15");
    assertThat(accounts(since)).containsExactly(holding, recent);
    assertRow(since, 1, "0", "0", "2026-03-20");
    assertThat(accounts(body(books, url(client) + "?activitySince=2026-03-20")))
        .containsExactly(holding, recent);
    assertThat(accounts(body(books, url(client) + "?activitySince=2026-03-21")))
        .containsExactly(holding);
    // as at a date before the money left, the account holds it
    assertThat(accounts(body(books, url(client) + "?asAt=2026-03-19&activitySince=2026-03-21")))
        .containsExactly(holding, recent);
  }

  /**
   * Nothing that is not posted counts: an awaiting payment, a placement request, a rejected
   * payment. A reversed deposit nets to zero and its account stays listed.
   */
  @Test
  void unpostedRowsCountNowhere() throws Exception {
    var books = books("org_ctb_unposted");
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var b = books.firm().account("Trust Account 2", "GENERAL", null);
    var i4 = tenant.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = tenant.newClient("unposted");
    tenant.deposit(a, client, "1000.00");
    var rejected = tenant.requestPayment(a, client, "50.00", MARCH_20);
    tenant.reject(a, rejected, books.approverId());
    tenant.requestPayment(a, client, "100.00", MARCH_20);
    tenant.requestPlacement(a, i4, client, "200.00", MARCH_20);
    var deposit = tenant.deposit(b, client, "400.00");
    var reversal = tenant.reverse(b, deposit, Expected.none());
    assertThat(money(body(books, url(client)), "$.totalHeld")).isEqualByComparingTo("1400.00");
    tenant.approve(b, reversal.id(), books.approverId(), Expected.cashbookAndClient("-400.00"));

    var body = body(books, url(client));
    assertThat(accounts(body)).containsExactly(a, b);
    assertRow(body, 0, "1000.00", "0", "2026-03-01");
    assertThat(money(body, "$.accounts[1].totalHeld")).isEqualByComparingTo("0");
    assertThat(money(body, "$.totalHeld")).isEqualByComparingTo("1000.00");
    assertThat(JsonPath.<Integer>read(body, "$.accountsHolding")).isEqualTo(1);
  }

  /** The firm's own section 86(3) investment is no client's money. */
  @Test
  void section86_3_isNoClientsMoney() throws Exception {
    var books = books("org_ctb_86_3");
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var i3 = tenant.freshInvestmentAccount(InvestmentBasis.FIRM_DISCRETION);
    var client = tenant.newClient("86(3)");
    tenant.deposit(a, client, "1000.00");
    var before = body(books, url(client));
    var placed = tenant.requestPlacement(a, i3, null, "600.00");
    tenant.approvePlacement(
        a,
        Expected.cashbookAndInterAccount("-600.00"),
        i3,
        Expected.cashbookAndInterAccount("600.00"),
        placed.depositTransactionId(),
        books.approverId());

    assertThat(body(books, url(client))).isEqualTo(before);
  }

  @Test
  void aClosedAccount_isListedAsClosed() throws Exception {
    var books = books("org_ctb_closed");
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var b = books.firm().account("Trust Account 2", "GENERAL", null);
    var client = books.tenant().newClient("closed");
    books.tenant().deposit(a, client, "10.00");
    emptyOut(books, b, client, "100.00", MARCH_10);
    books.firm().close(b).andExpect(status().isOk());

    mockMvc
        .perform(get(url(client)).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accounts.length()").value(2))
        .andExpect(jsonPath("$.accounts[0].status").value("ACTIVE"))
        .andExpect(jsonPath("$.accounts[1].trustAccountId").value(b.toString()))
        .andExpect(jsonPath("$.accounts[1].status").value("CLOSED"))
        .andExpect(jsonPath("$.accounts[1].totalHeld").value(0.0));
  }

  @Test
  void aClientWithNothing_isZeros() throws Exception {
    var books = books("org_ctb_nothing");
    books.firm().account("Trust Account 1", "GENERAL", true);
    var client = books.tenant().newClient("nothing");

    mockMvc
        .perform(get(url(client)).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    {"clientId":"%s","asAt":null,"currency":"USD","accounts":[],"generalTotal":0,
                     "investedTotal":0,"totalHeld":0,"accountsHolding":0}
                    """
                        .formatted(client.id()),
                    JsonCompareMode.STRICT));
  }

  /** X1: VIEW_TRUST and the module; a member needs no access to the client's matters (XC-6). */
  @Test
  void gates() throws Exception {
    var books = books("org_ctb_gate");
    var orgId = books.firm().orgId();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var client = books.tenant().newClient("gate");
    books.tenant().deposit(a, client, "100.00");
    var noTrust =
        TestMemberHelper.syncMember(
            mockMvc, orgId, "user_ctb_no_trust", "ctb_no_trust@test.com", "No Trust", "member");
    TestMemberHelper.syncMember(
        mockMvc, orgId, "user_ctb_member", "ctb_member@test.com", "Member", "member");
    giveRoleWithoutTrust(books, noTrust);

    mockMvc.perform(get(url(client))).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get(url(client)).with(TestJwtFactory.memberJwt(orgId, "user_ctb_no_trust")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));
    mockMvc
        .perform(get(url(client)).with(TestJwtFactory.memberJwt(orgId, "user_ctb_member")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalHeld").value(100.0));
    mockMvc
        .perform(get(url(client) + "?asAt=yesterday").with(books.firm().owner()))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(get("/api/clients/not-a-uuid/trust-balances").with(books.firm().owner()))
        .andExpect(status().isBadRequest());
    assertClientNotFound(books, UUID.randomUUID());
  }

  /** The module is looked at before the client: off is 403 for an unknown client too. */
  @Test
  void moduleOff_is403() throws Exception {
    var orgId = "org_ctb_nomod";
    provisioningService.provisionTenant(orgId, "Client Trust Balances No Module", null);
    TestMemberHelper.syncMember(
        mockMvc, orgId, "user_ctb_nomod", "ctb_nomod@test.com", "No Module", "owner");
    mockMvc
        .perform(
            get("/api/clients/" + UUID.randomUUID() + "/trust-balances")
                .with(TestJwtFactory.ownerJwt(orgId, "user_ctb_nomod")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Module not enabled"))
        .andExpect(jsonPath("$.moduleId").value("trust_accounting"));
  }

  /** HB-11, both directions. */
  @Test
  void anotherFirmsClient_is404() throws Exception {
    var ours = books("org_ctb_iso_a");
    var theirs = books("org_ctb_iso_b");
    var ourAccount = ours.firm().account("Ours", "GENERAL", true);
    var theirAccount = theirs.firm().account("Theirs", "GENERAL", true);
    var mine = ours.tenant().newClient("mine");
    var other = theirs.tenant().newClient("other");
    ours.tenant().deposit(ourAccount, mine, "11.00");
    theirs.tenant().deposit(theirAccount, other, "22.00");

    assertClientNotFound(ours, other.id());
    assertClientNotFound(theirs, mine.id());
    var body = body(ours, url(mine));
    assertThat(accounts(body)).containsExactly(ourAccount);
    assertThat(money(body, "$.totalHeld")).isEqualByComparingTo("11.00");
  }

  /** The accounts are read in one batch: one row and four cost the same statements. */
  @Test
  void theAccountsAreReadInOneBatch() throws Exception {
    var books = books("org_ctb_batch");
    var one = books.tenant().newClient("one row");
    var four = books.tenant().newClient("four rows");
    books.tenant().deposit(books.tenant().freshAccount(false), one, "1.00");
    for (int i = 0; i < 4; i++) {
      books.tenant().deposit(books.tenant().freshAccount(false), four, "1.00");
    }

    assertThat(statementsToRead(books, four, 4)).isEqualTo(statementsToRead(books, one, 1));
  }

  // --- helpers ---

  private long statementsToRead(Books books, Client client, int rows) throws Exception {
    var stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    assertThat(stats.isStatisticsEnabled())
        .as("hibernate.generate_statistics must be on in application-test.yml")
        .isTrue();
    body(books, url(client)); // warm-up (caches), not counted
    stats.clear();
    var body = body(books, url(client));
    var statements = stats.getPrepareStatementCount();
    assertThat(accounts(body)).hasSize(rows);
    return statements;
  }

  private Books books(String orgId) throws Exception {
    var firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
    var approverId =
        TestMemberHelper.syncMember(
            mockMvc,
            orgId,
            "user_" + orgId + "_approver",
            orgId + "_approver@test.com",
            "Firm Approver",
            "admin");
    return new Books(
        firm, fixture.tenant(firm.schema(), orgId, firm.ownerId()), UUID.fromString(approverId));
  }

  /** An approved section 86(4) placement from {@code funding}, dated {@code date}. */
  private void place(Books books, UUID funding, Client client, String amount, LocalDate date) {
    var i4 = books.tenant().freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var placed = books.tenant().requestPlacement(funding, i4, client, amount, date);
    books
        .tenant()
        .approvePlacement(
            funding,
            Expected.cashbookAndClient("-" + amount),
            i4,
            Expected.cashbookAndInvestment(amount),
            placed.depositTransactionId(),
            books.approverId());
  }

  /** {@code amount} in on March 1 and out again on {@code paidOn}. */
  private void emptyOut(Books books, UUID account, Client client, String amount, LocalDate paidOn) {
    books.tenant().deposit(account, client, amount);
    var payment = books.tenant().requestPayment(account, client, amount, paidOn);
    books
        .tenant()
        .approve(account, payment, books.approverId(), Expected.cashbookAndClient("-" + amount));
  }

  private void depositOverHttp(
      Books books, UUID account, Client client, String amount, LocalDate date) throws Exception {
    mockMvc
        .perform(
            post("/api/trust-accounts/" + account + "/transactions/deposit")
                .with(books.firm().owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clientId":"%s","matterId":"%s","amount":%s,"reference":"CTB-FUTURE",
                     "description":"Future dated","transactionDate":"%s"}
                    """
                        .formatted(client.id(), client.matter(), amount, date)))
        .andExpect(status().isCreated());
  }

  private void giveRoleWithoutTrust(Books books, String memberId) throws Exception {
    var role =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(books.firm().owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"No trust","description":"Test role","capabilities":["VIEW_LEGAL"]}
                        """))
            .andExpect(status().isCreated())
            .andReturn();
    var roleId = JsonPath.<String>read(role.getResponse().getContentAsString(), "$.id");
    mockMvc
        .perform(
            put("/api/members/" + memberId + "/role")
                .with(books.firm().owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}".formatted(roleId)))
        .andExpect(status().isOk());
  }

  private void assertClientNotFound(Books books, UUID clientId) throws Exception {
    ProblemDetailAssertions.assertProblemWithDetail(
        mockMvc.perform(
            get("/api/clients/" + clientId + "/trust-balances").with(books.firm().owner())),
        HttpStatus.NOT_FOUND,
        "Client not found",
        "No client found with id " + clientId);
  }

  /** Every listed account is one of {@code expected}, and its figures are its ledger card's. */
  private void assertRowsEqualTheCards(Books books, Client client, UUID... expected)
      throws Exception {
    var body = body(books, url(client));
    assertThat(accounts(body)).containsExactly(expected);
    for (int i = 0; i < expected.length; i++) {
      var card = body(books, card(expected[i], client));
      assertRow(
          body,
          i,
          money(card, "$.balance").toPlainString(),
          money(card, "$.investedBalance").toPlainString(),
          null);
    }
  }

  /** {@code lastDate} null = not asserted. */
  private static void assertRow(
      String body, int row, String general, String invested, String lastDate) {
    Map<String, Object> listed = JsonPath.read(body, "$.accounts[" + row + "]");
    assertThat(new BigDecimal(listed.get("generalBalance").toString()))
        .isEqualByComparingTo(general);
    assertThat(new BigDecimal(listed.get("investedBalance").toString()))
        .isEqualByComparingTo(invested);
    assertThat(new BigDecimal(listed.get("totalHeld").toString()))
        .isEqualByComparingTo(new BigDecimal(general).add(new BigDecimal(invested)));
    if (lastDate != null) {
      assertThat(listed.get("lastTransactionDate")).isEqualTo(lastDate);
    }
  }

  private static List<UUID> accounts(String body) {
    List<String> ids = JsonPath.read(body, "$.accounts[*].trustAccountId");
    return ids.stream().map(UUID::fromString).toList();
  }

  private static BigDecimal money(String body, String path) {
    return new BigDecimal(JsonPath.read(body, path).toString());
  }

  private static String url(Client client) {
    return "/api/clients/" + client.id() + "/trust-balances";
  }

  private static String card(UUID account, Client client) {
    return "/api/trust-accounts/" + account + "/client-ledgers/" + client.id();
  }

  private String body(Books books, String url) throws Exception {
    return mockMvc
        .perform(get(url).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }
}
