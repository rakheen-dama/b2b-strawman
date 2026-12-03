package io.b2mash.b2b.b2bstrawman.testutil;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnBatch;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnBatchRepository;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnDataset;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnSignOff;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.CreateTrustAccountRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.creditor.UnidentifiedDeposit;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.creditor.UnidentifiedDepositRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestment;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.InvestmentInterestResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.PlaceInvestmentRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.RecordInvestmentInterestRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.ReverseInterestRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.TrustInvestmentResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.WithdrawInvestmentRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.OpeningAuthorities;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.OpeningAuthority;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustPostingService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransaction;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordDepositRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordFeeTransferRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordPaymentRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordRefundRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordTransferRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.ReverseRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.TrustTransactionResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Shared setup and posting steps for {@link TrustBooksHarness}-backed tests (Phase 92, slice 649A
 * onwards). Every posting step runs through the production {@link TrustTransactionService} inside
 * {@link TrustBooksHarness#assertMoves}, so a caller states only what each step must move.
 *
 * <p>Usage: provision a tenant and sync its members (MockMvc stays in the test class), call {@link
 * #enableTrustModule}, then work through a {@link Tenant} from {@link #tenant}. Follow the
 * harness's rules of use (fresh non-primary account per test method, {@code assertFirmBalanced} in
 * {@code @AfterAll}, past posting dates).
 *
 * <p>The fixture is a stateless singleton apart from a uniqueness counter, so classes sharing a
 * Spring context may use it concurrently.
 */
@Component
@Profile("test")
public final class TrustBooksFixture {

  /** Capabilities bound for every acting member (maker, approver, rejecter). */
  public static final Set<String> TRUST_CAPABILITIES =
      Set.of("APPROVE_TRUST_PAYMENT", "MANAGE_TRUST", "VIEW_TRUST");

  /** Posting date of every fixture row — in the past, so it counts in today's figures. */
  public static final LocalDate POSTING_DATE = LocalDate.of(2026, 3, 1);

  /** The reason {@link Tenant#reverseInterest(UUID, Expected, UUID)} gives (required, D-2). */
  public static final String INTEREST_REVERSAL_REASON = "trust books fixture: interest reversed";

  private final AtomicInteger sequence = new AtomicInteger();

  /** The drafts {@link #draftOn} inserted (FU-95-2b), so {@link #draftAsAt} re-dates only those. */
  private final Set<UUID> placeholderDrafts = ConcurrentHashMap.newKeySet();

  private final TrustBooksHarness harness;
  private final TransactionTemplate transactionTemplate;
  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final OrgSettingsService orgSettingsService;
  private final OrgSettingsRepository orgSettingsRepository;
  private final TrustAccountService trustAccountService;
  private final TrustTransactionService transactionService;
  private final TrustTransactionRepository transactionRepository;
  private final TrustPostingService postingService;
  private final CustomerRepository customerRepository;
  private final ProjectRepository projectRepository;
  private final TrustInvestmentService investmentService;
  private final TakeOnBatchRepository takeOnBatchRepository;
  private final TrustAccountRepository trustAccountRepository;
  private final UnidentifiedDepositRepository unidentifiedDepositRepository;
  private final TrustInvestmentRepository trustInvestmentRepository;

  public TrustBooksFixture(
      TrustBooksHarness harness,
      TransactionTemplate transactionTemplate,
      JdbcTemplate jdbc,
      Clock clock,
      OrgSettingsService orgSettingsService,
      OrgSettingsRepository orgSettingsRepository,
      TrustAccountService trustAccountService,
      TrustTransactionService transactionService,
      TrustTransactionRepository transactionRepository,
      TrustPostingService postingService,
      CustomerRepository customerRepository,
      ProjectRepository projectRepository,
      TrustInvestmentService investmentService,
      TakeOnBatchRepository takeOnBatchRepository,
      TrustAccountRepository trustAccountRepository,
      UnidentifiedDepositRepository unidentifiedDepositRepository,
      TrustInvestmentRepository trustInvestmentRepository) {
    this.harness = harness;
    this.transactionTemplate = transactionTemplate;
    this.jdbc = jdbc;
    this.clock = clock;
    this.orgSettingsService = orgSettingsService;
    this.orgSettingsRepository = orgSettingsRepository;
    this.trustAccountService = trustAccountService;
    this.transactionService = transactionService;
    this.transactionRepository = transactionRepository;
    this.postingService = postingService;
    this.customerRepository = customerRepository;
    this.projectRepository = projectRepository;
    this.investmentService = investmentService;
    this.takeOnBatchRepository = takeOnBatchRepository;
    this.trustAccountRepository = trustAccountRepository;
    this.unidentifiedDepositRepository = unidentifiedDepositRepository;
    this.trustInvestmentRepository = trustInvestmentRepository;
  }

  /**
   * FU-95-2b: the wizard records or manually matches a statement line only while a DRAFT
   * reconciliation uses the line's statement (it creates the draft at "Review Matches", before step
   * 4 shows Record and Match). A test that records or matches a line without driving the wizard
   * first puts a draft on the statement with this helper. Idempotent: returns the DRAFT already on
   * {@code statementId}, else inserts one straight into the table (as the other {@code *Direct}
   * helpers do: no period rules, nothing calculated) as at the statement's period end, or the first
   * later day the account has no reconciliation to (one per account and period end). Plain JDBC in
   * {@code schema}, so a test without a {@link Tenant} can call it. Returns the draft's id.
   */
  public UUID draftOn(String schema, UUID statementId) {
    var existing =
        jdbc.queryForList(
            ("SELECT id FROM \"%s\".trust_reconciliations WHERE bank_statement_id = ?"
                    + " AND status = 'DRAFT' ORDER BY id LIMIT 1")
                .formatted(schema),
            UUID.class,
            statementId);
    if (!existing.isEmpty()) {
      return existing.getFirst();
    }
    var statement =
        jdbc.queryForMap(
            "SELECT trust_account_id, period_end FROM \"%s\".bank_statements WHERE id = ?"
                .formatted(schema),
            statementId);
    var account = (UUID) statement.get("trust_account_id");
    var periodEnd = ((java.sql.Date) statement.get("period_end")).toLocalDate();
    while (Boolean.TRUE.equals(
        jdbc.queryForObject(
            ("SELECT EXISTS (SELECT 1 FROM \"%s\".trust_reconciliations"
                    + " WHERE trust_account_id = ? AND period_end = ?)")
                .formatted(schema),
            Boolean.class,
            account,
            periodEnd))) {
      periodEnd = periodEnd.plusDays(1);
    }
    var id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO "%s".trust_reconciliations (id, trust_account_id, period_end,
            bank_statement_id, bank_balance, cashbook_balance, client_ledger_total,
            adjusted_bank_balance, status)
        VALUES (?, ?, ?, ?, 0, 0, 0, 0, 'DRAFT')
        """
            .formatted(schema),
        id,
        account,
        periodEnd,
        statementId);
    placeholderDrafts.add(id);
    return id;
  }

  /**
   * FU-95-2b: the test is about to start its reconciliation of the statement as at {@code
   * periodEnd} ({@code createReconciliation}) after it matched or recorded lines through {@link
   * #draftOn}. In the wizard there is one draft, made first; so the draft {@link #draftOn} put on
   * the statement takes {@code periodEnd} here (when the account has no reconciliation to that date
   * yet), and the create then continues it instead of starting a second draft on the statement. A
   * draft the test made itself is never touched. No-op when there is no such draft.
   */
  public void draftAsAt(String schema, UUID statementId, LocalDate periodEnd) {
    var drafts =
        jdbc.queryForList(
            ("SELECT id FROM \"%s\".trust_reconciliations WHERE bank_statement_id = ?"
                    + " AND status = 'DRAFT' ORDER BY id")
                .formatted(schema),
            UUID.class,
            statementId);
    for (var id : drafts) {
      if (!placeholderDrafts.contains(id)) {
        continue;
      }
      jdbc.update(
          ("UPDATE \"%s\".trust_reconciliations r SET period_end = ? WHERE r.id = ?"
                  + " AND NOT EXISTS (SELECT 1 FROM \"%s\".trust_reconciliations o"
                  + " WHERE o.trust_account_id = r.trust_account_id AND o.period_end = ?)")
              .formatted(schema, schema),
          periodEnd,
          id,
          periodEnd);
      return;
    }
  }

  /**
   * FU-95-2b: the {@link #draftOn} draft leaves statement {@code statementId} with its matches
   * still on the statement's lines — the state a re-point of the draft to another statement leaves
   * (652C D-5: matches belong to the lines and are not released by a re-point). Written straight to
   * the table, as the draft was; only a draft {@link #draftOn} made is removed.
   */
  public void draftLeaves(String schema, UUID statementId) {
    var drafts =
        jdbc.queryForList(
            ("SELECT id FROM \"%s\".trust_reconciliations WHERE bank_statement_id = ?"
                    + " AND status = 'DRAFT'")
                .formatted(schema),
            UUID.class,
            statementId);
    assertThat(drafts).as("only the fixture's own draft uses the statement").hasSize(1);
    assertThat(placeholderDrafts).as("a draft draftOn made").contains(drafts.getFirst());
    jdbc.update(
        "DELETE FROM \"%s\".trust_reconciliations WHERE id = ?".formatted(schema),
        drafts.getFirst());
  }

  /** {@link #draftOn(String, UUID)} for the statement of line {@code lineId}. */
  public UUID draftOnLine(String schema, UUID lineId) {
    return draftOn(
        schema,
        jdbc.queryForObject(
            "SELECT bank_statement_id FROM \"%s\".bank_statement_lines WHERE id = ?"
                .formatted(schema),
            UUID.class,
            lineId));
  }

  /** Enables the {@code trust_accounting} module for the tenant (needed by the services). */
  public void enableTrustModule(String schema) {
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> {
                      var settings = orgSettingsService.getOrCreateForCurrentTenant();
                      settings.setEnabledModules(List.of("trust_accounting"));
                      orgSettingsRepository.save(settings);
                    }));
  }

  /** A handle on one provisioned tenant; {@code memberId} is the maker for every posting step. */
  public Tenant tenant(String schema, String orgId, UUID memberId) {
    return new Tenant(schema, orgId, memberId);
  }

  /** An ACTIVE client (named {@code name}) and its own trust matter (G89-F28). */
  public record Client(UUID id, UUID matter, String name) {}

  /** A bank statement and one of its lines (647A). */
  public record StatementLine(UUID statementId, UUID lineId) {}

  /** A requested fee transfer and the SENT fee note it settles. */
  public record FeeTransfer(UUID transactionId, UUID invoiceId) {}

  /**
   * One opening entry of a take-on (657A): the ledger target {@code chk_trust_txn_ledger_target}
   * needs — client + matter ({@code CLIENT}), creditor account ({@code NON_CLIENT}), investment
   * ({@code CLIENT_INVESTMENT}, {@code INTER_ACCOUNT}) — and, for {@code TAKEON_UNIDENTIFIED}, its
   * item. Dated at the authority's cutover date.
   */
  public record OpeningRow(
      UUID account,
      String type,
      String amount,
      UUID customerId,
      UUID projectId,
      UUID creditorAccountId,
      UUID investmentId,
      UUID unidentifiedDepositId,
      String reference) {

    /** A {@code CLIENT}-ledger opening row on the client's matter. */
    public static OpeningRow client(
        UUID account, String type, String amount, Client client, String reference) {
      return new OpeningRow(
          account, type, amount, client.id(), client.matter(), null, null, null, reference);
    }
  }

  /** A held unidentified deposit brought forward (657A) and its {@code TAKEON_UNIDENTIFIED} row. */
  public record TakenOnItem(UUID itemId, UUID rowId) {}

  /** An investment brought forward (657A), its placement row and (s86(3)) its funding-side row. */
  public record TakenOnInvestment(UUID investmentId, UUID placementRowId, UUID fundingRowId) {}

  /**
   * The 657A "take-on" path on the architecture §17.3.13 figures: banking account {@code g} with
   * clients {@code a} (R300 000, and a cheque {@code PAY-778} of R20 000 unpresented at cutover),
   * {@code b} (R150 000, and a deposit {@code EFT B-0001} of R5 000 not yet cleared) and {@code c}
   * (R49 500); the Fund ledger R1 250; two unidentified deposits (R2 000 received about 16 months
   * before cutover, R750 two months before); a section 86(3) investment of R100 000 in {@code i3}
   * and a section 86(4) investment of R200 000 for client {@code a} in {@code i4}. All three
   * accounts are marked taken on at {@code cutover} by {@code batch}.
   */
  public record TakeOn(
      UUID g,
      UUID i3,
      UUID i4,
      UUID batch,
      LocalDate cutover,
      OpeningAuthority authority,
      Client a,
      Client b,
      Client c,
      UUID clientRowA,
      UUID payUnpres,
      UUID payOffset,
      UUID depTransit,
      UUID depOffset,
      TakenOnItem unidentifiedOld,
      TakenOnItem unidentifiedRecent,
      TakenOnInvestment s863,
      TakenOnInvestment s864) {}

  /** The fixture's steps, bound to one tenant and its maker. */
  public final class Tenant {

    private final String schema;
    private final String orgId;
    private final UUID memberId;

    private Tenant(String schema, String orgId, UUID memberId) {
      this.schema = schema;
      this.orgId = orgId;
      this.memberId = memberId;
    }

    public String schema() {
      return schema;
    }

    public LocalDate today() {
      return LocalDate.now(clock);
    }

    /** Runs {@code action} as {@code member} (owner, {@link #TRUST_CAPABILITIES}) in the tenant. */
    public void as(UUID member, Runnable action) {
      ScopedValue.where(RequestScopes.TENANT_ID, schema)
          .where(RequestScopes.ORG_ID, orgId)
          .where(RequestScopes.MEMBER_ID, member)
          .where(RequestScopes.ORG_ROLE, "owner")
          .where(RequestScopes.CAPABILITIES, TRUST_CAPABILITIES)
          .run(action);
    }

    /** Runs {@code query} in its own transaction in the tenant schema. */
    public <T> T read(Supplier<T> query) {
      return ScopedValue.where(RequestScopes.TENANT_ID, schema)
          .call(() -> transactionTemplate.execute(tx -> query.get()));
    }

    // --- setup -----------------------------------------------------------------------------

    /** A fresh non-primary GENERAL account (a tenant holds one primary GENERAL account). */
    public UUID freshAccount(boolean dualApproval) {
      return freshAccount(dualApproval, null);
    }

    /**
     * As {@link #freshAccount(boolean)}, with a payment-approval threshold: in dual mode a row
     * below it needs one approval only (null = dual approval always).
     */
    public UUID freshAccount(boolean dualApproval, BigDecimal paymentApprovalThreshold) {
      var n = sequence.incrementAndGet();
      var id = new UUID[1];
      as(
          memberId,
          () ->
              id[0] =
                  trustAccountService
                      .createTrustAccount(
                          new CreateTrustAccountRequest(
                              "Trust Books " + n,
                              "First National Bank",
                              "250655",
                              "TB-" + n,
                              "GENERAL",
                              false,
                              dualApproval,
                              paymentApprovalThreshold,
                              LocalDate.of(2026, 1, 1),
                              "649A harness account"))
                      .id());
      return id[0];
    }

    /**
     * A fresh INVESTMENT account holding money of {@code basis} — section 86(3) ({@code
     * FIRM_DISCRETION}) or section 86(4) ({@code CLIENT_INSTRUCTION}) (648C, 648A).
     */
    public UUID freshInvestmentAccount(InvestmentBasis basis) {
      var n = sequence.incrementAndGet();
      var id = new UUID[1];
      as(
          memberId,
          () ->
              id[0] =
                  trustAccountService
                      .createTrustAccount(
                          new CreateTrustAccountRequest(
                              "Trust Books Investment " + n,
                              "Investec",
                              "580105",
                              "TBI-" + n,
                              "INVESTMENT",
                              false,
                              false,
                              null,
                              LocalDate.of(2026, 1, 1),
                              "648A harness investment account",
                              basis))
                      .id());
      return id[0];
    }

    /** An ACTIVE client with its own trust matter (G89-F28). */
    public Client newClient(String label) {
      var n = sequence.incrementAndGet();
      var name = "Trust Books " + label + " " + n;
      UUID client =
          read(
              () ->
                  customerRepository
                      .save(
                          TestCustomerFactory.createActiveCustomer(
                              name, "trust_books_" + n + "@test.com", memberId))
                      .getId());
      var matter =
          TestTrustMatterHelper.openClientMatter(
              schema,
              transactionTemplate,
              projectRepository,
              client,
              "Trust books matter " + n,
              memberId);
      return new Client(client, matter, name);
    }

    /** The same client on a second, newly opened trust matter of its own (FU-5). */
    public Client onNewMatter(Client client) {
      var n = sequence.incrementAndGet();
      var matter =
          TestTrustMatterHelper.openClientMatter(
              schema,
              transactionTemplate,
              projectRepository,
              client.id(),
              "Trust books matter " + n,
              memberId);
      return new Client(client.id(), matter, client.name());
    }

    // --- posting paths (each asserted through TrustBooksHarness.assertMoves) ----------------

    /** Path 1: a deposit posts immediately (RECORDED) and moves cashbook and client together. */
    public UUID deposit(UUID account, Client client, String amount) {
      return deposit(account, client, amount, POSTING_DATE);
    }

    /** As {@link #deposit(UUID, Client, String)}, dated {@code transactionDate} (FU-5). */
    public UUID deposit(UUID account, Client client, String amount, LocalDate transactionDate) {
      var id = new UUID[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  Expected.cashbookAndClient(amount),
                  () ->
                      id[0] =
                          transactionService
                              .recordDeposit(
                                  account,
                                  new RecordDepositRequest(
                                      client.id(),
                                      client.matter(),
                                      new BigDecimal(amount),
                                      reference("DEP"),
                                      "Deposit",
                                      transactionDate))
                              .id()));
      assertThat(statusOf(id[0])).isEqualTo("RECORDED");
      return id[0];
    }

    /** A requested payment awaits approval and moves nothing. */
    public UUID requestPayment(UUID account, Client client, String amount) {
      return requestPayment(account, client, amount, POSTING_DATE);
    }

    /** As {@link #requestPayment(UUID, Client, String)}, dated {@code transactionDate} (FU-9). */
    public UUID requestPayment(
        UUID account, Client client, String amount, LocalDate transactionDate) {
      var id = new UUID[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  Expected.none(),
                  () ->
                      id[0] =
                          transactionService
                              .recordPayment(
                                  account,
                                  new RecordPaymentRequest(
                                      client.id(),
                                      client.matter(),
                                      new BigDecimal(amount),
                                      reference("PAY"),
                                      "Payment",
                                      transactionDate))
                              .id()));
      assertThat(statusOf(id[0])).isEqualTo("AWAITING_APPROVAL");
      return id[0];
    }

    /** A requested refund awaits approval and moves nothing. */
    public UUID requestRefund(UUID account, Client client, String amount) {
      return requestRefund(account, client, amount, POSTING_DATE);
    }

    /** As {@link #requestRefund(UUID, Client, String)}, dated {@code transactionDate}. */
    public UUID requestRefund(
        UUID account, Client client, String amount, LocalDate transactionDate) {
      var id = new UUID[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  Expected.none(),
                  () ->
                      id[0] =
                          transactionService
                              .recordRefund(
                                  account,
                                  new RecordRefundRequest(
                                      client.id(),
                                      client.matter(),
                                      new BigDecimal(amount),
                                      reference("REF"),
                                      "Refund",
                                      transactionDate))
                              .id()));
      assertThat(statusOf(id[0])).isEqualTo("AWAITING_APPROVAL");
      return id[0];
    }

    /**
     * A SENT fee note of R1 150,00 on the client's matter, and a requested fee transfer for it
     * (awaits approval, moves nothing).
     */
    public FeeTransfer requestFeeTransfer(UUID account, Client client) {
      return requestFeeTransfer(account, client, null);
    }

    /**
     * As {@link #requestFeeTransfer(UUID, Client)}, dated {@code transactionDate} (null = today;
     * F-646D-1).
     */
    public FeeTransfer requestFeeTransfer(UUID account, Client client, LocalDate transactionDate) {
      var invoiceId = sentFeeNote(client);

      var id = new UUID[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  Expected.none(),
                  () ->
                      id[0] =
                          transactionService
                              .recordFeeTransfer(
                                  account,
                                  new RecordFeeTransferRequest(
                                      client.id(),
                                      invoiceId,
                                      new BigDecimal("1150.00"),
                                      reference("FT"),
                                      transactionDate))
                              .id()));
      assertThat(statusOf(id[0])).isEqualTo("AWAITING_APPROVAL");
      return new FeeTransfer(id[0], invoiceId);
    }

    /**
     * A SENT fee note of R1 150,00 for the client, with one line on the client's matter, written
     * straight to the tables (FU-95-6: shared with {@link #requestDirect}). Returns its id.
     */
    public UUID sentFeeNote(Client client) {
      var invoiceId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".invoices (id, customer_id, invoice_number, status, currency,
              subtotal, tax_amount, total, due_date,
              customer_name, org_name, payment_destination, created_by, created_at, updated_at)
          VALUES (?, ?, ?, 'SENT', 'ZAR', 1000.00, 150.00, 1150.00, '2026-05-30',
              'Trust Books Client', 'Test Org', 'OPERATING', ?, now(), now())
          """
              .formatted(schema),
          invoiceId,
          client.id(),
          reference("INV"),
          memberId);
      jdbc.update(
          """
          INSERT INTO "%s".invoice_lines (id, invoice_id, project_id, line_type,
              description, quantity, unit_price, amount, sort_order, tax_exempt,
              created_at, updated_at)
          VALUES (gen_random_uuid(), ?, ?, 'TIME', 'Trust books work', 1, 1150.00, 1150.00, 0,
              false, now(), now())
          """
              .formatted(schema),
          invoiceId,
          client.matter());
      return invoiceId;
    }

    /** An inter-client transfer: cashbook-neutral, client total unchanged; returns OUT, IN. */
    public List<TrustTransactionResponse> transfer(
        UUID account, Client source, Client target, String amount) {
      @SuppressWarnings("unchecked")
      List<TrustTransactionResponse>[] legs = new List[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  Expected.none(),
                  () ->
                      legs[0] =
                          transactionService.recordTransfer(
                              account,
                              new RecordTransferRequest(
                                  source.id(),
                                  source.matter(),
                                  target.id(),
                                  target.matter(),
                                  new BigDecimal(amount),
                                  reference("TRF"),
                                  "Inter-client transfer",
                                  POSTING_DATE))));
      assertThat(legs[0])
          .extracting(TrustTransactionResponse::transactionType)
          .containsExactly("TRANSFER_OUT", "TRANSFER_IN");
      return legs[0];
    }

    /**
     * Path 17/18 (648A): the maker requests a placement of {@code principal} from {@code funding}
     * into {@code investmentAccount} — for {@code client} on its matter (section 86(4)), or for no
     * client (null — section 86(3)), dated {@link #POSTING_DATE}. The placement row awaits approval
     * and nothing moves on either account.
     */
    public TrustInvestmentResponse requestPlacement(
        UUID funding, UUID investmentAccount, Client client, String principal) {
      return requestPlacement(funding, investmentAccount, client, principal, POSTING_DATE);
    }

    /**
     * As {@link #requestPlacement(UUID, UUID, Client, String)}, with the placement's deposit date
     * {@code depositDate}.
     */
    public TrustInvestmentResponse requestPlacement(
        UUID funding,
        UUID investmentAccount,
        Client client,
        String principal,
        LocalDate depositDate) {
      var basis =
          client == null ? InvestmentBasis.FIRM_DISCRETION : InvestmentBasis.CLIENT_INSTRUCTION;
      var placed = new TrustInvestmentResponse[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  funding,
                  Expected.none(),
                  investmentAccount,
                  Expected.none(),
                  () ->
                      placed[0] =
                          investmentService.placeInvestment(
                              funding,
                              new PlaceInvestmentRequest(
                                  investmentAccount,
                                  client == null ? null : client.id(),
                                  client == null ? null : client.matter(),
                                  "Trust Books Bank",
                                  reference("INVACC"),
                                  new BigDecimal(principal),
                                  new BigDecimal("0.0500"),
                                  depositDate,
                                  null,
                                  null,
                                  basis))));
      assertThat(statusOf(placed[0].depositTransactionId())).isEqualTo("AWAITING_APPROVAL");
      return placed[0];
    }

    /**
     * {@code approver} approves a placement row; the funding and investment accounts move by
     * exactly {@code onFunding} / {@code onInvestment}.
     */
    public void approvePlacement(
        UUID funding,
        Expected onFunding,
        UUID investmentAccount,
        Expected onInvestment,
        UUID placementId,
        UUID approver) {
      as(
          approver,
          () ->
              harness.assertMoves(
                  funding,
                  onFunding,
                  investmentAccount,
                  onInvestment,
                  () -> transactionService.approveTransaction(placementId, approver)));
    }

    /**
     * Path 18/19 (648A): the maker withdraws the investment on {@code withdrawalDate}; the funding
     * and investment accounts move by exactly {@code onFunding} / {@code onInvestment}.
     */
    public TrustInvestmentResponse withdraw(
        UUID funding,
        Expected onFunding,
        UUID investmentAccount,
        Expected onInvestment,
        UUID investmentId,
        LocalDate withdrawalDate) {
      var withdrawn = new TrustInvestmentResponse[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  funding,
                  onFunding,
                  investmentAccount,
                  onInvestment,
                  () ->
                      withdrawn[0] =
                          investmentService.withdrawInvestment(
                              investmentId, new WithdrawInvestmentRequest(withdrawalDate))));
      return withdrawn[0];
    }

    /**
     * Path 20 (648B): the maker records a section 86(4) interest entry on the investment (a bank
     * advice, or from the line {@code request} names); the investment account moves by exactly
     * {@code expected}.
     */
    public InvestmentInterestResponse recordInterest(
        UUID investmentAccount,
        Expected expected,
        UUID investmentId,
        RecordInvestmentInterestRequest request) {
      var recorded = new InvestmentInterestResponse[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  investmentAccount,
                  expected,
                  () -> recorded[0] = investmentService.recordInterest(investmentId, request)));
      return recorded[0];
    }

    /**
     * Path 20 (648B): the maker reverses an interest entry recorded from a bank advice; the
     * investment account moves by exactly {@code expected}.
     */
    public InvestmentInterestResponse reverseInterest(
        UUID investmentAccount, Expected expected, UUID interestId) {
      return reverseInterest(investmentAccount, expected, interestId, INTEREST_REVERSAL_REASON);
    }

    /** As {@link #reverseInterest(UUID, Expected, UUID)}, with {@code reason} (required, D-2). */
    public InvestmentInterestResponse reverseInterest(
        UUID investmentAccount, Expected expected, UUID interestId, String reason) {
      var reversed = new InvestmentInterestResponse[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  investmentAccount,
                  expected,
                  () ->
                      reversed[0] =
                          investmentService.reverseInterest(
                              interestId, new ReverseInterestRequest(reason))));
      return reversed[0];
    }

    /** Sets a client's tax number straight in the table (648B: the entry snapshots it). */
    public void setTaxNumberDirect(Client client, String taxNumber) {
      jdbc.update(
          "UPDATE \"%s\".customers SET tax_number = ? WHERE id = ?".formatted(schema),
          taxNumber,
          client.id());
    }

    /** {@code approver} approves; the account moves by exactly {@code expected}. */
    public void approve(UUID account, UUID transactionId, UUID approver, Expected expected) {
      as(
          approver,
          () ->
              harness.assertMoves(
                  account,
                  expected,
                  () -> transactionService.approveTransaction(transactionId, approver)));
    }

    /** {@code rejecter} rejects; nothing moves and the row ends {@code REJECTED}. */
    public void reject(UUID account, UUID transactionId, UUID rejecter) {
      as(
          rejecter,
          () ->
              harness.assertMoves(
                  account,
                  Expected.none(),
                  () ->
                      transactionService.rejectTransaction(
                          transactionId, rejecter, "trust books fixture: rejected")));
      assertThat(statusOf(transactionId)).as("rejected row").isEqualTo("REJECTED");
    }

    /** The maker reverses (dated today); the account moves by exactly {@code expected}. */
    public TrustTransactionResponse reverse(UUID account, UUID transactionId, Expected expected) {
      return reverse(account, transactionId, expected, null);
    }

    /**
     * The maker reverses with {@code reversalDate} (null = today); the account moves by exactly
     * {@code expected} as at today.
     */
    public TrustTransactionResponse reverse(
        UUID account, UUID transactionId, Expected expected, LocalDate reversalDate) {
      var reversal = new TrustTransactionResponse[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  expected,
                  () ->
                      reversal[0] =
                          transactionService.reverseTransaction(
                              transactionId,
                              new ReverseRequest("trust books fixture: reversed", reversalDate))));
      assertThat(reversal[0].transactionType()).isEqualTo("REVERSAL");
      assertThat(reversal[0].reversalOf()).isEqualTo(transactionId);
      return reversal[0];
    }

    /**
     * The maker's reversal is refused with {@code InvalidStateException} (400) "Cannot reverse
     * transaction" / {@code detail}, and nothing moves.
     */
    public void assertReversalRefused(UUID account, UUID transactionId, String detail) {
      assertReversalRefused(account, transactionId, detail, null);
    }

    /** As {@link #assertReversalRefused(UUID, UUID, String)}, with {@code reversalDate}. */
    public void assertReversalRefused(
        UUID account, UUID transactionId, String detail, LocalDate reversalDate) {
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  Expected.none(),
                  () ->
                      assertThatThrownBy(
                              () ->
                                  transactionService.reverseTransaction(
                                      transactionId,
                                      new ReverseRequest(
                                          "trust books fixture: reversed", reversalDate)))
                          .isInstanceOfSatisfying(
                              InvalidStateException.class,
                              e -> {
                                assertThat(e.getBody().getStatus()).isEqualTo(400);
                                assertThat(e.getBody().getTitle())
                                    .isEqualTo("Cannot reverse transaction");
                                assertThat(e.getBody().getDetail()).isEqualTo(detail);
                              })));
    }

    /**
     * The maker unmatches a statement line ({@code reverseForUnmatch}, 649B for 647A): every posted
     * original linked to it is reversed by a contra dated the line's date; the account moves by
     * exactly {@code expected}.
     */
    public List<TrustTransaction> reverseForUnmatch(
        UUID account, UUID bankStatementLineId, Expected expected) {
      @SuppressWarnings("unchecked")
      List<TrustTransaction>[] contras = new List[1];
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  expected,
                  () -> contras[0] = transactionService.reverseForUnmatch(bankStatementLineId)));
      return contras[0];
    }

    /**
     * The maker's statement-line unmatch ({@code reverseForUnmatch}) is refused with {@code
     * InvalidStateException} (400) {@code title} / {@code detail}, and nothing moves.
     */
    public void assertUnmatchRefused(
        UUID account, UUID bankStatementLineId, String title, String detail) {
      as(
          memberId,
          () ->
              harness.assertMoves(
                  account,
                  Expected.none(),
                  () ->
                      assertThatThrownBy(
                              () -> transactionService.reverseForUnmatch(bankStatementLineId))
                          .isInstanceOfSatisfying(
                              InvalidStateException.class,
                              e -> {
                                assertThat(e.getBody().getStatus()).isEqualTo(400);
                                assertThat(e.getBody().getTitle()).isEqualTo(title);
                                assertThat(e.getBody().getDetail()).isEqualTo(detail);
                              })));
    }

    /**
     * {@code approver}'s approval is refused with {@code InvalidStateException} (400) {@code title}
     * / {@code detail}, and nothing moves.
     */
    public void assertApprovalRefused(
        UUID account, UUID transactionId, UUID approver, String title, String detail) {
      as(
          approver,
          () ->
              harness.assertMoves(
                  account,
                  Expected.none(),
                  () ->
                      assertThatThrownBy(
                              () -> transactionService.approveTransaction(transactionId, approver))
                          .isInstanceOfSatisfying(
                              InvalidStateException.class,
                              e -> {
                                assertThat(e.getBody().getStatus()).isEqualTo(400);
                                assertThat(e.getBody().getTitle()).isEqualTo(title);
                                assertThat(e.getBody().getDetail()).isEqualTo(detail);
                              })));
    }

    // --- direct writes (bypass the services; keep every such write here) -------------------

    /**
     * Hand-sets {@code APPROVED}. A deposit or {@code TRANSFER_OUT} is saved {@code RECORDED} and
     * never becomes {@code APPROVED}; before 649B this was the only route to a reversible credit
     * (evidence for H-d, founder ruling #1). Since 649B a {@code RECORDED} row is reversible, so
     * this only keeps tests that state "an APPROVED credit" (H-a, path 7) isolated from H-d.
     */
    public void handSetApproved(UUID transactionId) {
      read(
          () -> {
            var txn = transactionRepository.findById(transactionId).orElseThrow();
            txn.setStatus("APPROVED");
            return transactionRepository.save(txn);
          });
    }

    /**
     * Posts a row straight through {@link TrustPostingService}, bypassing {@link
     * TrustTransactionService}: no lock anchor, no matter-cell or sufficiency check, no audit. A
     * type posted when recorded ({@code DEPOSIT}, transfers) goes through {@code record}; a type
     * that needs approval ({@code PAYMENT}, {@code FEE_TRANSFER}, {@code REFUND}) through {@code
     * recordAwaitingApproval} then {@code postOnApproval} by the maker (so it ends {@code
     * APPROVED}). Replaces 649A's {@code saveDirect} (646A closed H-b: a posted row can no longer
     * be written without the posting service — {@code chk_trust_txn_posting}).
     */
    public UUID postDirect(UUID account, String type, String amount, Client client) {
      refuseTakeOnType(type);
      var approval = TrustTransactionType.of(type).approval();
      return read(
          () -> {
            var draft =
                new TrustTransaction(
                    account,
                    type,
                    new BigDecimal(amount),
                    client.id(),
                    client.matter(),
                    null,
                    reference(type.substring(0, 3)),
                    "posted straight through TrustPostingService",
                    POSTING_DATE,
                    approval == TrustTransactionType.Approval.NONE
                        ? "RECORDED"
                        : "AWAITING_APPROVAL",
                    memberId);
            return approval == TrustTransactionType.Approval.NONE
                ? postingService.record(draft).getId()
                : postingService
                    .postOnApproval(postingService.recordAwaitingApproval(draft), memberId)
                    .getId();
          });
    }

    /**
     * A {@code PAYMENT}, {@code REFUND} or {@code FEE_TRANSFER} request recorded straight through
     * {@link TrustPostingService#recordAwaitingApproval}, bypassing {@link TrustTransactionService}
     * and its checks: a request raised before a rule that now refuses it existed (FU-95-6: one on
     * an investment account). It awaits approval and moves nothing; a fee transfer gets its own
     * SENT fee note ({@link #sentFeeNote}). Returns its id.
     */
    public UUID requestDirect(UUID account, String type, String amount, Client client) {
      if (TrustTransactionType.of(type).approval() != TrustTransactionType.Approval.REQUIRED) {
        throw new IllegalArgumentException(type + " is not a request that awaits approval");
      }
      UUID feeNote = "FEE_TRANSFER".equals(type) ? sentFeeNote(client) : null;
      return read(
          () -> {
            var draft =
                new TrustTransaction(
                    account,
                    type,
                    new BigDecimal(amount),
                    client.id(),
                    client.matter(),
                    null,
                    reference(type.substring(0, 3)),
                    "requested straight through TrustPostingService",
                    POSTING_DATE,
                    "AWAITING_APPROVAL",
                    memberId);
            draft.setInvoiceId(feeNote);
            return postingService.recordAwaitingApproval(draft).getId();
          });
    }

    /**
     * A bank statement with one line dated {@code lineDate} for {@code transactionId}'s amount: a
     * line recorded from the statement (647A — {@code RECORDED}, so {@code reverseForUnmatch}
     * accepts it), linked to the row through {@link TrustPostingService#linkBankLine}. The {@code
     * FUND_SWEEP} classification only satisfies {@code chk_bank_line_classification}; it is not a
     * claim about the row's type. Returns the line id.
     */
    public UUID bankLineFor(UUID account, UUID transactionId, LocalDate lineDate) {
      var statementId = UUID.randomUUID();
      var lineId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".bank_statements (id, trust_account_id, period_start, period_end,
              opening_balance, closing_balance, file_key, file_name, format, line_count,
              matched_count, status, imported_by)
          VALUES (?, ?, ?, ?, 0, 0, 'trust-books/statement.csv', 'statement.csv', 'CSV', 1, 0,
              'IMPORTED', ?)
          """
              .formatted(schema),
          statementId,
          account,
          lineDate.withDayOfMonth(1),
          lineDate,
          memberId);
      var amount =
          read(() -> transactionRepository.findById(transactionId).orElseThrow().getAmount());
      jdbc.update(
          """
          INSERT INTO "%s".bank_statement_lines (id, bank_statement_id, line_number,
              transaction_date, description, amount, match_status, classification,
              trust_transaction_id)
          VALUES (?, ?, 1, ?, 'Trust books statement line', ?, 'RECORDED', 'FUND_SWEEP', ?)
          """
              .formatted(schema),
          lineId,
          statementId,
          lineDate,
          amount,
          transactionId);
      read(
          () ->
              postingService.linkBankLine(
                  transactionRepository.findById(transactionId).orElseThrow(), lineId));
      return lineId;
    }

    /**
     * As {@link #bankLineFor}, but the line is an ordinary match ({@code MANUALLY_MATCHED}, no
     * classification): the row existed before the match, so unmatching it must never book a contra
     * (649B found.md R3, 647A). Returns the line id.
     */
    public UUID matchedLineFor(UUID account, UUID transactionId, LocalDate lineDate) {
      var lineId = bankLineFor(account, transactionId, lineDate);
      jdbc.update(
          """
          UPDATE "%s".bank_statement_lines SET match_status = 'MANUALLY_MATCHED',
              classification = NULL WHERE id = ?
          """
              .formatted(schema),
          lineId);
      return lineId;
    }

    /**
     * A bank statement on {@code account} with one {@code UNMATCHED} line #1 dated {@code date} for
     * {@code signedAmount} (credit positive, debit negative) and {@code reference} (nullable),
     * written straight to the tables (647A) — the statement import targets only the account it is
     * uploaded to, and a harness test needs a line on a fresh account.
     */
    public StatementLine unmatchedLine(
        UUID account, LocalDate date, String signedAmount, String reference) {
      var statementId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".bank_statements (id, trust_account_id, period_start, period_end,
              opening_balance, closing_balance, file_key, file_name, format, line_count,
              matched_count, status, imported_by)
          VALUES (?, ?, ?, ?, 0, 0, 'trust-books/statement.csv', 'statement.csv', 'CSV', 1, 0,
              'IMPORTED', ?)
          """
              .formatted(schema),
          statementId,
          account,
          date.withDayOfMonth(1),
          date,
          memberId);
      return new StatementLine(statementId, addLine(statementId, 1, date, signedAmount, reference));
    }

    /**
     * A bank statement on {@code account} with no lines and the given balances, written straight to
     * the table (657A: EQ-1 needs a statement whose closing balance is the bank balance). Returns
     * its id.
     */
    public UUID statementDirect(
        UUID account, LocalDate periodStart, LocalDate periodEnd, String opening, String closing) {
      var statementId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".bank_statements (id, trust_account_id, period_start, period_end,
              opening_balance, closing_balance, file_key, file_name, format, line_count,
              matched_count, status, imported_by)
          VALUES (?, ?, ?, ?, ?, ?, 'trust-books/statement.csv', 'statement.csv', 'CSV', 0, 0,
              'IMPORTED', ?)
          """
              .formatted(schema),
          statementId,
          account,
          periodStart,
          periodEnd,
          new BigDecimal(opening),
          new BigDecimal(closing),
          memberId);
      return statementId;
    }

    /**
     * Adds an {@code UNMATCHED} line {@code lineNumber} to {@code statementId} (647A); the
     * statement's {@code line_count} and {@code period_end} follow. Returns the line id.
     */
    public UUID addLine(
        UUID statementId, int lineNumber, LocalDate date, String signedAmount, String reference) {
      var lineId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".bank_statement_lines (id, bank_statement_id, line_number,
              transaction_date, description, reference, amount)
          VALUES (?, ?, ?, ?, ?, ?, ?)
          """
              .formatted(schema),
          lineId,
          statementId,
          lineNumber,
          date,
          "Trust books statement line " + lineNumber,
          reference,
          new BigDecimal(signedAmount));
      // chk_bank_stmt_counts (matched_count <= line_count): the statement counts its lines.
      jdbc.update(
          """
          UPDATE "%s".bank_statements SET line_count = (SELECT count(*) FROM
              "%s".bank_statement_lines WHERE bank_statement_id = ?),
              period_end = GREATEST(period_end, ?) WHERE id = ?
          """
              .formatted(schema, schema),
          statementId,
          date,
          statementId);
      return lineId;
    }

    /**
     * The account's non-client creditor account of {@code accountType} (646B opens one {@code
     * FUND_INTEREST_AND_CHARGES} and one {@code UNIDENTIFIED_DEPOSITS} account per trust account).
     */
    public UUID creditorAccount(UUID account, String accountType) {
      return jdbc.queryForObject(
          """
          SELECT id FROM "%s".trust_creditor_accounts WHERE trust_account_id = ? AND account_type = ?
          """
              .formatted(schema),
          UUID.class,
          account,
          accountType);
    }

    /**
     * A creditor account of a type no service opens (646C: the {@code otherNonClient} term). There
     * is no CHECK on {@code account_type} (ADR-376). A row on it unbalances the harness oracle,
     * which has no such term — use it only in a tenant that never runs {@code assertFirmBalanced}.
     */
    public UUID openCreditorAccountDirect(UUID account, String accountType) {
      var id = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".trust_creditor_accounts (id, trust_account_id, account_type, name)
          VALUES (?, ?, ?, ?)
          """
              .formatted(schema),
          id,
          account,
          accountType,
          "Trust books " + accountType);
      return id;
    }

    /**
     * A {@code trust_investments} row funded from {@code fundingAccount} and held in {@code
     * investmentAccount} (646C: rows of the {@code CLIENT_INVESTMENT} and {@code INTER_ACCOUNT}
     * ledgers need an {@code investment_id}; 648A shape): for {@code client} on its matter (section
     * 86(4)), or for no client (null — section 86(3)). Its placement row is not yet named — post
     * the rows naming the investment, then {@link #linkPlacementDirect}, so EQ-5 ties them.
     */
    public UUID investmentDirect(
        UUID fundingAccount, UUID investmentAccount, Client client, String principal) {
      var id = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".trust_investments (id, trust_account_id, investment_account_id,
              customer_id, project_id, institution, account_number, principal, interest_rate,
              deposit_date, investment_basis)
          VALUES (?, ?, ?, ?, ?, 'Trust Books Bank', ?, ?, 0.0500, ?, ?)
          """
              .formatted(schema),
          id,
          fundingAccount,
          investmentAccount,
          client == null ? null : client.id(),
          client == null ? null : client.matter(),
          reference("INVACC"),
          new BigDecimal(principal),
          POSTING_DATE,
          client == null ? "FIRM_DISCRETION" : "CLIENT_INSTRUCTION");
      return id;
    }

    /**
     * Names {@code placementRowId} as the investment's placement row ({@code
     * deposit_transaction_id}): EQ-5 counts the principal from that row's posting date.
     */
    public void linkPlacementDirect(UUID investmentId, UUID placementRowId) {
      jdbc.update(
          "UPDATE \"%s\".trust_investments SET deposit_transaction_id = ? WHERE id = ?"
              .formatted(schema),
          placementRowId,
          investmentId);
    }

    /**
     * A posted {@code NON_CLIENT} row of {@code type} dated {@code date}, on the account's creditor
     * account of the type's registry creditor type (646C). Written straight to the table, so the
     * row exists without a statement line ({@code BANK_CHARGE} gets recoverable / VAT 0) — except
     * {@code UNIDENTIFIED_DEPOSIT}, which exists only as an item opened from its line (647B): see
     * {@link #unidentifiedDepositDirect}.
     */
    public UUID postNonClientDirect(UUID account, String type, String amount, LocalDate date) {
      refuseTakeOnType(type);
      if ("UNIDENTIFIED_DEPOSIT".equals(type)) {
        return unidentifiedDepositDirect(account, amount, date);
      }
      var creditorType = TrustTransactionType.of(type).creditorAccountType();
      assertThat(creditorType).as("%s has a registry creditor account type", type).isNotNull();
      return postLedgerRowDirect(
          account,
          type,
          amount,
          date,
          null,
          null,
          creditorAccount(account, creditorType.name()),
          null);
    }

    /**
     * A posted row of {@code type} dated {@code date} with its registry effects, written straight
     * to the table (646C; keep every direct write here). The caller supplies the ledger target
     * {@code chk_trust_txn_ledger_target} needs: {@code CLIENT} → client; {@code CLIENT_INVESTMENT}
     * → client + investment; {@code NON_CLIENT} → creditor account; {@code INTER_ACCOUNT} →
     * investment. Status {@code RECORDED}, {@code posted_at} set ({@code chk_trust_txn_posting}).
     */
    public UUID postLedgerRowDirect(
        UUID account,
        String type,
        String amount,
        LocalDate date,
        UUID customerId,
        UUID projectId,
        UUID creditorAccountId,
        UUID investmentId) {
      refuseTakeOnType(type);
      return insertLedgerRow(
          account,
          type,
          amount,
          date,
          customerId,
          projectId,
          creditorAccountId,
          investmentId,
          null,
          null);
    }

    /**
     * An unidentified deposit in the shape record-from-statement leaves it (647B, ADR-376), written
     * straight to the tables: its own statement with one credit line dated {@code date}, {@code
     * RECORDED} as {@code UNIDENTIFIED_DEPOSIT}; a {@code HELD} item for the line; the posted
     * {@code UNIDENTIFIED_DEPOSIT} row on the account's unidentified-deposits ledger naming the
     * item and the line ({@code chk_trust_txn_unidentified_item}); the item's opening row; {@code
     * matched_count} 1. EQ-4 holds for it. Returns the row id.
     */
    public UUID unidentifiedDepositDirect(UUID account, String amount, LocalDate date) {
      var line = unmatchedLine(account, date, amount, reference("UID"));
      var creditorAccountId = creditorAccount(account, "UNIDENTIFIED_DEPOSITS");
      var itemId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".unidentified_deposits (id, trust_account_id, creditor_account_id,
              bank_statement_line_id, received_date, bank_description, amount, status)
          VALUES (?, ?, ?, ?, ?, 'Trust books statement line 1', ?, 'HELD')
          """
              .formatted(schema),
          itemId,
          account,
          creditorAccountId,
          line.lineId(),
          date,
          new BigDecimal(amount));
      var rowId =
          insertLedgerRow(
              account,
              "UNIDENTIFIED_DEPOSIT",
              amount,
              date,
              null,
              null,
              creditorAccountId,
              null,
              itemId,
              line.lineId());
      jdbc.update(
          "UPDATE \"%s\".unidentified_deposits SET deposit_transaction_id = ? WHERE id = ?"
              .formatted(schema),
          rowId,
          itemId);
      jdbc.update(
          """
          UPDATE "%s".bank_statement_lines SET match_status = 'RECORDED',
              classification = 'UNIDENTIFIED_DEPOSIT', trust_transaction_id = ? WHERE id = ?
          """
              .formatted(schema),
          rowId,
          line.lineId());
      jdbc.update(
          "UPDATE \"%s\".bank_statements SET matched_count = 1 WHERE id = ?".formatted(schema),
          line.statementId());
      return rowId;
    }

    /**
     * Sets an unidentified deposit's {@code status} (and {@code resolved_date}, as {@code
     * chk_unidentified_deposit_resolved} needs) straight in the table (649C), leaving its rows
     * alone — breaks EQ-4 (d) when the status no longer agrees with its balance. Not {@code
     * ALLOCATED} (its CHECK needs the allocation's columns). Use only in a tenant that never runs
     * {@code assertFirmBalanced}.
     */
    public void setItemStatusDirect(UUID unidentifiedDepositId, String status) {
      jdbc.update(
          """
          UPDATE "%s".unidentified_deposits SET status = ?,
              resolved_date = CASE WHEN ? = 'HELD' THEN NULL ELSE received_date END
          WHERE id = ?
          """
              .formatted(schema),
          status,
          status,
          unidentifiedDepositId);
    }

    /**
     * Sets an investment's {@code principal} straight in the table (649C), leaving its rows alone —
     * breaks EQ-5. Use only in a tenant that never runs {@code assertFirmBalanced}.
     */
    public void setInvestmentPrincipalDirect(UUID investmentId, String principal) {
      jdbc.update(
          "UPDATE \"%s\".trust_investments SET principal = ? WHERE id = ?".formatted(schema),
          new BigDecimal(principal),
          investmentId);
    }

    /** {@link TrustBooksFixture#draftOn(String, UUID)} in this tenant (FU-95-2b). */
    public UUID draftOn(UUID statementId) {
      return TrustBooksFixture.this.draftOn(schema, statementId);
    }

    /** {@link TrustBooksFixture#draftAsAt(String, UUID, LocalDate)} in this tenant (FU-95-2b). */
    public void draftAsAt(UUID statementId, LocalDate periodEnd) {
      TrustBooksFixture.this.draftAsAt(schema, statementId, periodEnd);
    }

    /** {@link TrustBooksFixture#draftLeaves(String, UUID)} in this tenant (FU-95-2b). */
    public void draftLeaves(UUID statementId) {
      TrustBooksFixture.this.draftLeaves(schema, statementId);
    }

    /** {@link TrustBooksFixture#draftOnLine(String, UUID)} in this tenant (FU-95-2b). */
    public UUID draftOnLine(UUID lineId) {
      return TrustBooksFixture.this.draftOnLine(schema, lineId);
    }

    /**
     * Marks a statement {@code RECONCILED} straight in the table (649C): the dashboard's
     * unresolved-lines warning reads only statements not yet reconciled.
     */
    public void markStatementReconciledDirect(UUID statementId) {
      jdbc.update(
          "UPDATE \"%s\".bank_statements SET status = 'RECONCILED' WHERE id = ?".formatted(schema),
          statementId);
    }

    private UUID insertLedgerRow(
        UUID account,
        String type,
        String amount,
        LocalDate date,
        UUID customerId,
        UUID projectId,
        UUID creditorAccountId,
        UUID investmentId,
        UUID unidentifiedDepositId,
        UUID bankStatementLineId) {
      var value = new BigDecimal(amount);
      var effect = TrustTransactionType.of(type).effectFor(value);
      var isCharge = "BANK_CHARGE".equals(type);
      var id = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO "%s".trust_transactions (id, trust_account_id, transaction_type, amount,
              customer_id, project_id, creditor_account_id, investment_id, reference, description,
              transaction_date, status, recorded_by, ledger, cashbook_effect, ledger_effect,
              posted_at, charge_recoverable, charge_vat_amount, unidentified_deposit_id,
              bank_statement_line_id)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'trust books direct ledger row', ?, 'RECORDED', ?,
              ?, ?, ?, now(), ?, ?, ?, ?)
          """
              .formatted(schema),
          id,
          account,
          type,
          value,
          customerId,
          projectId,
          creditorAccountId,
          investmentId,
          reference(type.substring(0, 3)),
          date,
          memberId,
          effect.ledger().name(),
          effect.cashbookEffect(),
          effect.ledgerEffect(),
          // chk_trust_txn_charge (647A): charge detail exactly on BANK_CHARGE rows
          isCharge ? Boolean.TRUE : null,
          isCharge ? BigDecimal.ZERO : null,
          unidentifiedDepositId,
          bankStatementLineId);
      return id;
    }

    /**
     * The 657A "take-on" path ({@link TakeOn}): fresh accounts G (banking), I3 (section 86(3)) and
     * I4 (section 86(4)), three clients, every creditor group of the §17.3.13 figures posted at
     * {@code cutover} through a test-only planner under one authority, then the three accounts
     * marked taken on. Items and investments are saved first, then their rows, then the rows are
     * attached (as 647B / 648A do). Expected at C: G cashbook 403 500.00 (clients 499 500.00, Fund
     * 1 250.00, unidentified 2 750.00, inter-account −100 000.00); outstanding deposits 5 000.00
     * and payments 20 000.00; I3 100 000.00; I4 200 000.00.
     */
    public TakeOn takeOnSection17313(LocalDate cutover) {
      var g = freshAccount(false);
      var i3 = freshInvestmentAccount(InvestmentBasis.FIRM_DISCRETION);
      var i4 = freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
      var a = newClient("TOA");
      var b = newClient("TOB");
      var c = newClient("TOC");
      var batch = takeOnBatch(g, cutover);
      positionSection17313(batch);
      var authority = authority(batch, cutover);
      return read(
          () -> {
            var clientRowA =
                postOpening(authority, OpeningRow.client(g, "TAKEON_CLIENT", "300000.00", a, null));
            postOpening(authority, OpeningRow.client(g, "TAKEON_CLIENT", "150000.00", b, null));
            postOpening(authority, OpeningRow.client(g, "TAKEON_CLIENT", "49500.00", c, null));
            postOpening(
                authority,
                new OpeningRow(
                    g,
                    "TAKEON_FUND",
                    "1250.00",
                    null,
                    null,
                    creditorAccount(g, "FUND_INTEREST_AND_CHARGES"),
                    null,
                    null,
                    null));
            var unidentifiedOld =
                takenOnUnidentified(authority, g, "2000.00", cutover.minusDays(500), "UNK-1");
            var unidentifiedRecent =
                takenOnUnidentified(authority, g, "750.00", cutover.minusDays(58), "UNK-2");
            var s863 =
                takenOnInvestment(authority, g, i3, null, "100000.00", cutover.minusMonths(6));
            var s864 = takenOnInvestment(authority, g, i4, a, "200000.00", cutover.minusMonths(3));
            var depTransit =
                postOpening(
                    authority,
                    OpeningRow.client(g, "TAKEON_DEP_TRANSIT", "5000.00", b, "EFT B-0001"));
            var depOffset =
                postOpening(
                    authority, OpeningRow.client(g, "TAKEON_DEP_OFFSET", "5000.00", b, null));
            var payUnpres =
                postOpening(
                    authority, OpeningRow.client(g, "TAKEON_PAY_UNPRES", "20000.00", a, "PAY-778"));
            var payOffset =
                postOpening(
                    authority, OpeningRow.client(g, "TAKEON_PAY_OFFSET", "20000.00", a, null));
            markTakenOn(g, cutover, batch);
            markTakenOn(i3, cutover, batch);
            markTakenOn(i4, cutover, batch);
            return new TakeOn(
                g,
                i3,
                i4,
                batch,
                cutover,
                authority,
                a,
                b,
                c,
                clientRowA,
                payUnpres,
                payOffset,
                depTransit,
                depOffset,
                unidentifiedOld,
                unidentifiedRecent,
                s863,
                s864);
          });
    }

    /**
     * 657D (A-8): the §17.3.13 reconciled position on the harness batch, through the entity (B R418
     * 500,00, OD R5 000,00, OP R20 000,00, CB R403 500,00, F R1 250,00, invested R300 000,00) — the
     * bank balance {@code OPENING_DIFFERS_FROM_TAKE_ON} compares the first statement with.
     */
    private void positionSection17313(UUID batch) {
      read(
          () -> {
            var takeOn = takeOnBatchRepository.findById(batch).orElseThrow();
            takeOn.updatePosition(
                new BigDecimal("418500.00"),
                new BigDecimal("5000.00"),
                new BigDecimal("20000.00"),
                new BigDecimal("403500.00"),
                new BigDecimal("1250.00"),
                new BigDecimal("300000.00"),
                false);
            return takeOnBatchRepository.save(takeOn);
          });
    }

    /** 657A: a take-on row is posted only through {@link #postOpening} (recordOpening). */
    private void refuseTakeOnType(String type) {
      if (TrustTransactionType.of(type).recordedOnlyAtTakeOn()) {
        throw new IllegalArgumentException(type + " is a take-on type: use postOpening");
      }
    }

    // --- take-on (657A): opening entries through TrustPostingService.recordOpening ----------

    /**
     * A TRUST_POSITION take-on batch for {@code account} at {@code cutover} (UPLOADED) — the FK
     * target of every opening row; saved through JPA.
     */
    public UUID takeOnBatch(UUID account, LocalDate cutover) {
      return read(
          () -> {
            var batch =
                new TakeOnBatch(
                    TakeOnDataset.TRUST_POSITION, account, "Trust books take-on", memberId);
            batch.setCutoverDate(cutover);
            return takeOnBatchRepository.save(batch).getId();
          });
    }

    /**
     * The authority every harness opening row posts under — the maker as signer, signed now
     * (truncated to microseconds, the precision {@code approved_at} round-trips at).
     */
    public OpeningAuthority authority(UUID batch, LocalDate cutover) {
      return OpeningAuthorities.of(
          batch, cutover, memberId, clock.instant().truncatedTo(ChronoUnit.MICROS));
    }

    /**
     * One opening row straight through {@link TrustPostingService#recordOpening} (no lock anchor,
     * no audit — the commit's planner does those in 657C), in its own transaction (or the caller's,
     * when nested in {@link #read}). Returns its id.
     */
    public UUID postOpening(OpeningAuthority authority, OpeningRow row) {
      return read(
          () -> {
            var draft =
                new TrustTransaction(
                    row.account(),
                    row.type(),
                    new BigDecimal(row.amount()),
                    row.customerId(),
                    row.projectId(),
                    null,
                    row.reference() != null ? row.reference() : reference("TO"),
                    "trust books take-on",
                    authority.cutoverDate(),
                    null,
                    memberId);
            draft.setTakeOnBatchId(authority.batchId());
            draft.setCreditorAccountId(row.creditorAccountId());
            draft.setInvestmentId(row.investmentId());
            draft.setUnidentifiedDepositId(row.unidentifiedDepositId());
            return postingService.recordOpening(draft, authority).getId();
          });
    }

    /** Marks {@code account} taken on (TrustAccount.markTakenOn) — what the commit does last. */
    public void markTakenOn(UUID account, LocalDate cutover, UUID batch) {
      read(
          () -> {
            var trustAccount = trustAccountRepository.findById(account).orElseThrow();
            trustAccount.markTakenOn(cutover, batch);
            return trustAccountRepository.save(trustAccount);
          });
    }

    /**
     * 657B: drives the harness take-on batch to {@code COMPLETED} through its own entity
     * transitions (mapped → validated → committing → completed, in one transaction — no SQL), as
     * the 657C commit will leave it; what a shared investment account taken on by another banking
     * account's batch at the same cutover date looks like.
     */
    public void completeTakeOnBatch(UUID batch) {
      read(
          () -> {
            var takeOn = takeOnBatchRepository.findById(batch).orElseThrow();
            String hash = "0".repeat(64);
            takeOn.markMapped();
            takeOn.markValidated(hash, new TakeOnBatch.Counts(0, 0, 0, 0, 0), Map.of());
            takeOn.claimCommit(hash, TakeOnSignOff.notRequired(hash), memberId);
            takeOn.complete(0, 0, 0);
            return takeOnBatchRepository.save(takeOn);
          });
    }

    /**
     * A held unidentified deposit brought forward ({@link UnidentifiedDeposit#takenOn}, no line,
     * its original received date) and its {@code TAKEON_UNIDENTIFIED} row, attached as its opening
     * row.
     */
    public TakenOnItem takenOnUnidentified(
        OpeningAuthority authority,
        UUID account,
        String amount,
        LocalDate receivedDate,
        String bankReference) {
      return read(
          () -> {
            var creditorAccountId = creditorAccount(account, "UNIDENTIFIED_DEPOSITS");
            var item =
                unidentifiedDepositRepository.saveAndFlush(
                    UnidentifiedDeposit.takenOn(
                        account,
                        creditorAccountId,
                        authority.batchId(),
                        receivedDate,
                        null,
                        bankReference,
                        new BigDecimal(amount),
                        null));
            var rowId =
                postOpening(
                    authority,
                    new OpeningRow(
                        account,
                        "TAKEON_UNIDENTIFIED",
                        amount,
                        null,
                        null,
                        creditorAccountId,
                        null,
                        item.getId(),
                        null));
            item.attachDepositTransaction(rowId);
            unidentifiedDepositRepository.save(item);
            return new TakenOnItem(item.getId(), rowId);
          });
    }

    /**
     * An investment brought forward ({@link TrustInvestment#takenOn}) funded from {@code
     * bankingAccount} and held in {@code investmentAccount}: for {@code client} (section 86(4) — a
     * {@code TAKEON_INVESTMENT} on the investment account, with an instruction and a confirmed
     * endorsement, accrued interest R1 234,56 as a memo), or for no client (null — section 86(3):
     * {@code TAKEON_FIRM_INV_OUT} on the banking account and {@code TAKEON_FIRM_INV_IN} on the
     * investment account). The investment-account row is its placement row.
     */
    public TakenOnInvestment takenOnInvestment(
        OpeningAuthority authority,
        UUID bankingAccount,
        UUID investmentAccount,
        Client client,
        String principal,
        LocalDate depositDate) {
      return read(
          () -> {
            var basis =
                client == null
                    ? InvestmentBasis.FIRM_DISCRETION
                    : InvestmentBasis.CLIENT_INSTRUCTION;
            var terms =
                client == null
                    ? new TrustInvestment.TakeOnTerms(
                        authority.batchId(), null, null, false, null, null)
                    : new TrustInvestment.TakeOnTerms(
                        authority.batchId(),
                        reference("INSTR"),
                        depositDate,
                        true,
                        new BigDecimal("1234.56"),
                        null);
            var investment =
                trustInvestmentRepository.saveAndFlush(
                    TrustInvestment.takenOn(
                        bankingAccount,
                        investmentAccount,
                        client == null ? null : client.id(),
                        client == null ? null : client.matter(),
                        "Trust Books Bank",
                        reference("INVACC"),
                        new BigDecimal(principal),
                        new BigDecimal("0.0500"),
                        depositDate,
                        null,
                        basis,
                        terms));
            UUID fundingRow = null;
            UUID placementRow;
            if (client == null) {
              fundingRow =
                  postOpening(
                      authority,
                      new OpeningRow(
                          bankingAccount,
                          "TAKEON_FIRM_INV_OUT",
                          principal,
                          null,
                          null,
                          null,
                          investment.getId(),
                          null,
                          null));
              placementRow =
                  postOpening(
                      authority,
                      new OpeningRow(
                          investmentAccount,
                          "TAKEON_FIRM_INV_IN",
                          principal,
                          null,
                          null,
                          null,
                          investment.getId(),
                          null,
                          null));
            } else {
              placementRow =
                  postOpening(
                      authority,
                      new OpeningRow(
                          investmentAccount,
                          "TAKEON_INVESTMENT",
                          principal,
                          client.id(),
                          client.matter(),
                          null,
                          investment.getId(),
                          null,
                          null));
            }
            investment.setDepositTransactionId(placementRow);
            trustInvestmentRepository.save(investment);
            return new TakenOnInvestment(investment.getId(), placementRow, fundingRow);
          });
    }

    public String statusOf(UUID transactionId) {
      return read(() -> transactionRepository.findById(transactionId).orElseThrow().getStatus());
    }

    public LocalDate transactionDateOf(UUID transactionId) {
      return read(
          () -> transactionRepository.findById(transactionId).orElseThrow().getTransactionDate());
    }

    public UUID reversedByOf(UUID transactionId) {
      return read(
          () -> transactionRepository.findById(transactionId).orElseThrow().getReversedById());
    }

    /** {@link TrustBooksHarness#clientLedger}, as the maker. */
    public BigDecimal clientLedger(UUID account, Client client) {
      var balance = new BigDecimal[1];
      as(memberId, () -> balance[0] = harness.clientLedger(account, client.id()));
      return balance[0];
    }

    /** {@link TrustBooksHarness#clientInvestmentLedger}, as the maker (648A). */
    public BigDecimal clientInvestmentLedger(UUID investmentAccount, Client client) {
      var balance = new BigDecimal[1];
      as(
          memberId,
          () -> balance[0] = harness.clientInvestmentLedger(investmentAccount, client.id()));
      return balance[0];
    }

    /** {@link TrustBooksHarness#snapshotAsAt}, as the maker. */
    public BooksSnapshot snapshotAsAt(UUID account, LocalDate asAt) {
      var snapshot = new BooksSnapshot[1];
      as(memberId, () -> snapshot[0] = harness.snapshotAsAt(account, asAt));
      return snapshot[0];
    }

    /** {@link TrustBooksHarness#assertBalancedAsAt} (EQ-2 and EQ-6), as the maker. */
    public void assertBalancedAsAt(UUID account, LocalDate asAt) {
      as(memberId, () -> harness.assertBalancedAsAt(account, asAt));
    }

    /** {@link TrustBooksHarness#clientLedgerAsAt}, as the maker. */
    public BigDecimal clientLedgerAsAt(UUID account, Client client, LocalDate asAt) {
      var balance = new BigDecimal[1];
      as(memberId, () -> balance[0] = harness.clientLedgerAsAt(account, client.id(), asAt));
      return balance[0];
    }

    /** {@link TrustBooksHarness#assertServicesAgree} as at today, as the maker. */
    public void assertServicesAgree(UUID account) {
      as(memberId, () -> harness.assertServicesAgree(account, today()));
    }

    /** {@link TrustBooksHarness#assertServicesAgree} as at {@code asAt}, as the maker (646C). */
    public void assertServicesAgree(UUID account, LocalDate asAt) {
      as(memberId, () -> harness.assertServicesAgree(account, asAt));
    }

    /** {@link TrustBooksHarness#assertFirmBalanced} as at today, as the maker. */
    public void assertFirmBalanced() {
      as(memberId, () -> harness.assertFirmBalanced(today()));
    }

    private String reference(String prefix) {
      return prefix + "-TB-" + sequence.incrementAndGet();
    }
  }
}
