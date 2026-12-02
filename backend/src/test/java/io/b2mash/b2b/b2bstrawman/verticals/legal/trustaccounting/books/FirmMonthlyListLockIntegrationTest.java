package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustInvestmentAccountHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.BankStatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.TrustReconciliationResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The stored firm-wide monthly trust creditors list (Phase 95 683B, §20.3.9.3, ADR-408, P-1 (a)):
 * written once, from locked lists only, by the completion that locks the last in-scope account —
 * and only when the totals tie and no in-scope list has an entry recorded after its lock. A
 * completion is never refused because of it (HB-12). Each case has a firm of its own ({@code
 * period_end} is unique per tenant).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FirmMonthlyListLockIntegrationTest {

  private static final String ALL_ACCOUNTS = "/api/trust-creditors/all-accounts";
  private static final String MARCH_END = "2026-03-31";
  private static final LocalDate MARCH_END_DATE = LocalDate.parse(MARCH_END);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustReconciliationService reconciliationService;

  /** A firm, its books (the owner is the maker), and a second member who may approve. */
  private record Books(TestTrustFirm firm, TrustBooksFixture.Tenant tenant, UUID approverId) {}

  // --- 683.6: P-1 characterisation (the firm-wide assembly when the lists lock apart) ---------

  /**
   * P-1 / AC-8, section 86(3): A's March list locks; then a placement dated 20 March moves R600
   * from A to the investment account I3; I3's March list locks with it. A's frozen list still holds
   * the R600 as bank money, I3 holds it too, and its inter-account line is dropped firm-wide: the
   * firm-wide difference is −R600, not 0.
   */
  @Test
  void characterise_s86_3_placementBetweenTwoLocks_firmDifferenceIsNotZero() throws Exception {
    var books = books("org_fml_char_s86_3");
    var a = books.firm().account("Account A", "GENERAL", true);
    var i3 = books.firm().account("Investment I3", "INVESTMENT", null);
    lockMarch(books, a, books.tenant().newClient("fml char s86_3"), "1000.00");
    var placed = books.tenant().requestPlacement(a, i3, null, "600.00", LocalDate.of(2026, 3, 20));
    books
        .tenant()
        .approvePlacement(
            a,
            Expected.cashbookAndInterAccount("-600.00"),
            i3,
            Expected.cashbookAndInterAccount("600.00"),
            placed.depositTransactionId(),
            books.approverId());
    var i3Locked = lockEmptyMarch(books, i3);

    assertThat(i3Locked.status()).isEqualTo("COMPLETED");
    assertThat(i3Locked.monthlyListId()).isNotNull();
    var body = allAccounts(books);
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isTrue();
    assertThat(money(JsonPath.read(body, "$.comparison.creditorTotal")))
        .isEqualByComparingTo("1000.00");
    assertThat(money(JsonPath.read(body, "$.comparison.bankTotal")))
        .isEqualByComparingTo("1000.00");
    assertThat(money(JsonPath.read(body, "$.comparison.investmentAccountTotal")))
        .isEqualByComparingTo("600.00");
    assertThat(money(JsonPath.read(body, "$.comparison.difference")))
        .isEqualByComparingTo("-600.00");
    assertThat(JsonPath.<List<String>>read(body, "$.afterLock[*].trustAccountId"))
        .containsExactly(a.toString());
    assertThat(money(JsonPath.read(body, "$.afterLock[0].cashbookEffect")))
        .isEqualByComparingTo("-600.00");
    assertThat(JsonPath.<String>read(body, "$.interAccountNote")).isNotNull();
  }

  /**
   * P-1 / AC-8, section 86(4): client X's R1 000 is on A when A's March list locks; then a
   * placement for X dated 20 March moves R600 to the investment account I4; I4's March list locks
   * with it. The firm-wide totals tie, but X's R600 is counted twice: R1 000 general (frozen on A)
   * and R600 invested (I4), R1 600 though X holds R1 000.
   */
  @Test
  void characterise_s86_4_placementBetweenTwoLocks_balancedButCountedTwice() throws Exception {
    var books = books("org_fml_char_s86_4");
    var a = books.firm().account("Account A", "GENERAL", true);
    var i4 =
        TestTrustInvestmentAccountHelper.openInvestmentAccount(
            mockMvc,
            books.firm().owner(),
            "Investment I4",
            "62000009999",
            InvestmentBasis.CLIENT_INSTRUCTION);
    var x = books.tenant().newClient("fml char s86_4");
    lockMarch(books, a, x, "1000.00");
    var placed = books.tenant().requestPlacement(a, i4, x, "600.00", LocalDate.of(2026, 3, 20));
    books
        .tenant()
        .approvePlacement(
            a,
            Expected.cashbookAndClient("-600.00"),
            i4,
            Expected.cashbookAndInvestment("600.00"),
            placed.depositTransactionId(),
            books.approverId());
    var i4Locked = lockEmptyMarch(books, i4);

    assertThat(i4Locked.status()).isEqualTo("COMPLETED");
    var body = allAccounts(books);
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isTrue();
    assertThat(money(JsonPath.read(body, "$.comparison.difference"))).isEqualByComparingTo("0");
    var row = "$.rows.content[?(@.clientId == '%s')]".formatted(x.id());
    assertThat(sumOf(JsonPath.read(body, row + ".generalBalance"))).isEqualByComparingTo("1000.00");
    assertThat(sumOf(JsonPath.read(body, row + ".investedBalance"))).isEqualByComparingTo("600.00");
    assertThat(sumOf(JsonPath.read(body, row + ".total"))).isEqualByComparingTo("1600.00");
    assertThat(JsonPath.<List<Object>>read(body, "$.afterLock")).isNotEmpty();
  }

  // --- helpers ------------------------------------------------------------------------------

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

  /** The all-accounts view for March as the owner reads it (200). */
  private String allAccounts(Books books) throws Exception {
    return mockMvc
        .perform(get(ALL_ACCOUNTS + "?periodEnd=" + MARCH_END).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  /**
   * Locks {@code account}'s March list through the product path: a deposit of {@code amount} for
   * {@code client} on 1 March, a March statement with that line, matched, then the reconciliation
   * as at 31 March completed (completion locks the month-end list).
   */
  private TrustReconciliationResponse lockMarch(
      Books books, UUID account, TrustBooksFixture.Client client, String amount) {
    var tenant = books.tenant();
    var owner = books.firm().ownerId();
    var deposit = tenant.deposit(account, client, amount);
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        01/03/2026,Deposit received,%s,%s,FML-%s
        """
            .formatted(amount, amount, account.toString().substring(0, 8));
    var file =
        new MockMultipartFile(
            "file", "march.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    var statement = new BankStatementResponse[1];
    tenant.as(owner, () -> statement[0] = reconciliationService.importBankStatement(account, file));
    var lineId = statement[0].lines().getFirst().id();
    tenant.as(owner, () -> reconciliationService.manualMatch(lineId, deposit));
    var completed = new TrustReconciliationResponse[1];
    tenant.as(
        owner,
        () -> {
          var created =
              reconciliationService.createReconciliation(
                  account, MARCH_END_DATE, statement[0].id());
          var draft =
              reconciliationService.calculateReconciliation(
                  created.id(), created.bankStatementId());
          completed[0] =
              reconciliationService.completeReconciliation(draft.id(), draft.bankStatementId());
        });
    assertThat(completed[0].monthlyListId()).isNotNull();
    return completed[0];
  }

  /**
   * Locks {@code account}'s March list with no statement work: a March statement with no lines and
   * a zero balance, so every posted cashbook row is outstanding and the adjusted bank balance is
   * the cashbook ({@code TrustAccountCloseGuardIntegrationTest.completedReconciliation}).
   */
  private TrustReconciliationResponse lockEmptyMarch(Books books, UUID account) {
    var tenant = books.tenant();
    var statement =
        tenant.statementDirect(account, LocalDate.of(2026, 3, 1), MARCH_END_DATE, "0.00", "0.00");
    var completed = new TrustReconciliationResponse[1];
    tenant.as(
        books.firm().ownerId(),
        () -> {
          var draft =
              reconciliationService.createReconciliation(account, MARCH_END_DATE, statement);
          completed[0] = reconciliationService.completeReconciliation(draft.id(), statement);
        });
    return completed[0];
  }

  private static BigDecimal money(Object value) {
    return new BigDecimal(String.valueOf(value));
  }

  private static BigDecimal sumOf(List<Object> values) {
    return values.stream()
        .map(FirmMonthlyListLockIntegrationTest::money)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
