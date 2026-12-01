package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Every derived trust balance (Phase 92, ADR-378, architecture §16.3.2): sums over the
 * posting-effect columns of posted rows ({@code posted_at IS NOT NULL}). No type name appears in
 * this SQL — a row's sign and ledger were fixed by {@link TrustPostingService} from {@link
 * TrustTransactionType} when it was posted.
 *
 * <p>{@code asAt} is nullable: null = every posted row regardless of date (the "current" figure the
 * stored card and the undated queries gave on HEAD, future-dated rows included — T2), a date = as
 * at that SA business date. The bind is cast on both occurrences so Postgres can type a null.
 * Callers pass {@code LocalDate.now(clock)} when they mean today, never {@code CURRENT_DATE}.
 * Index: {@code idx_trust_txn_ledger_sum} (V16).
 */
public interface TrustLedgerQueryRepository extends Repository<TrustTransaction, UUID> {

  /** The optional as-at bound, appended to a WHERE clause. */
  String AS_AT = " AND (CAST(:asAt AS date) IS NULL OR t.transaction_date <= CAST(:asAt AS date))";

  /** The optional as-at bound as a bare predicate (inside a FILTER clause). */
  String IN_RANGE = "(CAST(:asAt AS date) IS NULL OR t.transaction_date <= CAST(:asAt AS date))";

  /** The client-ledgers list's optional name search (F-667A-10): a LIKE-escaped contains. */
  String CLIENT_NAME_SEARCH =
      "\n   AND (CAST(:search AS text) IS NULL"
          + " OR c.name ILIKE '%' || CAST(:search AS text) || '%' ESCAPE '\\')";

  /**
   * The client-ledgers list's rows before its filters (D-126): per client, the general ({@code
   * CLIENT}) balance and last date on the account, and what is held for them in section 86(4)
   * investments placed from it — {@link #investedBalancesByClient}'s funding-account rule. A client
   * is a row when it has a posted {@code CLIENT} row on the account, or money still invested from
   * it (657A: one taken on with only an s86(4) investment has no {@code CLIENT} row), as its card
   * is not the zero card ({@code ClientLedgerService.getClientLedger}). On an investment account
   * nothing is placed from it, so {@code invested} is empty there.
   */
  String CLIENT_LEDGER_ROWS =
      """
      WITH general AS (
        SELECT t.customer_id, COALESCE(SUM(t.ledger_effect), 0) AS balance,
               MAX(t.transaction_date) AS last_date
          FROM trust_transactions t
         WHERE t.trust_account_id = :trustAccountId AND t.ledger = 'CLIENT'
           AND t.customer_id IS NOT NULL AND t.posted_at IS NOT NULL
         GROUP BY t.customer_id),
      invested AS (
        SELECT t.customer_id, SUM(t.ledger_effect) AS balance
          FROM trust_transactions t
          JOIN trust_investments i ON i.id = t.investment_id
         WHERE i.trust_account_id = :trustAccountId
           AND t.trust_account_id = i.investment_account_id
           AND t.customer_id IS NOT NULL
           AND t.ledger = 'CLIENT_INVESTMENT' AND t.posted_at IS NOT NULL
         GROUP BY t.customer_id
        HAVING SUM(t.ledger_effect) <> 0),
      ledgers AS (
        SELECT COALESCE(g.customer_id, v.customer_id) AS customer_id,
               COALESCE(g.balance, 0) AS balance, g.last_date,
               COALESCE(v.balance, 0) AS invested
          FROM general g FULL JOIN invested v ON v.customer_id = g.customer_id)
      """;

  /**
   * The client-ledgers list's non-zero toggle (F-667A-10; D-126): keeps a client who holds money in
   * trust on the account — a general balance, or money invested in s86(4) from it.
   */
  String NON_ZERO_ONLY =
      "\n   WHERE (NOT CAST(:nonZeroOnly AS boolean) OR l.balance <> 0 OR l.invested <> 0)";

