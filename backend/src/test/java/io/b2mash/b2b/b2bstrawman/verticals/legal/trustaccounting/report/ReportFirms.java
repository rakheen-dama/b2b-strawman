package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustInvestmentAccountHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.OpeningRow;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Firms for the Phase 95 682A report tests ({@code ReceiptsPaymentsAllAccountsTest}, {@code
 * Section35FirmLevelTest}): each firm is provisioned on its own (the firm-wide modes read every
 * account of the firm), its accounts opened over HTTP ({@link TestTrustFirm}), its postings through
 * {@link TrustBooksFixture}. Every {@link TestTrustFirm} account has the number 62000004821, so its
 * label ends ••••4821.
 */
final class ReportFirms {

  /**
   * Every {@link TestTrustFirm} account's number: never printed in full (HB-10), except by the
   * Section 35 pack (FU-95-7d, {@link #fullLabel}).
   */
  static final String FULL_NUMBER = "62000004821";

  private ReportFirms() {}

  /** A firm, its books (the owner is the maker), and a second member who may approve. */
  record Books(TestTrustFirm firm, TrustBooksFixture.Tenant tenant, UUID approverId) {}

  static Books books(
      MockMvc mockMvc,
      TenantProvisioningService provisioningService,
      TrustBooksFixture fixture,
      String orgId)
      throws Exception {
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

  /** The label of a {@link TestTrustFirm} account named {@code name}. */
  static String label(String name) {
    return TrustAccountLabels.label(name, FULL_NUMBER);
  }

  /** The Section 35 pack's label of a {@link TestTrustFirm} account named {@code name}. */
  static String fullLabel(String name) {
    return name + " · " + FULL_NUMBER;
  }

  /** An INVESTMENT account of {@code basis}, opened over HTTP with its own number. */
  static UUID investmentAccount(
      MockMvc mockMvc, Books books, String name, String number, InvestmentBasis basis)
      throws Exception {
    return TestTrustInvestmentAccountHelper.openInvestmentAccount(
        mockMvc, books.firm().owner(), name, number, basis);
  }

  /** A payment of {@code amount} on {@code date}, approved by the second member. */
  static UUID pay(Books books, UUID account, Client client, String amount, LocalDate date) {
    var payment = books.tenant().requestPayment(account, client, amount, date);
    books
        .tenant()
        .approve(account, payment, books.approverId(), Expected.cashbookAndClient("-" + amount));
    return payment;
  }

  /** A deposit's reversal on {@code date}: awaits approval (ruling #1); the approver posts it. */
  static void reverseDeposit(
      Books books, UUID account, UUID deposit, String amount, LocalDate date) {
    books.tenant().handSetApproved(deposit);
    var contra = books.tenant().reverse(account, deposit, Expected.none(), date);
    books
        .tenant()
        .approve(
            account, contra.id(), books.approverId(), Expected.cashbookAndClient("-" + amount));
  }

  /**
   * An approved placement of {@code amount} from {@code funding} into {@code investmentAccount} on
   * {@code date}: for {@code client} (section 86(4)), or for no client (null — section 86(3)).
   * Returns the investment id.
   */
  static UUID place(
      Books books,
      UUID funding,
      UUID investmentAccount,
      Client client,
      String amount,
      LocalDate date) {
    var placed = books.tenant().requestPlacement(funding, investmentAccount, client, amount, date);
    books
        .tenant()
        .approvePlacement(
            funding,
            client == null
                ? Expected.cashbookAndInterAccount("-" + amount)
                : Expected.cashbookAndClient("-" + amount),
            investmentAccount,
            client == null
                ? Expected.cashbookAndInterAccount(amount)
                : Expected.cashbookAndInvestment(amount),
            placed.depositTransactionId(),
            books.approverId());
    return placed.id();
  }

  /** A take-on of {@code amount} for {@code client} on {@code account} at {@code cutover}. */
  static void takeOn(Books books, UUID account, Client client, String amount, LocalDate cutover) {
    var tenant = books.tenant();
    var batch = tenant.takeOnBatch(account, cutover);
    var authority = tenant.authority(batch, cutover);
    tenant.postOpening(
        authority, OpeningRow.client(account, "TAKEON_CLIENT", amount, client, null));
    tenant.markTakenOn(account, cutover, batch);
  }

  // --- the golden firm (P-13): one shape, captured on main --------------------------------

  /**
   * The golden firm: primary A and B (GENERAL), section 86(4) investment account I. On A: two
   * deposits, a deposit reversed in the month, an approved payment and a placement into I; on B one
   * deposit. Every posting has a fixed date in March 2026.
   */
  record Golden(
      Books books,
      UUID a,
      UUID b,
      UUID i,
      UUID investmentId,
      Client one,
      Client two,
      ReportGolden.Names names) {}

  static Golden golden(
      MockMvc mockMvc,
      TenantProvisioningService provisioningService,
      TrustBooksFixture fixture,
      String orgId)
      throws Exception {
    var books = books(mockMvc, provisioningService, fixture, orgId);
    var tenant = books.tenant();
    var a = books.firm().account("Trust Account A", "GENERAL", true, "2026-01-01");
    var b = books.firm().account("Trust Account B", "GENERAL", null, "2026-01-01");
    var i =
        investmentAccount(
            mockMvc, books, "Investment I", "77000001234", InvestmentBasis.CLIENT_INSTRUCTION);
    var one = tenant.newClient("golden one");
    var two = tenant.newClient("golden two");
    tenant.deposit(a, one, "5000.00", LocalDate.of(2026, 3, 1));
    tenant.deposit(a, two, "1200.00", LocalDate.of(2026, 3, 2));
    var reversed = tenant.deposit(a, two, "300.00", LocalDate.of(2026, 3, 3));
    tenant.deposit(b, one, "700.00", LocalDate.of(2026, 3, 4));
    pay(books, a, one, "800.00", LocalDate.of(2026, 3, 5));
    var investmentId = place(books, a, i, one, "1000.00", LocalDate.of(2026, 3, 6));
    reverseDeposit(books, a, reversed, "300.00", LocalDate.of(2026, 3, 10));

    var names =
        new ReportGolden.Names()
            .id(a, "A")
            .id(b, "B")
            .id(i, "I")
            .id(investmentId, "investment")
            .id(one.id(), "client-one")
            .id(one.matter(), "matter-one")
            .id(two.id(), "client-two")
            .id(two.matter(), "matter-two")
            .text(one.name(), "client-one-name")
            .text(two.name(), "client-two-name");
    return new Golden(books, a, b, i, investmentId, one, two, names);
  }
}
