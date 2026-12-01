package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.dto.PendingApprovalResponse;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code GET /api/trust-pending-approvals} (Phase 95 680A, §20.3.5, ADR-406): what awaits approval
 * on any account of the firm, with its account, names and approval mode, in one fixed order. The
 * read gives no right to act: approving and rejecting stay {@code POST
 * /api/trust-transactions/{id}/…}, unchanged, and are driven here from the listed ids. Each case
 * has a firm of its own, so its rows are all there are.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PendingApprovalsFirmWideIntegrationTest {

  private static final String URL = "/api/trust-pending-approvals";
  private static final LocalDate MARCH_1 = TrustBooksFixture.POSTING_DATE;
  private static final String FULL_NUMBER = "62000004821";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TrustTransactionService transactionService;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private JdbcTemplate jdbc;

  /** A firm, its books (the owner is the maker), and a second member who may approve. */
  private record Books(
      TestTrustFirm firm,
      TrustBooksFixture.Tenant tenant,
      UUID approverId,
      JwtRequestPostProcessor approver) {

    JwtRequestPostProcessor owner() {
      return firm.owner();
    }
  }

  /** A payment raised on B is on the firm's list, and on no account's list but B's. */
  @Test
  void aPaymentRaisedOnB_isListedWithB() throws Exception {
    var books = books("org_pend_appr_b");
    var a = books.firm().account("Trust Account 1", "GENERAL", true);
    var b = books.firm().account("Trust Account 2", "GENERAL", null);
    var client = books.tenant().newClient("pending on B");
    books.tenant().deposit(a, client, "1000.00");
    books.tenant().deposit(b, client, "1000.00");
    var payment = books.tenant().requestPayment(b, client, "250.00");

    assertThat(perAccount(books, a)).isEmpty();
    assertThat(perAccount(books, b)).containsExactly(payment.toString());

    var body =
        mockMvc
            .perform(get(URL).with(books.owner()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.page.totalElements").value(1))
            .andExpect(jsonPath("$.page.number").value(0))
            .andExpect(jsonPath("$.page.size").value(20))
            .andExpect(jsonPath("$.content[0].transaction.id").value(payment.toString()))
            .andExpect(jsonPath("$.content[0].transaction.trustAccountId").value(b.toString()))
            .andExpect(jsonPath("$.content[0].transaction.status").value("AWAITING_APPROVAL"))
            .andExpect(jsonPath("$.content[0].transaction.transactionType").value("PAYMENT"))
            .andExpect(jsonPath("$.content[0].transaction.typeLabel").isNotEmpty())
            .andExpect(jsonPath("$.content[0].transaction.direction").value("OUT"))
            .andExpect(jsonPath("$.content[0].transaction.amount").value(250.00))
            .andExpect(jsonPath("$.content[0].transaction.clientId").value(client.id().toString()))
            .andExpect(
                jsonPath("$.content[0].transaction.matterId").value(client.matter().toString()))
            .andExpect(jsonPath("$.content[0].account.id").value(b.toString()))
            .andExpect(jsonPath("$.content[0].account.accountName").value("Trust Account 2"))
            .andExpect(jsonPath("$.content[0].account.accountNumberLast4").value("4821"))
            .andExpect(jsonPath("$.content[0].account.accountType").value("GENERAL"))
            .andExpect(jsonPath("$.content[0].account.status").value("ACTIVE"))
            .andExpect(jsonPath("$.content[0].account.isPrimary").value(false))
            .andExpect(jsonPath("$.content[0].clientName").value(client.name()))
            .andExpect(jsonPath("$.content[0].matterName").value(matterName(books, client)))
            .andExpect(jsonPath("$.content[0].recordedByName").value("Firm Owner"))
            .andExpect(jsonPath("$.content[0].approvalMode").value("SINGLE"))
            .andExpect(jsonPath("$.content[0].firstApprovedBy").value(nullValue()))
            .andExpect(jsonPath("$.content[0].firstApprovedByName").value(nullValue()))
            .andReturn()
            .getResponse()
            .getContentAsString();

    // HB-10: never the full account number
    assertThat(body).doesNotContain(FULL_NUMBER);
    // A primary account says so
    var onA = books.tenant().requestPayment(a, client, "10.00", MARCH_1.plusDays(1));
    mockMvc
        .perform(get(URL).with(books.owner()))
        .andExpect(jsonPath("$.content[1].transaction.id").value(onA.toString()))
        .andExpect(jsonPath("$.content[1].account.id").value(a.toString()))
        .andExpect(jsonPath("$.content[1].account.isPrimary").value(true));
    books.tenant().assertFirmBalanced();
  }

  /** The eight kinds a row can await approval as; a deposit and both transfer legs never do. */
  @Test
  void everyProducerType_isListed_andNothingElse() throws Exception {
    var books = books("org_pend_appr_types");
    var tenant = books.tenant();
    var a = tenant.freshAccount(false);
    var b = tenant.freshAccount(false);
    var client = tenant.newClient("producer");
    var other = tenant.newClient("producer other");
    var deposit = tenant.deposit(a, client, "10000.00");
    tenant.deposit(b, client, "10000.00");
    tenant.transfer(a, client, other, "20.00");

    var payment = tenant.requestPayment(a, client, "10.00");
    var refund = tenant.requestRefund(b, client, "11.00");
    var feeTransfer = tenant.requestFeeTransfer(a, client).transactionId();
    var smallDeposit = tenant.deposit(b, client, "12.00");
    var contra = tenant.reverse(b, smallDeposit, Expected.none()).id();
    var allocation = allocate(books, unidentifiedItem(books, a, "13.00"), client);
    var fundPayment = payToFund(books, unidentifiedItem(books, b, "14.00"));
    var s864 =
        tenant
            .requestPlacement(
                a,
                tenant.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION),
                client,
                "15.00")
            .depositTransactionId();
    var s863 =
        tenant
            .requestPlacement(
                b, tenant.freshInvestmentAccount(InvestmentBasis.FIRM_DISCRETION), null, "16.00")
            .depositTransactionId();

    var rows = rowsById(books, URL);
    assertThat(rows.keySet())
        .containsExactlyInAnyOrder(
            payment.toString(),
            refund.toString(),
            feeTransfer.toString(),
            contra.toString(),
            allocation.toString(),
            fundPayment.toString(),
            s864.toString(),
            s863.toString())
        .doesNotContain(deposit.toString());
    assertThat(rows.values())
        .extracting(row -> transaction(row).get("transactionType"))
        .containsExactlyInAnyOrder(
            "PAYMENT",
            "REFUND",
            "FEE_TRANSFER",
            "REVERSAL",
            "UNIDENT_ALLOC_OUT",
            "UNIDENT_FUND_PAY",
            "INV_PLACE",
            "FIRM_INV_PLACE");
    // Each on its own account
    assertThat(
            List.of(payment, feeTransfer, allocation, s864).stream()
                .map(id -> account(rows.get(id.toString())).get("id")))
        .containsOnly(a.toString());
    assertThat(
            List.of(refund, contra, fundPayment, s863).stream()
                .map(id -> account(rows.get(id.toString())).get("id")))
        .containsOnly(b.toString());
    // A row on a ledger that is no client's names none; its description says where the money goes
    for (var id : List.of(allocation, fundPayment, s863)) {
      var row = rows.get(id.toString());
      assertThat(row.get("clientName")).as("client of %s", transaction(row)).isNull();
      assertThat(row.get("matterName")).isNull();
      assertThat((String) transaction(row).get("description")).isNotBlank();
      assertThat(row.get("recordedByName")).isEqualTo("Firm Owner");
    }
    for (var id : List.of(payment, refund, feeTransfer, contra, s864)) {
      var row = rows.get(id.toString());
      assertThat(row.get("clientName"))
          .as("client of %s", transaction(row))
          .isEqualTo(client.name());
      assertThat(row.get("matterName")).isEqualTo(matterName(books, client));
    }
    // A pending contra of a deposit takes money out: its direction comes from its original
    assertThat(transaction(rows.get(contra.toString())).get("direction")).isEqualTo("OUT");
    tenant.assertFirmBalanced();
  }

  /** Oldest first by date, then by the order raised; a client sort neither breaks it nor fails. */
  @Test
  void orderIsDateThenCreated_pagedAndClamped_aClientSortIsIgnored() throws Exception {
    var books = books("org_pend_appr_order");
    var tenant = books.tenant();
    var a = tenant.freshAccount(false);
    var b = tenant.freshAccount(false);
    var client = tenant.newClient("order");
    tenant.deposit(a, client, "1000.00");
    tenant.deposit(b, client, "1000.00");
    var third = tenant.requestPayment(a, client, "30.00", MARCH_1.plusDays(4));
    var fourth = tenant.requestPayment(b, client, "5.00", MARCH_1.plusDays(4));
    var fifth = tenant.requestPayment(a, client, "90.00", MARCH_1.plusDays(9));
    var first = tenant.requestPayment(b, client, "60.00", MARCH_1);
    var second = tenant.requestPayment(a, client, "1.00", MARCH_1.plusDays(2));
    var expected =
        List.of(first, second, third, fourth, fifth).stream().map(UUID::toString).toList();

    assertThat(ids(books, URL)).containsExactlyElementsOf(expected);
    var paged = new ArrayList<String>();
    for (int page = 0; page < 3; page++) {
      paged.addAll(ids(books, URL + "?page=" + page + "&size=2"));
    }
    assertThat(paged).containsExactlyElementsOf(expected);
    mockMvc
        .perform(get(URL + "?page=2&size=2").with(books.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.number").value(2))
        .andExpect(jsonPath("$.page.size").value(2))
        .andExpect(jsonPath("$.page.totalPages").value(3))
        .andExpect(jsonPath("$.page.totalElements").value(5));

    // The size is clamped to 100; a page past the end is empty and keeps the count
    mockMvc
        .perform(get(URL + "?size=500").with(books.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.size").value(100))
        .andExpect(jsonPath("$.page.totalElements").value(5));
    mockMvc
        .perform(get(URL + "?page=9&size=2").with(books.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").value(empty()))
        .andExpect(jsonPath("$.page.totalElements").value(5))
        .andExpect(jsonPath("$.page.totalPages").value(3));

    assertThat(ids(books, URL + "?sort=amount,desc")).containsExactlyElementsOf(expected);
    assertThat(ids(books, URL + "?sort=nonsense,desc")).containsExactlyElementsOf(expected);
    tenant.assertFirmBalanced();
  }

  /** The mode is the account's own rule for the amount, and the one approving then applies. */
  @Test
  void approvalModeFollowsTheAccountsOwnRule() throws Exception {
    var books = books("org_pend_appr_mode");
    var tenant = books.tenant();
    var single = tenant.freshAccount(false);
    var alwaysDual = tenant.freshAccount(true);
    var fromThousand = tenant.freshAccount(true, new BigDecimal("1000.00"));
    var client = tenant.newClient("mode");
    tenant.deposit(single, client, "9000.00");
    tenant.deposit(alwaysDual, client, "9000.00");
    tenant.deposit(fromThousand, client, "9000.00");
    var onSingle = tenant.requestPayment(single, client, "5000.00");
    var onDual = tenant.requestPayment(alwaysDual, client, "1.00");
    var below = tenant.requestPayment(fromThousand, client, "999.99");
    var at = tenant.requestPayment(fromThousand, client, "1000.00");
    var above = tenant.requestPayment(fromThousand, client, "1000.01");
    // The rule is for every kind, not payments only
    var allocation = allocate(books, unidentifiedItem(books, alwaysDual, "7.00"), client);

    var rows = rowsById(books, URL);
    assertThat(modeOf(rows, onSingle)).isEqualTo("SINGLE");
    assertThat(modeOf(rows, onDual)).isEqualTo("DUAL");
    assertThat(modeOf(rows, below)).isEqualTo("SINGLE");
    assertThat(modeOf(rows, at)).isEqualTo("DUAL");
    assertThat(modeOf(rows, above)).isEqualTo("DUAL");
    assertThat(modeOf(rows, allocation)).isEqualTo("DUAL");

    // Parity with what one approval does
    approve(below, books.approver())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"));
    for (var dual : List.of(at, above, onDual, allocation)) {
      approve(dual, books.approver())
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("AWAITING_APPROVAL"));
    }
    approve(onSingle, books.approver())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"));
    assertThat(ids(books, URL))
        .containsExactlyInAnyOrder(
            at.toString(), above.toString(), onDual.toString(), allocation.toString());
    tenant.assertFirmBalanced();
  }

  /**
   * Dual mode's first approval (the recorder may give it) leaves the row listed, naming who gave
   * it; the same member's second is refused, another member's takes the row off the list.
   */
  @Test
  void dualMode_theFirstApproverIsListed() throws Exception {
    var books = books("org_pend_appr_dual");
    var tenant = books.tenant();
    var account = tenant.freshAccount(true);
    var client = tenant.newClient("dual");
    tenant.deposit(account, client, "500.00");
    var payment = tenant.requestPayment(account, client, "100.00");
    var waiting = tenant.requestPayment(account, client, "50.00", MARCH_1.plusDays(1));

    approve(payment, books.owner())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("AWAITING_APPROVAL"));

    mockMvc
        .perform(get(URL).with(books.approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].transaction.id").value(payment.toString()))
        .andExpect(jsonPath("$.content[0].approvalMode").value("DUAL"))
        .andExpect(
            jsonPath("$.content[0].firstApprovedBy").value(books.firm().ownerId().toString()))
        .andExpect(jsonPath("$.content[0].firstApprovedByName").value("Firm Owner"))
        .andExpect(jsonPath("$.content[1].transaction.id").value(waiting.toString()))
        .andExpect(jsonPath("$.content[1].firstApprovedBy").value(nullValue()))
        .andExpect(jsonPath("$.content[1].firstApprovedByName").value(nullValue()));

    approve(payment, books.owner())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Duplicate approver"))
        .andExpect(
            jsonPath("$.detail")
                .value("Second approver must be different from the first approver"));
    assertThat(ids(books, URL)).containsExactly(payment.toString(), waiting.toString());

    approve(payment, books.approver())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"));
    mockMvc
        .perform(get(URL).with(books.owner()))
        .andExpect(jsonPath("$.page.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].transaction.id").value(contains(waiting.toString())));
    tenant.assertFirmBalanced();
  }

  /** Approving and rejecting work from a listed id, on the row's own account. */
  @Test
  void approveAndRejectFromTheListedId() throws Exception {
    var books = books("org_pend_appr_act");
    var tenant = books.tenant();
    var a = tenant.freshAccount(false);
    var b = tenant.freshAccount(false);
    var client = tenant.newClient("act");
    tenant.deposit(a, client, "1000.00");
    tenant.deposit(b, client, "1000.00");
    tenant.requestPayment(b, client, "250.00");
    tenant.requestPayment(a, client, "75.00", MARCH_1.plusDays(1));
    var listed = ids(books, URL);
    assertThat(listed).hasSize(2);
    var onB = UUID.fromString(listed.getFirst());
    var onA = UUID.fromString(listed.getLast());

    approve(onB, books.owner())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Self-approval not allowed"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "The transaction recorder cannot be the sole approver. A different member with"
                        + " APPROVE_TRUST_PAYMENT capability must approve this transaction."));
    assertThat(ids(books, URL)).containsExactlyElementsOf(listed);

    approve(onB, books.approver())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"));
    assertThat(cashbook(books, b)).isEqualByComparingTo("750.00");
    assertThat(tenant.clientLedger(b, client)).isEqualByComparingTo("750.00");
    assertThat(cashbook(books, a)).isEqualByComparingTo("1000.00");
    assertThat(tenant.clientLedger(a, client)).isEqualByComparingTo("1000.00");
    assertThat(ids(books, URL)).containsExactly(onA.toString());

    approve(onB, books.approver())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot approve transaction"))
        .andExpect(
            jsonPath("$.detail")
                .value("Transaction must be in AWAITING_APPROVAL status to be approved"));

    reject(onA, books.approver())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));
    mockMvc
        .perform(get(URL).with(books.owner()))
        .andExpect(jsonPath("$.content").value(empty()))
        .andExpect(jsonPath("$.page.totalElements").value(0));
    assertThat(cashbook(books, a)).isEqualByComparingTo("1000.00");
    tenant.assertFirmBalanced();
  }

  /**
   * HB-4, D-74: the close-vs-raise race leaves a pending row on a closed account. It is listed as
   * closed, is not approved, and can be rejected. The close guard refuses such a close, so the
   * account is put to CLOSED in the table (D-17).
   */
  @Test
  void afterTheAccountCloses_listedAsClosed_approveRefused_rejectWorks() throws Exception {
    var books = books("org_pend_appr_closed");
    var tenant = books.tenant();
    var account = tenant.freshAccount(false);
    var client = tenant.newClient("closed account");
    tenant.deposit(account, client, "100.00");
    var payment = tenant.requestPayment(account, client, "40.00");
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET status = 'CLOSED', closed_date = ? WHERE id = ?"
            .formatted(tenant.schema()),
        tenant.today(),
        account);

    mockMvc
        .perform(get(URL).with(books.approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].transaction.id").value(payment.toString()))
        .andExpect(jsonPath("$.content[0].account.id").value(account.toString()))
        .andExpect(jsonPath("$.content[0].account.status").value("CLOSED"));
    approve(payment, books.approver())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot approve transaction"))
        .andExpect(jsonPath("$.detail").value("Trust account is closed"));
    assertThat(tenant.statusOf(payment)).isEqualTo("AWAITING_APPROVAL");

    reject(payment, books.approver())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));
    assertThat(ids(books, URL)).isEmpty();
    assertThat(cashbook(books, account)).isEqualByComparingTo("100.00");
    assertThat(tenant.clientLedger(account, client)).isEqualByComparingTo("100.00");
  }

  /**
   * P-7, HB-13: an item raised before its matter closed stays listed; approving it is refused with
   * the closed-matter text (an allocation's too, though its row names no matter) and posts nothing;
   * rejecting it works.
   */
  @Test
  void itemOnASinceClosedMatter_listed_approveRefused_rejectWorks() throws Exception {
    var orgId = "org_pend_appr_matter";
    var schema =
        provisioningService.provisionTenant(orgId, "Firm " + orgId, "legal-za").schemaName();
    var books = books(orgId, schema);
    TestMatterLockHelper.enableModules(
        schema,
        transactionTemplate,
        orgSettingsService,
        orgSettingsRepository,
        "trust_accounting",
        "matter_closure");
    var tenant = books.tenant();
    var account = tenant.freshAccount(false);
    var client = tenant.newClient("closed matter");
    tenant.deposit(account, client, "1000.00");
    var payment = tenant.requestPayment(account, client, "300.00");
    var allocation = allocate(books, unidentifiedItem(books, account, "250.00"), client);

    TestMatterLockHelper.lock(mockMvc, books.owner(), client.matter(), "CLOSED");

    assertThat(ids(books, URL))
        .containsExactlyInAnyOrder(payment.toString(), allocation.toString());
    for (var pending : List.of(payment, allocation)) {
      approve(pending, books.approver())
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.status").value(400))
          .andExpect(jsonPath("$.title").value("Matter is closed"))
          .andExpect(
              jsonPath("$.detail")
                  .value("This matter is closed. Reopen it to post trust money to it."));
      assertThat(tenant.statusOf(pending)).isEqualTo("AWAITING_APPROVAL");
    }
    assertThat(tenant.clientLedger(account, client)).isEqualByComparingTo("1000.00");

    reject(payment, books.approver())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));
    assertThat(ids(books, URL)).containsExactly(allocation.toString());
    tenant.assertFirmBalanced();
  }

  @Test
  void moduleOff_is403() throws Exception {
    var orgId = "org_pend_appr_nomod";
    provisioningService.provisionTenant(orgId, "Pending Approvals No Module", null);
    TestMemberHelper.syncMember(
        mockMvc, orgId, "user_pend_appr_nomod", "pend_appr_nomod@test.com", "No Module", "owner");
    mockMvc
        .perform(get(URL).with(TestJwtFactory.ownerJwt(orgId, "user_pend_appr_nomod")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Module not enabled"))
        .andExpect(jsonPath("$.moduleId").value("trust_accounting"));
  }

  /** X1: seeing is not approving. VIEW_TRUST reads; a system member may not approve or reject. */
  @Test
  void withoutViewTrust_is403_andAMemberReadsButMayNotAct() throws Exception {
    var books = books("org_pend_appr_gate");
    var tenant = books.tenant();
    var orgId = books.firm().orgId();
    var account = tenant.freshAccount(false);
    var client = tenant.newClient("gate");
    tenant.deposit(account, client, "100.00");
    var payment = tenant.requestPayment(account, client, "40.00");
    var noTrust =
        TestMemberHelper.syncMember(
            mockMvc,
            orgId,
            "user_pend_appr_no_trust",
            "pend_appr_no_trust@test.com",
            "No Trust",
            "member");
    TestMemberHelper.syncMember(
        mockMvc, orgId, "user_pend_appr_member", "pend_appr_member@test.com", "Member", "member");
    var role =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(books.owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"No trust","description":"Test role","capabilities":["VIEW_LEGAL"]}
                        """))
            .andExpect(status().isCreated())
            .andReturn();
    mockMvc
        .perform(
            put("/api/members/" + noTrust + "/role")
                .with(books.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}"
                        .formatted(
                            JsonPath.<String>read(
                                role.getResponse().getContentAsString(), "$.id"))))
        .andExpect(status().isOk());

    mockMvc
        .perform(get(URL).with(TestJwtFactory.memberJwt(orgId, "user_pend_appr_no_trust")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));

    var member = TestJwtFactory.memberJwt(orgId, "user_pend_appr_member");
    mockMvc
        .perform(get(URL).with(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].transaction.id").value(contains(payment.toString())));
    for (var refused : List.of(approve(payment, member), reject(payment, member))) {
      refused
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.status").value(403))
          .andExpect(jsonPath("$.title").value("Access denied"))
          .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));
    }
    assertThat(tenant.statusOf(payment)).isEqualTo("AWAITING_APPROVAL");
  }

  /** HB-11: another firm's items are never listed, and their ids are unknown here. */
  @Test
  void anotherFirmsItems_areNeverListed_andTheirIdsAre404() throws Exception {
    var ours = books("org_pend_appr_iso_a");
    var theirs = books("org_pend_appr_iso_b");
    var mine = pendingPayment(ours);
    var other = pendingPayment(theirs);

    assertThat(ids(ours, URL)).containsExactly(mine.toString());
    assertThat(ids(theirs, URL)).containsExactly(other.toString());
    for (var refused : List.of(approve(mine, theirs.approver()), reject(mine, theirs.approver()))) {
      refused
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.status").value(404))
          .andExpect(jsonPath("$.title").value("TrustTransaction not found"))
          .andExpect(jsonPath("$.detail").value("No trusttransaction found with id " + mine));
    }
    assertThat(ours.tenant().statusOf(mine)).isEqualTo("AWAITING_APPROVAL");
  }

  /**
   * Names are read in batches: two rows and eight, each with a client, a matter and (in turn) an
   * account and a recorder of its own, cost the same statements.
   */
  @Test
  void theNamesAreReadInBatches() throws Exception {
    var books = books("org_pend_appr_batch");
    var byOwner = books.tenant();
    var byApprover =
        fixture.tenant(books.firm().schema(), books.firm().orgId(), books.approverId());
    Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    assertThat(stats.isStatisticsEnabled())
        .as("hibernate.generate_statistics must be on in application-test.yml")
        .isTrue();

    raiseOnOneOfTheirOwn(byOwner);
    raiseOnOneOfTheirOwn(byApprover);
    long forTwo = statementsToList(books, stats, 2);
    for (int i = 0; i < 3; i++) {
      raiseOnOneOfTheirOwn(byOwner);
      raiseOnOneOfTheirOwn(byApprover);
    }
    long forEight = statementsToList(books, stats, 8);

    assertThat(forEight).isEqualTo(forTwo);
    assertThat(forEight).isLessThanOrEqualTo(8);
  }

  // --- helpers ---

  private static void raiseOnOneOfTheirOwn(TrustBooksFixture.Tenant tenant) {
    var account = tenant.freshAccount(false);
    var client = tenant.newClient("batch");
    tenant.deposit(account, client, "100.00");
    tenant.requestPayment(account, client, "40.00");
  }

  private long statementsToList(Books books, Statistics stats, int rows) {
    var statements = new long[1];
    books
        .tenant()
        .as(
            books.approverId(),
            () -> {
              var page = PageRequest.of(0, 20);
              transactionService.listPendingApprovals(page); // warm-up (plan caches), not counted
              stats.clear();
              var listed = transactionService.listPendingApprovals(page);
              statements[0] = stats.getPrepareStatementCount();
              assertThat(listed.getContent()).hasSize(rows);
              assertThat(listed.getContent())
                  .extracting(PendingApprovalResponse::clientName)
                  .doesNotContainNull()
                  .doesNotHaveDuplicates();
            });
    return statements[0];
  }

  private Books books(String orgId) throws Exception {
    var firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
    return books(firm);
  }

  /** A firm provisioned by the caller (a profile of its own): its owner is synced here. */
  private Books books(String orgId, String schema) throws Exception {
    var subject = "user_" + orgId + "_owner";
    var ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, orgId, subject, orgId + "_owner@test.com", "Firm Owner", "owner"));
    return books(
        new TestTrustFirm(
            mockMvc, orgId, schema, ownerId, TestJwtFactory.ownerJwt(orgId, subject)));
  }

  private Books books(TestTrustFirm firm) throws Exception {
    var subject = "user_" + firm.orgId() + "_approver";
    var approverId =
        TestMemberHelper.syncMember(
            mockMvc,
            firm.orgId(),
            subject,
            firm.orgId() + "_approver@test.com",
            "Firm Approver",
            "admin");
    return new Books(
        firm,
        fixture.tenant(firm.schema(), firm.orgId(), firm.ownerId()),
        UUID.fromString(approverId),
        TestJwtFactory.adminJwt(firm.orgId(), subject));
  }

  private UUID pendingPayment(Books books) {
    var account = books.tenant().freshAccount(false);
    var client = books.tenant().newClient("pending");
    books.tenant().deposit(account, client, "100.00");
    return books.tenant().requestPayment(account, client, "40.00");
  }

  private ResultActions approve(UUID id, JwtRequestPostProcessor member) throws Exception {
    return mockMvc.perform(post("/api/trust-transactions/" + id + "/approve").with(member));
  }

  private ResultActions reject(UUID id, JwtRequestPostProcessor member) throws Exception {
    return mockMvc.perform(
        post("/api/trust-transactions/" + id + "/reject")
            .with(member)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"Not for payment\"}"));
  }

  /** A HELD unidentified deposit received on March 1; returns the item's id. */
  private UUID unidentifiedItem(Books books, UUID account, String amount) {
    var row = books.tenant().unidentifiedDepositDirect(account, amount, MARCH_1);
    return jdbc.queryForObject(
        "SELECT id FROM \"%s\".unidentified_deposits WHERE deposit_transaction_id = ?"
            .formatted(books.tenant().schema()),
        UUID.class,
        row);
  }

  private UUID allocate(Books books, UUID item, TrustBooksFixture.Client client) throws Exception {
    return resolution(
        books,
        "/api/unidentified-deposits/" + item + "/allocate",
        "{\"clientId\":\"%s\",\"matterId\":\"%s\"}".formatted(client.id(), client.matter()));
  }

  private UUID payToFund(Books books, UUID item) throws Exception {
    return resolution(
        books,
        "/api/unidentified-deposits/" + item + "/pay-to-fund",
        "{\"reference\":\"FUND-1\",\"transactionDate\":\"%s\"}".formatted(MARCH_1.plusDays(1)));
  }

  private UUID resolution(Books books, String url, String body) throws Exception {
    return UUID.fromString(
        JsonPath.read(
            mockMvc
                .perform(
                    post(url)
                        .with(books.owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$.resolutionTransactionId"));
  }

  private String matterName(Books books, TrustBooksFixture.Client client) {
    return jdbc.queryForObject(
        "SELECT name FROM \"%s\".projects WHERE id = ?".formatted(books.tenant().schema()),
        String.class,
        client.matter());
  }

  private BigDecimal cashbook(Books books, UUID account) throws Exception {
    Number balance =
        JsonPath.read(
            body(books, "/api/trust-accounts/" + account + "/cashbook-balance"), "$.balance");
    return new BigDecimal(balance.toString());
  }

  private List<String> perAccount(Books books, UUID account) throws Exception {
    return JsonPath.read(
        body(books, "/api/trust-accounts/" + account + "/pending-approvals"), "$[*].id");
  }

  private List<String> ids(Books books, String url) throws Exception {
    return JsonPath.read(body(books, url), "$.content[*].transaction.id");
  }

  /** The listed rows by transaction id. */
  private Map<String, Map<String, Object>> rowsById(Books books, String url) throws Exception {
    List<Map<String, Object>> content = JsonPath.read(body(books, url), "$.content");
    var rows = new HashMap<String, Map<String, Object>>();
    content.forEach(row -> rows.put((String) transaction(row).get("id"), row));
    return rows;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> transaction(Map<String, Object> row) {
    return (Map<String, Object>) row.get("transaction");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> account(Map<String, Object> row) {
    return (Map<String, Object>) row.get("account");
  }

  private static Object modeOf(Map<String, Map<String, Object>> rows, UUID id) {
    return rows.get(id.toString()).get("approvalMode");
  }

  private String body(Books books, String url) throws Exception {
    return mockMvc
        .perform(get(url).with(books.owner()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }
}