  /** The account's cashbook: what the bank should hold for it. */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.cashbook_effect), 0) FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.posted_at IS NOT NULL"""
              + AS_AT)
  BigDecimal cashbook(@Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * The lowest the account's cashbook stands as at {@code from} or as at any later date a posted
   * row is dated (FU-9 R-2): {@code min(cashbook(from), cashbook(d) for every posted d > from)}. An
   * outflow dated on or before {@code from} lowers every one of those figures, so it is covered
   * only if this is at least its amount — a later-dated row already posted (a payment approved
   * ahead of its date) is counted. {@code from} is required (a date, never null).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          WITH daily AS (
            SELECT t.transaction_date AS d, SUM(t.cashbook_effect) AS net
              FROM trust_transactions t
             WHERE t.trust_account_id = :trustAccountId AND t.posted_at IS NOT NULL
             GROUP BY t.transaction_date),
          running AS (
            SELECT d, SUM(net) OVER (ORDER BY d) AS balance FROM daily)
          SELECT LEAST(
            COALESCE((SELECT SUM(net) FROM daily WHERE d <= CAST(:from AS date)), 0),
            (SELECT MIN(balance) FROM running WHERE d > CAST(:from AS date)))""")
  BigDecimal lowestCashbookFrom(
      @Param("trustAccountId") UUID trustAccountId, @Param("from") LocalDate from);

  /** The total of the client ledgers on the account ({@code CLIENT} ledger). */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.ledger_effect), 0) FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.ledger = 'CLIENT'
             AND t.posted_at IS NOT NULL"""
              + AS_AT)
  BigDecimal clientLedgerTotal(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /** One client's balance on one account. */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.ledger_effect), 0) FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.customer_id = :customerId
             AND t.ledger = 'CLIENT' AND t.posted_at IS NOT NULL"""
              + AS_AT)
  BigDecimal clientBalance(
      @Param("trustAccountId") UUID trustAccountId,
      @Param("customerId") UUID customerId,
      @Param("asAt") LocalDate asAt);

  /**
   * One non-client creditor account's balance (ADR-376): SUM(ledger_effect) over its posted {@code
   * NON_CLIENT} rows. A Fund ledger may be in debit (founder decision 9, ADR-381). Index: {@code
   * idx_trust_txn_creditor_account} (V18).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.ledger_effect), 0) FROM trust_transactions t
           WHERE t.creditor_account_id = :creditorAccountId AND t.ledger = 'NON_CLIENT'
             AND t.posted_at IS NOT NULL"""
              + AS_AT)
  BigDecimal creditorAccountBalance(
      @Param("creditorAccountId") UUID creditorAccountId, @Param("asAt") LocalDate asAt);

  /**
   * One non-client creditor account's rows, newest first ({@code transaction_date DESC, created_at
   * DESC, id DESC}), each carrying its running balance (Phase 92 / 647C, §16.4.2; ADR-361 window,
   * ADR-378 effects): SUM(ledger_effect) over the account's POSTED {@code NON_CLIENT} rows ({@code
   * posted_at IS NOT NULL} — the same row set as {@link #creditorAccountBalance}, so a REVERSED
   * original and its REVERSAL contra each count on their own date and the newest row's balance is
   * the ledger balance) in posting order {@code (transaction_date, created_at, id)}, computed in a
   * MATERIALIZED CTE before the page is cut (see {@code
   * TrustTransactionRepository#findClientHistoryWithRunningBalance} for why it is materialised);
   * unposted rows (awaiting approval, rejected) carry null. Callers pass a sort-free {@link
   * Pageable} — the ORDER BY lives here. Index: {@code idx_trust_txn_creditor_account} (V18).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          WITH posted AS MATERIALIZED (
            SELECT t.id,
                   SUM(t.ledger_effect)
                     OVER (ORDER BY t.transaction_date, t.created_at, t.id
                           ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) AS running_balance
              FROM trust_transactions t
             WHERE t.creditor_account_id = :creditorAccountId AND t.ledger = 'NON_CLIENT'
               AND t.posted_at IS NOT NULL
          )
          SELECT t.id AS id, t.trust_account_id AS trustAccountId,
                 t.transaction_type AS transactionType, t.amount AS amount,
                 t.customer_id AS customerId, t.project_id AS projectId,
                 t.counterparty_customer_id AS counterpartyCustomerId, t.invoice_id AS invoiceId,
                 t.reference AS reference, t.description AS description,
                 t.transaction_date AS transactionDate, t.status AS status,
                 t.approved_by AS approvedBy, t.approved_at AS approvedAt,
                 t.second_approved_by AS secondApprovedBy, t.second_approved_at AS secondApprovedAt,
                 t.rejected_by AS rejectedBy, t.rejected_at AS rejectedAt,
                 t.rejection_reason AS rejectionReason, t.reversal_of AS reversalOf,
                 t.reversed_by_id AS reversedById, t.bank_statement_line_id AS bankStatementLineId,
                 t.recorded_by AS recordedBy, t.created_at AS createdAt,
                 p.running_balance AS runningBalance,
                 t.ledger AS ledger, t.creditor_account_id AS creditorAccountId,
                 t.investment_id AS investmentId, t.posted_at AS postedAt,
                 o.transaction_type AS reversedType,
                 (t.id IN (SELECT r.reversal_of FROM trust_transactions r
                            WHERE r.status = 'AWAITING_APPROVAL'
                              AND r.reversal_of IS NOT NULL)) AS reversalPending,
                 t.charge_recoverable AS chargeRecoverable, t.charge_vat_amount AS chargeVatAmount
            FROM trust_transactions t
            LEFT JOIN posted p ON p.id = t.id
            LEFT JOIN trust_transactions o ON o.id = t.reversal_of
           WHERE t.creditor_account_id = :creditorAccountId AND t.ledger = 'NON_CLIENT'
           ORDER BY t.transaction_date DESC, t.created_at DESC, t.id DESC""",
      countQuery =
          """
          SELECT count(*) FROM trust_transactions t
           WHERE t.creditor_account_id = :creditorAccountId AND t.ledger = 'NON_CLIENT'""")
  Page<CreditorLedgerRow> creditorLedgerRows(
      @Param("creditorAccountId") UUID creditorAccountId, Pageable pageable);

  /**
   * The matter sub-ledger cell (G89-F12): one client's money on one matter in one account. The
   * caller holds the client's lock anchor, which serialises every posting for the client.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.ledger_effect), 0) FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.customer_id = :customerId
             AND t.project_id = :projectId AND t.ledger = 'CLIENT'
             AND t.posted_at IS NOT NULL"""
              + AS_AT)
  BigDecimal matterCellBalance(
      @Param("trustAccountId") UUID trustAccountId,
      @Param("customerId") UUID customerId,
      @Param("projectId") UUID projectId,
      @Param("asAt") LocalDate asAt);

  /**
   * The tail of the "lowest from" queries (FU-5): over a {@code daily} CTE of per-date nets, the
   * balance as at {@code :from} and the running balance as at every later date a posted row is
   * dated, lowest first, earliest date first on a tie. Always one row (a history with no rows gives
   * {@code (from, 0)}).
   */
  String LOWEST_FROM =
      """
      running AS (
        SELECT d, SUM(net) OVER (ORDER BY d) AS balance FROM daily),
      points AS (
        SELECT CAST(:from AS date) AS d,
               COALESCE((SELECT SUM(net) FROM daily WHERE d <= CAST(:from AS date)), 0) AS balance
        UNION ALL
        SELECT d, balance FROM running WHERE d > CAST(:from AS date))
      SELECT p.d AS asAt, p.balance AS balance FROM points p ORDER BY p.balance, p.d LIMIT 1""";

  /**
   * The lowest one client's balance on one account stands as at {@code from} or as at any later
   * date a posted row is dated (FU-5, the client-ledger form of {@link #lowestCashbookFrom}), with
   * the earliest date it stands there. A debit dated {@code from} lowers every one of those
   * figures, so it is covered only if this balance is at least its amount; the last point is the
   * {@link #clientBalance} of every posted row, so this is never above the current balance. {@code
   * from} is required.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          WITH daily AS (
            SELECT t.transaction_date AS d, SUM(t.ledger_effect) AS net
              FROM trust_transactions t
             WHERE t.trust_account_id = :trustAccountId AND t.customer_id = :customerId
               AND t.ledger = 'CLIENT' AND t.posted_at IS NOT NULL
             GROUP BY t.transaction_date),
          """
              + LOWEST_FROM)
  LowestBalanceRow lowestClientBalanceFrom(
      @Param("trustAccountId") UUID trustAccountId,
      @Param("customerId") UUID customerId,
      @Param("from") LocalDate from);

  /**
   * As {@link #lowestClientBalanceFrom}, for the matter sub-ledger cell ({@link
   * #matterCellBalance}): one client's money on one matter in one account (FU-5).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          WITH daily AS (
            SELECT t.transaction_date AS d, SUM(t.ledger_effect) AS net
              FROM trust_transactions t
             WHERE t.trust_account_id = :trustAccountId AND t.customer_id = :customerId
               AND t.project_id = :projectId AND t.ledger = 'CLIENT'
               AND t.posted_at IS NOT NULL
             GROUP BY t.transaction_date),
          """
              + LOWEST_FROM)
  LowestBalanceRow lowestMatterCellBalanceFrom(
      @Param("trustAccountId") UUID trustAccountId,
      @Param("customerId") UUID customerId,
      @Param("projectId") UUID projectId,
      @Param("from") LocalDate from);

  /**
   * One client's balance per matter (a null {@code projectId} = the unmattered rows); the rows sum
   * exactly to {@link #clientBalance}. The opening balances of the per-matter interest buckets
   * (ADR-366).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.project_id AS projectId, COALESCE(SUM(t.ledger_effect), 0) AS balance
            FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.customer_id = :customerId
             AND t.ledger = 'CLIENT' AND t.posted_at IS NOT NULL"""
              + AS_AT
              + """

           GROUP BY t.project_id""")
  List<MatterBalanceRow> clientMatterBalances(
      @Param("trustAccountId") UUID trustAccountId,
      @Param("customerId") UUID customerId,
      @Param("asAt") LocalDate asAt);

  /**
   * Every client with a posted {@code CLIENT} row on the account — membership is date-free, so a
   * client is listed exactly when it would have had a card (T7) — with its balance and last posted
   * date as at {@code asAt}. The client-trust-balances report.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.customer_id AS customerId,
                 COALESCE(SUM(t.ledger_effect) FILTER (WHERE """
              + IN_RANGE
              + """
                 ), 0) AS balance,
                 MAX(t.transaction_date) FILTER (WHERE """
              + IN_RANGE
              + """
                 ) AS lastTransactionDate
            FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.ledger = 'CLIENT'
             AND t.customer_id IS NOT NULL AND t.posted_at IS NOT NULL
           GROUP BY t.customer_id
           ORDER BY MIN(t.created_at), t.customer_id""")
  List<ClientBalanceRow> clientBalances(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * 650A (§16.3.10, the Rule 54.15 list): every client's general ({@code CLIENT}) balance per
   * matter on the account as at {@code asAt} (required; a null {@code projectId} = the unmattered
   * rows). Per client the rows sum exactly to its {@link #clientBalances} balance.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.customer_id AS customerId, t.project_id AS projectId,
                 COALESCE(SUM(t.ledger_effect), 0) AS balance
            FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.ledger = 'CLIENT'
             AND t.customer_id IS NOT NULL AND t.posted_at IS NOT NULL
             AND t.transaction_date <= CAST(:asAt AS date)
           GROUP BY t.customer_id, t.project_id""")
  List<ClientMatterBalanceRow> clientMatterBalancesOnAccount(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * 650A (§16.3.10, the Rule 54.15 list): per client, the posted {@code CLIENT_INVESTMENT} effect
   * on this account — the section 86(4) money it holds as an investment account — as at {@code
   * asAt} (required). The rows sum to the account's {@code investmentCreditors} term.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.customer_id AS customerId, COALESCE(SUM(t.ledger_effect), 0) AS balance,
                 MAX(t.transaction_date) AS lastTransactionDate
            FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.ledger = 'CLIENT_INVESTMENT'
             AND t.customer_id IS NOT NULL AND t.posted_at IS NOT NULL
             AND t.transaction_date <= CAST(:asAt AS date)
           GROUP BY t.customer_id""")
  List<ClientBalanceRow> investmentCreditorBalances(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * The client-ledgers list page: balance descending (the UI's {@code sort=balance,desc} — T4),
   * client id as the tiebreak so pages never drop or repeat a row, paged in SQL. Callers pass a
   * sort-free {@code PageRequest.of(page, size)}: the ORDER BY lives here.
   *
   * <p>F-667A-10: the list's two filters narrow every ledger of the account, not one page, and the
   * count query applies the same predicates so the page metadata describes the filtered set. {@code
   * nonZeroOnly} keeps clients who hold money in trust on the account: a general balance that is
   * not zero, or money invested in s86(4) from it (D-126 — {@link #CLIENT_LEDGER_ROWS}); {@code
   * search} (nullable) is a case-insensitive contains on the client name, passed LIKE-escaped with
   * a backslash as the escape character. Neither filter changes a balance: a row's {@code balance}
   * is the general balance (R0 for a client with no {@code CLIENT} row), its last date that of its
   * {@code CLIENT} rows (null without one).
   */
  @Query(
      nativeQuery = true,
      value =
          CLIENT_LEDGER_ROWS
              + """
          SELECT l.customer_id AS customerId, l.balance AS balance,
                 l.last_date AS lastTransactionDate
            FROM ledgers l
            JOIN customers c ON c.id = l.customer_id"""
              + NON_ZERO_ONLY
              + CLIENT_NAME_SEARCH
              + """

           ORDER BY l.balance DESC, l.customer_id""",
      countQuery =
          CLIENT_LEDGER_ROWS
              + """
          SELECT count(*) FROM ledgers l
            JOIN customers c ON c.id = l.customer_id"""
              + NON_ZERO_ONLY
              + CLIENT_NAME_SEARCH)
  Page<ClientBalanceRow> clientBalancePage(
      @Param("trustAccountId") UUID trustAccountId,
      @Param("nonZeroOnly") boolean nonZeroOnly,
      @Param("search") String search,
      Pageable pageable);

  /**
   * The client ids of {@link #clientBalancePage}'s rows on one account, unpaged and unsearched —
   * the same {@link #CLIENT_LEDGER_ROWS} and {@link #NON_ZERO_ONLY} fragments, so with {@code
   * nonZeroOnly} they are exactly the clients its "Non-zero balances only" list counts (D-126). The
   * trust dashboard's firm-wide Active Clients figure is the distinct union of these over every
   * trust account (D-133, {@code ClientLedgerService.countActiveClients}).
   */
  @Query(
      nativeQuery = true,
      value =
          CLIENT_LEDGER_ROWS
              + """
          SELECT l.customer_id FROM ledgers l
            JOIN customers c ON c.id = l.customer_id"""
              + NON_ZERO_ONLY)
  List<UUID> clientIdsOnAccount(
      @Param("trustAccountId") UUID trustAccountId, @Param("nonZeroOnly") boolean nonZeroOnly);

  /** One client on one account (the client-ledger card): empty when it has no posted row. */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.customer_id AS customerId, COALESCE(SUM(t.ledger_effect), 0) AS balance,
                 MAX(t.transaction_date) AS lastTransactionDate
            FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.customer_id = :customerId
             AND t.ledger = 'CLIENT' AND t.posted_at IS NOT NULL
           GROUP BY t.customer_id""")
  Optional<ClientBalanceRow> clientSummary(
      @Param("trustAccountId") UUID trustAccountId, @Param("customerId") UUID customerId);

  /**
   * Posted {@code CLIENT}-ledger effect per client and transaction type on one account, as at
   * {@code asAt} (G89-F13): the rows {@code LedgerTotals} folds into the client-ledger totals. A
   * REVERSAL row is grouped under the type of the row it reverses, so a reversal nets against the
   * total it undoes; per client the rows therefore sum exactly to {@link #clientBalance} for the
   * same {@code asAt}. (646A: a reversed original and its REVERSAL both carry zero effect, so the
   * reversed amount drops out of its type's total, as under HEAD's status filter.) {@code total} is
   * the signed {@code ledger_effect} sum. Callers short-circuit an empty collection.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.customer_id AS customerId,
                 COALESCE(o.transaction_type, t.transaction_type) AS transactionType,
                 COALESCE(SUM(t.ledger_effect), 0) AS total
            FROM trust_transactions t
            LEFT JOIN trust_transactions o ON o.id = t.reversal_of
           WHERE t.trust_account_id = :trustAccountId AND t.customer_id IN (:customerIds)
             AND t.ledger = 'CLIENT' AND t.posted_at IS NOT NULL"""
              + AS_AT
              + """

           GROUP BY t.customer_id, COALESCE(o.transaction_type, t.transaction_type)""")
  List<CustomerTypeTotalRow> clientTotalsByType(
      @Param("trustAccountId") UUID trustAccountId,
      @Param("customerIds") Collection<UUID> customerIds,
      @Param("asAt") LocalDate asAt);

  /**
   * 648E (§16.2.8, ADR-379 L7): per client, what is held for them in section 86(4) investments
   * placed <em>from</em> {@code fundingAccountId} — the posted {@code CLIENT_INVESTMENT} effect on
   * the investment account holding each such investment (the {@link #investmentBalance} of every
   * client investment funded from the account). With the client's card on the funding account it
   * makes the client's total held in trust: general ({@code CLIENT}) + invested, unchanged by a
   * placement. Nothing is placed from an investment account, so there it is empty. Undated, like
   * {@link #clientSummary}. Callers short-circuit an empty collection ({@code IN ()} is invalid
   * SQL).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.customer_id AS customerId, COALESCE(SUM(t.ledger_effect), 0) AS balance,
                 MAX(t.transaction_date) AS lastTransactionDate
            FROM trust_transactions t
            JOIN trust_investments i ON i.id = t.investment_id
           WHERE i.trust_account_id = :fundingAccountId
             AND t.trust_account_id = i.investment_account_id
             AND t.customer_id IN (:customerIds)
             AND t.ledger = 'CLIENT_INVESTMENT' AND t.posted_at IS NOT NULL
           GROUP BY t.customer_id""")
  List<ClientBalanceRow> investedBalancesByClient(
      @Param("fundingAccountId") UUID fundingAccountId,
      @Param("customerIds") Collection<UUID> customerIds);

  /**
   * 648F (§16.6.4, ADR-379 L7): what is held for one client in section 86(4) investments placed
   * from {@code fundingAccountId}, as at {@code asAt} (null = every posted row) — {@link
   * #investedBalancesByClient}'s predicate (the funding-account rule) for one client with the as-at
   * bound. The client documents' invested balance at the statement date.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.ledger_effect), 0) FROM trust_transactions t
            JOIN trust_investments i ON i.id = t.investment_id
           WHERE i.trust_account_id = :fundingAccountId
             AND t.trust_account_id = i.investment_account_id
             AND t.customer_id = :customerId
             AND t.ledger = 'CLIENT_INVESTMENT' AND t.posted_at IS NOT NULL"""
              + AS_AT)
  BigDecimal clientInvestedBalance(
      @Param("fundingAccountId") UUID fundingAccountId,
      @Param("customerId") UUID customerId,
      @Param("asAt") LocalDate asAt);

  /**
   * 648F: one client's posted {@code CLIENT_INVESTMENT} effect per transaction type, for section
   * 86(4) investments placed from {@code fundingAccountId}, dated {@code fromDate}..{@code toDate}
   * inclusive. A REVERSAL is grouped under the type it reverses (its contra carries the original's
   * investment — {@code TrustTransaction.copyLedgerTargetFrom}), so a reversed interest entry nets
   * to zero under INV_INTEREST, exactly as {@link #clientTotalsByType} nets client-ledger
   * reversals.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.customer_id AS customerId,
                 COALESCE(o.transaction_type, t.transaction_type) AS transactionType,
                 COALESCE(SUM(t.ledger_effect), 0) AS total
            FROM trust_transactions t
            JOIN trust_investments i ON i.id = t.investment_id
            LEFT JOIN trust_transactions o ON o.id = t.reversal_of
           WHERE i.trust_account_id = :fundingAccountId
             AND t.trust_account_id = i.investment_account_id
             AND t.customer_id = :customerId
             AND t.ledger = 'CLIENT_INVESTMENT' AND t.posted_at IS NOT NULL
             AND t.transaction_date >= CAST(:fromDate AS date)
             AND t.transaction_date <= CAST(:toDate AS date)
           GROUP BY t.customer_id, COALESCE(o.transaction_type, t.transaction_type)""")
  List<CustomerTypeTotalRow> clientInvestedTotalsByType(
      @Param("fundingAccountId") UUID fundingAccountId,
      @Param("customerId") UUID customerId,
      @Param("fromDate") LocalDate fromDate,
      @Param("toDate") LocalDate toDate);

  /**
   * The matters and clients lists: each client's general ({@code CLIENT} ledger) balance across
   * every trust account. Callers short-circuit an empty collection ({@code IN ()} is invalid SQL).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT t.customer_id AS customerId, COALESCE(SUM(t.ledger_effect), 0) AS balance,
                 MAX(t.transaction_date) AS lastTransactionDate
            FROM trust_transactions t
           WHERE t.customer_id IN (:customerIds) AND t.ledger = 'CLIENT'
             AND t.posted_at IS NOT NULL
           GROUP BY t.customer_id""")
  List<ClientBalanceRow> generalBalancesByClient(
      @Param("customerIds") Collection<UUID> customerIds);

  /**
   * One client's general ({@code CLIENT} ledger) balance across every trust account — {@code
   * TrustBoundaryGuard} and {@code TrustAwareCollectionsAdvisor}. Invested money is not available
   * to pay a fee note, so it is not added (§16.3.2 consumer table).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.ledger_effect), 0) FROM trust_transactions t
           WHERE t.customer_id = :customerId AND t.ledger = 'CLIENT'
             AND t.posted_at IS NOT NULL""")
  BigDecimal generalBalance(@Param("customerId") UUID customerId);

  /**
   * The money held for a matter: {@code CLIENT} + {@code CLIENT_INVESTMENT} (§16.3.2) — the matter
   * closure gate {@code TRUST_BALANCE_ZERO} and the matter trust tile. A matter with money still
   * invested cannot be closed as "nil trust balance".
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.ledger_effect), 0) FROM trust_transactions t
           WHERE t.project_id = :projectId AND t.ledger IN ('CLIENT', 'CLIENT_INVESTMENT')
             AND t.posted_at IS NOT NULL""")
  BigDecimal matterBalance(@Param("projectId") UUID projectId);

  /**
   * One client on every account it ever used (Phase 95 681A, §20.3.4.1): per account its general
   * ({@code CLIENT}) balance and what is held in section 86(4) investments placed from it ({@link
   * #CLIENT_LEDGER_ROWS}' predicates and funding-account rule, transposed: grouped by account for
   * one client), the last posted date and the posted entries dated from {@code activitySince} (null
   * = all), as at {@code asAt} (null = every posted row). An account whose rows all lie after
   * {@code asAt} comes back with zeros and no activity.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          WITH general AS (
            SELECT t.trust_account_id AS account_id,
                   COALESCE(SUM(t.ledger_effect) FILTER (WHERE """
              + IN_RANGE
              + """
                   ), 0) AS balance,
                   MAX(t.transaction_date) FILTER (WHERE """
              + IN_RANGE
              + """
                   ) AS last_date,
                   COUNT(*) FILTER (WHERE """
              + IN_RANGE
              + """
                     AND (CAST(:activitySince AS date) IS NULL
                          OR t.transaction_date >= CAST(:activitySince AS date))) AS active
              FROM trust_transactions t
             WHERE t.customer_id = :customerId AND t.ledger = 'CLIENT' AND t.posted_at IS NOT NULL
             GROUP BY t.trust_account_id),
          invested AS (
            SELECT i.trust_account_id AS account_id,
                   COALESCE(SUM(t.ledger_effect) FILTER (WHERE """
              + IN_RANGE
              + """
                   ), 0) AS balance,
                   MAX(t.transaction_date) FILTER (WHERE """
              + IN_RANGE
              + """
                   ) AS last_date,
                   COUNT(*) FILTER (WHERE """
              + IN_RANGE
              + """
                     AND (CAST(:activitySince AS date) IS NULL
                          OR t.transaction_date >= CAST(:activitySince AS date))) AS active
              FROM trust_transactions t
              JOIN trust_investments i ON i.id = t.investment_id
             WHERE t.customer_id = :customerId AND t.ledger = 'CLIENT_INVESTMENT'
               AND t.trust_account_id = i.investment_account_id AND t.posted_at IS NOT NULL
             GROUP BY i.trust_account_id)
          SELECT a.id AS trustAccountId, COALESCE(g.balance, 0) AS generalBalance,
                 COALESCE(v.balance, 0) AS investedBalance,
                 GREATEST(g.last_date, v.last_date) AS lastTransactionDate,
                 COALESCE(g.active, 0) + COALESCE(v.active, 0) AS activityCount
            FROM trust_accounts a
            LEFT JOIN general g ON g.account_id = a.id
            LEFT JOIN invested v ON v.account_id = a.id
           WHERE (g.account_id IS NOT NULL OR v.account_id IS NOT NULL)
           ORDER BY a.is_primary DESC, a.opened_date, a.id""")
  List<ClientAccountBalanceRow> clientBalancesByAccount(
      @Param("customerId") UUID customerId,
      @Param("asAt") LocalDate asAt,
      @Param("activitySince") LocalDate activitySince);

  /**
   * The money of {@link #matterBalance}, per account and client (681A, §20.3.4.2): invested money
   * on the account it was placed from. The rows' totals sum to {@link #matterBalance}.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(i.trust_account_id, t.trust_account_id) AS trustAccountId,
                 t.customer_id AS customerId,
                 COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT'), 0)
                   AS generalBalance,
                 COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT_INVESTMENT'), 0)
                   AS investedBalance
            FROM trust_transactions t
            LEFT JOIN trust_investments i
                   ON i.id = t.investment_id AND t.ledger = 'CLIENT_INVESTMENT'
           WHERE t.project_id = :projectId AND t.ledger IN ('CLIENT', 'CLIENT_INVESTMENT')
             AND t.posted_at IS NOT NULL
           GROUP BY COALESCE(i.trust_account_id, t.trust_account_id), t.customer_id
          HAVING SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT') <> 0
              OR SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT_INVESTMENT') <> 0""")
  List<MatterAccountBalanceRow> matterBalancesByAccount(@Param("projectId") UUID projectId);

  /**
   * Every book-side term of EQ-2 for one account as at {@code asAt} (Phase 92 646C, §16.3.3,
   * ADR-377): the cashbook and the six creditor terms. {@code otherNonClient} is always zero in
   * this phase; it is a term so a future creditor type is counted from its first row. {@code asAt}
   * is required. Index: {@code idx_trust_txn_ledger_sum} (V16).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT
            COALESCE(SUM(t.cashbook_effect), 0) AS cashbook,
            COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT'), 0) AS clientLedgers,
            COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT_INVESTMENT'), 0)
              AS investmentCreditors,
            COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'NON_CLIENT'
                                                    AND ca.account_type = 'FUND_INTEREST_AND_CHARGES'), 0)
              AS fundLedger,
            COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'NON_CLIENT'
                                                    AND ca.account_type = 'UNIDENTIFIED_DEPOSITS'), 0)
              AS unidentified,
            COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'NON_CLIENT'
                                                    AND ca.account_type NOT IN ('FUND_INTEREST_AND_CHARGES',
                                                                                'UNIDENTIFIED_DEPOSITS')), 0)
              AS otherNonClient,
            COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'INTER_ACCOUNT'), 0) AS interAccount
          FROM trust_transactions t
          LEFT JOIN trust_creditor_accounts ca ON ca.id = t.creditor_account_id
          WHERE t.trust_account_id = :trustAccountId
            AND t.posted_at IS NOT NULL
            AND t.transaction_date <= CAST(:asAt AS date)
          """)
  TrustPositionRow position(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * Outstanding items as at {@code asAt} (646C, §16.3.3, ADR-377): posted rows that move the
   * cashbook, dated on or before {@code asAt}, not matched to a statement line dated on or before
   * {@code asAt} — a match is dated by the LINE's date, never by when it was made. A reversed row
   * and its posted reversal, neither on a statement line, cancel and are not outstanding.
   * Cashbook-neutral rows never reach the bank and are never outstanding. Replaces the old
   * status/type-list pair (649B F4). {@code asAt} is required. Phase 93 (657A, ADR-386): a row
   * cleared at the cutover date (an opening entry the cutover bank balance already holds) is never
   * outstanding.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT
            COALESCE( SUM(t.cashbook_effect) FILTER (WHERE t.cashbook_effect > 0), 0) AS outstandingDeposits,
            COALESCE(-SUM(t.cashbook_effect) FILTER (WHERE t.cashbook_effect < 0), 0) AS outstandingPayments
          FROM trust_transactions t
          LEFT JOIN bank_statement_lines l ON l.id = t.bank_statement_line_id
          WHERE t.trust_account_id = :trustAccountId
            AND t.posted_at IS NOT NULL
            AND t.cashbook_effect <> 0
            AND NOT t.cleared_at_cutover
            AND t.transaction_date <= CAST(:asAt AS date)
            AND (t.bank_statement_line_id IS NULL OR l.transaction_date > CAST(:asAt AS date))
            AND NOT (t.bank_statement_line_id IS NULL AND t.reversed_by_id IS NOT NULL AND EXISTS (
                       SELECT 1 FROM trust_transactions r
                        WHERE r.id = t.reversed_by_id AND r.posted_at IS NOT NULL
                          AND r.bank_statement_line_id IS NULL
                          AND r.transaction_date <= CAST(:asAt AS date)))
            AND NOT (t.bank_statement_line_id IS NULL AND t.reversal_of IS NOT NULL AND EXISTS (
                       SELECT 1 FROM trust_transactions o
                        WHERE o.id = t.reversal_of AND o.bank_statement_line_id IS NULL))
          """)
  OutstandingItemsRow outstanding(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * An investment's balance (648A, §16.3.7): its posted rows on the account holding it — the {@code
   * CLIENT_INVESTMENT} ledger for a section 86(4) investment (capital plus every net interest
   * entry, less the withdrawal), the {@code INTER_ACCOUNT} ledger for a section 86(3) one (its
   * principal while held). The Fund's share ({@code NON_CLIENT}) is not the investment's. What a
   * withdrawal returns; zero once withdrawn.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.ledger_effect), 0) FROM trust_transactions t
           WHERE t.investment_id = :investmentId AND t.trust_account_id = :investmentAccountId
             AND t.ledger IN ('CLIENT_INVESTMENT', 'INTER_ACCOUNT') AND t.posted_at IS NOT NULL""")
  BigDecimal investmentBalance(
      @Param("investmentId") UUID investmentId,
      @Param("investmentAccountId") UUID investmentAccountId);

  /**
   * {@link #investmentBalance} for a page of investments at once (an investment with no row: 0).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT i.id AS investmentId, COALESCE(SUM(t.ledger_effect), 0) AS balance
            FROM trust_investments i
            LEFT JOIN trust_transactions t ON t.investment_id = i.id
                  AND t.trust_account_id = i.investment_account_id
                  AND t.ledger IN ('CLIENT_INVESTMENT', 'INTER_ACCOUNT')
                  AND t.posted_at IS NOT NULL
           WHERE i.id IN (:investmentIds)
           GROUP BY i.id""")
  List<InvestmentBalanceRow> investmentBalances(
      @Param("investmentIds") Collection<UUID> investmentIds);

  // --- integrity check (649C, §16.3.9): what TrustBooksService does not already compute ----------

  /**
   * EQ-4 (a) as at {@code asAt} (649C): posted rows on the account's unidentified-deposits ledger,
   * reversals included, that name no item. Zero when EQ-4 holds. {@code asAt} is required.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT count(*) FROM trust_transactions t
            JOIN trust_creditor_accounts ca ON ca.id = t.creditor_account_id
           WHERE t.trust_account_id = :trustAccountId AND t.ledger = 'NON_CLIENT'
             AND ca.account_type = 'UNIDENTIFIED_DEPOSITS' AND t.posted_at IS NOT NULL
             AND t.transaction_date <= CAST(:asAt AS date) AND t.unidentified_deposit_id IS NULL""")
  long unidentifiedRowsWithoutItem(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * EQ-4 (b–d) and {@code UNIDENTIFIED_OVER_ONE_YEAR} (649C): every unidentified deposit of the
   * account with its balance as at {@code asAt} from its own posted {@code NON_CLIENT} rows, oldest
   * first. Index: {@code idx_trust_txn_unidentified_deposit}. {@code asAt} is required.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT d.id AS id, d.amount AS amount, d.status AS status,
                 d.received_date AS receivedDate, d.bank_description AS bankDescription,
                 COALESCE((SELECT SUM(t.ledger_effect) FROM trust_transactions t
                            WHERE t.unidentified_deposit_id = d.id AND t.ledger = 'NON_CLIENT'
                              AND t.posted_at IS NOT NULL
                              AND t.transaction_date <= CAST(:asAt AS date)), 0) AS balance
            FROM unidentified_deposits d
           WHERE d.trust_account_id = :trustAccountId
           ORDER BY d.received_date, d.created_at, d.id""")
  List<UnidentifiedItemBalanceRow> unidentifiedItemBalances(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * EQ-5 (649C): each investment held in the account (its {@code investment_account_id}), with the
   * record's side as at {@code asAt} — the principal once its placement row is posted, the net of
   * its posted interest entries ({@code trust_investment_interest}, not the rows), the withdrawal
   * once dated — and its posted rows' balance on the holding account. {@code asAt} is required.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT i.id AS investmentId, i.institution AS institution,
                 i.account_number AS accountNumber,
                 CASE WHEN EXISTS (SELECT 1 FROM trust_transactions p
                                    WHERE p.id = i.deposit_transaction_id
                                      AND p.posted_at IS NOT NULL
                                      AND p.transaction_date <= CAST(:asAt AS date))
                      THEN i.principal ELSE 0 END AS placed,
                 COALESCE((SELECT SUM(e.net_amount) FROM trust_investment_interest e
                            WHERE e.investment_id = i.id AND e.status = 'POSTED'
                              AND e.entry_date <= CAST(:asAt AS date)), 0) AS interest,
                 CASE WHEN i.withdrawal_date <= CAST(:asAt AS date)
                      THEN COALESCE(i.withdrawal_amount, 0) ELSE 0 END AS withdrawn,
                 COALESCE((SELECT SUM(t.ledger_effect) FROM trust_transactions t
                            WHERE t.investment_id = i.id
                              AND t.trust_account_id = i.investment_account_id
                              AND t.ledger IN ('CLIENT_INVESTMENT', 'INTER_ACCOUNT')
                              AND t.posted_at IS NOT NULL
                              AND t.transaction_date <= CAST(:asAt AS date)), 0) AS balance
            FROM trust_investments i
           WHERE i.investment_account_id = :trustAccountId
           ORDER BY i.deposit_date, i.created_at, i.id""")
  List<InvestmentTieRow> investmentTies(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);

  /**
   * {@code CHARGES_TO_REFUND} (649C, E3, OL-3): non-recoverable {@code BANK_CHARGE} amounts and
   * {@code CHARGE_REFUND} amounts posted on the account as at {@code asAt}; a row whose posted
   * reversal is dated on or before {@code asAt} is excluded (as-at correct). The VAT of a
   * recoverable charge is not counted (OL-3 working assumption). {@code asAt} is required.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT COALESCE(SUM(t.amount) FILTER (WHERE t.transaction_type = 'BANK_CHARGE'
                                                  AND t.charge_recoverable = false), 0)
                   AS nonRecoverableCharges,
                 COALESCE(SUM(t.amount) FILTER (WHERE t.transaction_type = 'CHARGE_REFUND'), 0)
                   AS refunds
            FROM trust_transactions t
           WHERE t.trust_account_id = :trustAccountId AND t.posted_at IS NOT NULL
             AND t.transaction_type IN ('BANK_CHARGE', 'CHARGE_REFUND')
             AND t.transaction_date <= CAST(:asAt AS date)
             AND NOT EXISTS (SELECT 1 FROM trust_transactions r
                              WHERE r.reversal_of = t.id AND r.posted_at IS NOT NULL
                                AND r.transaction_date <= CAST(:asAt AS date))""")
  ChargesToRefundRow chargesToRefund(
      @Param("trustAccountId") UUID trustAccountId, @Param("asAt") LocalDate asAt);
}
