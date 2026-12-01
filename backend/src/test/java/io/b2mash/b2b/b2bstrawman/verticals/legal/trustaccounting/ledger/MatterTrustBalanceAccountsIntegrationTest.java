package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerProjectRepository;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.ProblemDetailAssertions;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustMatterHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.GateResult;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.gates.TrustBalanceZeroGate;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedgerQueryRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code GET /api/matters/{matterId}/trust-balance}'s {@code accounts} (Phase 95 681A, §20.3.4.2):
 * the matter's money per account and client. The rows sum to {@code balance}, the closure gate's
 * figure, in every case (HB-9). The firms are provisioned without a country, so their currency is
 * USD. The module-off cases are in {@code MatterTrustBalanceEndpointTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MatterTrustBalanceAccountsIntegrationTest {

  private static final String FULL_NUMBER = "62000004821";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private CustomerProjectRepository customerProjectRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private TrustLedgerQueryRepository ledgerQueries;
  @Autowired private TrustBalanceZeroGate closureGate;

  /** A firm, its books (the owner is the maker), and a second member who may approve. */
  private record Books(TestTrustFirm firm, TrustBooksFixture.Tenant tenant, UUID approverId) {}

  /** One row of {@code accounts}, as the cases state it. */
  private record Row(UUID account, UUID client, String general, String invested) {}

  @Test
  void twoClientsOnTwoAccounts_oneRowPerAccountAndClient() throws Exception {
    var books = books("org_mtba_two");
    var a = books.firm().account("Trust Account 1", "GENERAL", true, "2026-02-01");
    var b = books.firm().account("Trust Account 2", "GENERAL", null, "2026-01-01");
    var zulu = books.tenant().newClient("zulu");
    var alpha = onMatterOf(books, zulu, books.tenant().newClient("alpha"));
    books.tenant().deposit(b, zulu, "7500.00");
    books.tenant().deposit(b, alpha, "40.00");
    books.tenant().deposit(a, zulu, "1000.00");
    // the client's other matter is on neither row
    books.tenant().deposit(a, books.tenant().onNewMatter(zulu), "999.00");

    var body =
        mockMvc
            .perform(get(url(zulu.matter())).with(books.firm().owner()))
            .andExpect(status().isOk())
            .andExpect(
                content()
                    .json(
                        """
                        {"matterId":"%s","balance":8540.00,"currency":"USD","accounts":[
                          {"trustAccountId":"%s","accountName":"Trust Account 1",
                           "accountNumberLast4":"4821","clientId":"%s","clientName":"%s",
                           "generalBalance":1000.00,"investedBalance":0,"totalHeld":1000.00},
                          {"trustAccountId":"%s","accountName":"Trust Account 2",
                           "accountNumberLast4":"4821","clientId":"%s","clientName":"%s",
                           "generalBalance":40.00,"investedBalance":0,"totalHeld":40.00},
                          {"trustAccountId":"%s","accountName":"Trust Account 2",
                           "accountNumberLast4":"4821","clientId":"%s","clientName":"%s",
                           "generalBalance":7500.00,"investedBalance":0,"totalHeld":7500.00}]}
                        """
                            .formatted(
                                zulu.matter(),
                                a,
                                zulu.id(),
                                zulu.name(),
                                b,
                                alpha.id(),
                                alpha.name(),
                                b,
                                zulu.id(),
                                zulu.name()),
                        JsonCompareMode.STRICT))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(body).doesNotContain(FULL_NUMBER);
    assertRows(
        books,
        zulu.matter(),
        new Row(a, zulu.id(), "1000.00", "0"),
        new Row(b, alpha.id(), "40.00", "0"),
        new Row(b, zulu.id(), "7500.00", "0"));
  }

  /** Accounts opened on different days are in that order, whatever order they were made in. */
  @Test
  void accountsAreOrderedByOpenedDate() throws Exception {
    var books = books("org_mtba_opened");
    books.firm().account("Primary", "GENERAL", true, "2026-02-01");
    var client = books.tenant().newClient("opened");
    var byOpenedDate = new ArrayList<Row>();
    for (int day = 16; day > 10; day--) {
      // each opened the day before the one created before it
      var account = books.firm().account("Opened " + day, "GENERAL", null, "2026-01-" + day);
      books.tenant().deposit(account, client, "1.00");
      byOpenedDate.addFirst(new Row(account, client.id(), "1.00", "0"));
    }

    assertRows(books, client.matter(), byOpenedDate.toArray(Row[]::new));
  }

  /** Accounts opened on the same day are in the order the client's read gives (SQL's id order). */
  @Test
  void accountsOpenedTheSameDay_areInTheClientReadsOrder() throws Exception {
    var books = books("org_mtba_order");
    var client = books.tenant().newClient("order");
    for (int i = 0; i < 8; i++) {
      books.tenant().deposit(books.tenant().freshAccount(false), client, "1.00");
    }

    List<String> byClient =
        JsonPath.read(
            body(books, "/api/clients/" + client.id() + "/trust-balances"),
            "$.accounts[*].trustAccountId");
    List<String> byMatter =
        JsonPath.read(body(books, url(client.matter())), "$.accounts[*].trustAccountId");
    assertThat(byMatter).hasSize(8).containsExactlyElementsOf(byClient);
  }

  /** A placement moves general to invested on the funding account; the balance never moves. */
  @Test
  void placementAndWithdrawal_moveMoneyWithinTheFundingAccountsRow() throws Exception {
    var books = books("org_mtba_place");
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var i4 = tenant.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = tenant.newClient("placement");
    tenant.deposit(a, client, "5000.00");

    var placed = tenant.requestPlacement(a, i4, client, "5000.00");
    assertRows(books, client.matter(), new Row(a, client.id(), "5000.00", "0"));

    tenant.approvePlacement(
        a,
        Expected.cashbookAndClient("-5000.00"),
        i4,
        Expected.cashbookAndInvestment("5000.00"),
        placed.depositTransactionId(),
        books.approverId());
    assertRows(books, client.matter(), new Row(a, client.id(), "0", "5000.00"));

    tenant.withdraw(
        a,
        Expected.cashbookAndClient("5000.00"),
        i4,
        Expected.cashbookAndInvestment("-5000.00"),
        placed.id(),
        LocalDate.of(2026, 3, 20));
    assertRows(books, client.matter(), new Row(a, client.id(), "5000.00", "0"));
  }

  /** The closure gate refuses exactly the money the rows show; a nil matter passes with no row. */
  @Test
  void theBalanceIsTheClosureGates() throws Exception {
    var books = books("org_mtba_gate");
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var b = books.firm().account("Trust Account 2", "GENERAL", null);
    var client = tenant.newClient("gate");
    tenant.deposit(a, client, "60.00");
    tenant.deposit(b, client, "40.00");
    assertRows(
        books,
        client.matter(),
        new Row(a, client.id(), "60.00", "0"),
        new Row(b, client.id(), "40.00", "0"));
    var refused = closureGateOn(books, client.matter());
    assertThat(refused.passed()).isFalse();
    assertThat((BigDecimal) refused.detail().get("balance")).isEqualByComparingTo("100.00");

    for (var paid : Map.of(a, "60.00", b, "40.00").entrySet()) {
      var payment = tenant.requestPayment(paid.getKey(), client, paid.getValue());
      tenant.approve(
          paid.getKey(),
          payment,
          books.approverId(),
          Expected.cashbookAndClient("-" + paid.getValue()));
    }
    assertRows(books, client.matter());
    assertThat(closureGateOn(books, client.matter()).passed()).isTrue();
  }

  /** A legacy row without a matter is on no matter (D6). */
  @Test
  void moneyWithoutAMatter_isOnNoMatter() throws Exception {
    var books = books("org_mtba_legacy");
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var client = books.tenant().newClient("legacy");
    books.tenant().deposit(a, client, "20.00");
    books.tenant().postDirect(a, "DEPOSIT", "3000.00", new Client(client.id(), null, "legacy"));

    assertRows(books, client.matter(), new Row(a, client.id(), "20.00", "0"));
  }

  @Test
  void transferBetweenTwoMatters_movesBetweenTheirRows() throws Exception {
    var books = books("org_mtba_transfer");
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var from = books.tenant().newClient("from");
    var to = books.tenant().newClient("to");
    books.tenant().deposit(a, from, "100.00");
    books.tenant().transfer(a, from, to, "30.00");

    assertRows(books, from.matter(), new Row(a, from.id(), "70.00", "0"));
    assertRows(books, to.matter(), new Row(a, to.id(), "30.00", "0"));
  }

  /** X1: the matter's visibility decides; another firm's matter is unknown, both directions. */
  @Test
  void onlyThoseWhoMaySeeTheMatter() throws Exception {
    var ours = books("org_mtba_vis");
    var theirs = books("org_mtba_vis_other");
    var orgId = ours.firm().orgId();
    var a = ours.firm().account("Trust Account 1", "GENERAL", true);
    var other = theirs.firm().account("Trust Account 1", "GENERAL", true);
    var client = ours.tenant().newClient("visible");
    var foreign = theirs.tenant().newClient("foreign");
    ours.tenant().deposit(a, client, "15.00");
    theirs.tenant().deposit(other, foreign, "25.00");
    var memberId =
        TestMemberHelper.syncMember(
            mockMvc, orgId, "user_mtba_member", "mtba_member@test.com", "Member", "member");
    var member = TestJwtFactory.memberJwt(orgId, "user_mtba_member");

    assertMatterNotFound(client.matter(), member);
    mockMvc
        .perform(
            post("/api/matters/" + client.matter() + "/members")
                .with(ours.firm().owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\": \"%s\"}".formatted(memberId)))
        .andExpect(status().isCreated());
    mockMvc
        .perform(get(url(client.matter())).with(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accounts.length()").value(1))
        .andExpect(jsonPath("$.accounts[0].totalHeld").value(15.0));

    assertMatterNotFound(foreign.matter(), ours.firm().owner());
    assertMatterNotFound(client.matter(), theirs.firm().owner());
    assertRows(ours, client.matter(), new Row(a, client.id(), "15.00", "0"));
  }

  // --- helpers ---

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

  /** {@code second} as a client of {@code first}'s matter too. */
  private Client onMatterOf(Books books, Client first, Client second) {
    TestTrustMatterHelper.linkClientMatter(
        books.tenant().schema(),
        transactionTemplate,
        customerProjectRepository,
        second.id(),
        first.matter(),
        books.firm().ownerId());
    return new Client(second.id(), first.matter(), second.name());
  }

  private GateResult closureGateOn(Books books, UUID matter) {
    return books
        .tenant()
        .read(() -> closureGate.evaluate(projectRepository.findById(matter).orElseThrow()));
  }

  /** The rows, in order; and HB-9: they sum to the balance, which is the closure gate's. */
  private void assertRows(Books books, UUID matter, Row... expected) throws Exception {
    var body = body(books, url(matter));
    List<Map<String, Object>> rows = JsonPath.read(body, "$.accounts");
    assertThat(rows)
        .extracting(r -> r.get("trustAccountId") + " " + r.get("clientId"))
        .containsExactly(
            Arrays.stream(expected)
                .map(r -> r.account() + " " + r.client())
                .toArray(String[]::new));
    var sum = BigDecimal.ZERO;
    for (int i = 0; i < expected.length; i++) {
      var row = rows.get(i);
      assertThat(money(row, "generalBalance")).isEqualByComparingTo(expected[i].general());
      assertThat(money(row, "investedBalance")).isEqualByComparingTo(expected[i].invested());
      assertThat(money(row, "totalHeld"))
          .isEqualByComparingTo(money(row, "generalBalance").add(money(row, "investedBalance")));
      sum = sum.add(money(row, "totalHeld"));
    }
    var balance = new BigDecimal(JsonPath.read(body, "$.balance").toString());
    assertThat(sum).isEqualByComparingTo(balance);
    assertThat(books.tenant().read(() -> ledgerQueries.matterBalance(matter)))
        .isEqualByComparingTo(balance);
  }

  private String body(Books books, String url) throws Exception {
    return mockMvc
        .perform(get(url).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private void assertMatterNotFound(UUID matter, RequestPostProcessor reader) throws Exception {
    ProblemDetailAssertions.assertProblem(
        mockMvc.perform(get(url(matter)).with(reader)), HttpStatus.NOT_FOUND, "Matter not found");
  }

  private static BigDecimal money(Map<String, Object> row, String field) {
    return new BigDecimal(row.get(field).toString());
  }

  private static String url(UUID matter) {
    return "/api/matters/" + matter + "/trust-balance";
  }
}
