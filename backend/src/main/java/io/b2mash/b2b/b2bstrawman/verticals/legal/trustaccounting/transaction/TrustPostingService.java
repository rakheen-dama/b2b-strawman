package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceConflictException;
import io.b2mash.b2b.b2bstrawman.project.ProjectLifecycleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.FinalReconciliationWindow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerCardRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.OpeningAuthority;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one place posting effects are written (Phase 92, ADR-378, architecture §16.3.2). Effects come
 * only from {@link TrustTransactionType}; no caller passes a sign. Applies no sufficiency check —
 * those stay in {@link TrustTransactionService} under the client's lock anchor (§16.2.3) — so the
 * demo seeder can leave its second client in debit on purpose (§16.3.15).
 *
 * <p>A reversal is a contra entry (649B, ADR-378, §16.3.11): the {@code REVERSAL} row carries the
 * negation of its original's registry effect on the original's ledger, on its own date; the
 * original keeps its effects and is only marked {@code REVERSED} with {@code reversedById}. So a
 * balance as at any date before the reversal still shows the original — history is never rewritten.
 * A credit contra awaiting approval posts in {@link #postReversalOnApproval}.
 *
 * <p>It is also the only main class that saves a trust transaction: the unposted state changes
 * (first approval in dual mode, rejection) and reconciliation's bank-line link go through the
 * narrow methods below, none of which touches effects or {@code posted_at}. {@code
 * TrustPostingRulesTest} (ArchUnit) holds that no other main class calls {@code
 * TrustTransaction.applyPosting} or {@code TrustTransactionRepository.save*}; the row CHECK {@code
 * chk_trust_txn_posting} (V16, tightened in V17) refuses a posted status without {@code posted_at},
 * or a posted row that does not move its ledger by exactly its amount, at the database.
 *
 * <p>A {@code WITH_PAIR} row (647D: the {@code UNIDENT_ALLOC_IN} of an approved allocation) posts
 * only with its pair, through {@link #recordWithPair}.
 *
 * <p>Every posting for a client runs under the client's lock anchor: callers take it with {@link
 * #lockClient} before reading a derived balance and posting (§16.2.3, T5).
 *
 * <p>Every {@code posted_at} is stamped under the account's posting lock ({@link #postedNow}, 650A
 * F-1): a shared row lock on the trust account, held to commit, which the Rule 54.15 list's lock
 * waits for — so no posting can be stamped before a list's {@code locked_at} and commit after the
 * list has read the books.
 *
 * <p>The global lock order (650A F-1, F-10, F-11) — every trust path takes the locks it needs in
 * this order, and none from an earlier step after one from a later step:
 *
 * <ol>
 *   <li>the path's own rows, in the order documented at each path — a bank statement line, an
 *       unidentified deposit item, an investment's placement row then its investment row then an
 *       interest entry, trust transaction rows — and the bank statement;
 *   <li>the matter rows the path posts money to, {@code FOR KEY SHARE} ({@link #requireMatterOpen},
 *       {@link #requireMattersOpen}: two matters in ascending UUID order) — as soon as the path
 *       knows the matter (from its request, or from the row it has just locked: an approval, a
 *       reversal, a withdrawal), and always before any client anchor or account row. The one
 *       relaxation of "never an earlier step after a later one": a path may lock further own rows
 *       (step 1) after its matter — a contra's original, an unidentified item, an investment or
 *       interest row — because key-share locks on a matter never block each other and the closure
 *       that takes it {@code FOR UPDATE} takes no trust lock;
 *   <li>client lock anchors ({@link #lockClient}; two clients in ascending UUID order);
 *   <li>trust account rows: the posting lock ({@code FOR SHARE}, {@link #postedNow}) or an
 *       account-level lock ({@code FOR UPDATE}: the Rule 54.15 list, an account's update or
 *       closing, a placement request, a section 86(3) placement's approval, and — FU-9 — the final
 *       approval of a payment, refund, fee transfer, section 86(4) placement or payment to the
 *       Fund, for its cashbook check, after the client's anchor or the unidentified item). A path
 *       that touches two accounts — only an investment's placement, approval or withdrawal, never
 *       two accounts of the same type — takes the trust banking account before the investment
 *       account.
 * </ol>
 *
 * Account rows come last because the posting lock is taken here, after the caller's locks: a path
 * that takes an account lock itself takes its client anchors first ({@code
 * TrustInvestmentService.placeInvestment}) and both accounts before the first leg posts ({@code
 * withdrawInvestment}). One exception: a placement's approval locks its new investment row after
 * the funding account — safe because it holds the placement row, which a withdrawal or rejection of
 * that investment takes first, and interest on an investment whose placement is unapproved is
 * refused before it posts. Within one transaction an account row held {@code FOR UPDATE} may be
 * re-taken {@code FOR SHARE} (already held), never the reverse (a lock upgrade).
 *
 * <p>Phase 95 (678A, ADR-404), account management: {@code TrustPrimaryLock}, then the account
 * {@code FOR UPDATE}, then the UPDATE of the other primary (its row locked first); never taken by a
 * posting. A posting holds at most one banking account row — {@code FOR SHARE}, or {@code FOR
 * UPDATE} for a cashbook check — then at most an investment account's, and no advisory lock, so no
 * cycle exists. An account's {@code FOR UPDATE} (Hibernate emits {@code FOR NO KEY UPDATE})
 * conflicts with the posting lock but does not block the insert of a row that references the
 * account: a payment raised while its account is being closed is not prevented, and its approval is
 * refused in {@link #postedNow}.
 *
 * <p>Phase 95 (683B, ADR-408), the stored firm-wide monthly list: completing a month-end
 * reconciliation takes the per-tenant advisory lock {@code kazi:trust-firm-list:<schema>} after the
 * account row ({@code TrustMonthlyListService.lock}), and takes no row lock after it — the
 * firm-list advisory lock comes after the account row and takes no row lock; no posting takes it.
 *
 * <p>Closed matters (founder ruling 2026-11-29): a CLOSED or ARCHIVED matter takes no trust money
 * until it is reopened — closing needs a zero matter balance ({@code TrustBalanceZeroGate}), and a
 * posting after it would put the closed file out of balance. Every path calls {@link
 * #requireMatterOpen} for each matter it posts to before any balance or cover check and before any
 * write. Every posting method here repeats the check on the row's matter (the backstop: re-taking a
 * key-share lock the path already holds). The guard reads the status as a scalar under the lock, so
 * it never sees a stale persistence-context status. The matter's {@code FOR KEY SHARE} is held to
 * commit, so a concurrent closure ({@code MatterClosureService}: the matter {@code FOR UPDATE},
 * then its gates, which only read) either waits for the posting and counts it, or is waited for and
 * refuses it. The only lockers that conflict with it are closure and reopen ({@code FOR UPDATE});
 * an ordinary matter {@code UPDATE} ({@code FOR NO KEY UPDATE}) does not. Closure and reopen take
 * no trust lock, and no trust path updates the matter itself. So CLOSED is serialised with closure,
 * but the ARCHIVED refusal is best-effort: archive / restore are plain {@code UPDATE}s that do not
 * wait for the posting, and a posting can commit on a matter archived concurrently (accepted, PR
 * #1911: archive has no gates — a matter with trust money can already be archived — so the race
 * allows nothing archive does not).
 *
 * <p>Automation: actions run {@code REQUIRES_NEW} on their own connection ({@code
 * AutomationActionExecutor.executeInNewTransaction}). An action that updates a matter this
 * transaction holds is not blocked: {@code FOR KEY SHARE} does not conflict with a plain {@code
 * UPDATE} (with the earlier {@code FOR SHARE} it would have waited on its own outer transaction).
 * Rejections, bank-line links and reads are not postings and are never refused.
 *
 * <p>Phase 93 (657A, ADR-386): a take-on's opening entries post only through {@link
 * #recordOpening}, under an {@code OpeningAuthority} (the batch, its cutover date and the trust
 * sign-off), {@code APPROVED} with the signer as approver and {@code cleared_at_cutover} from the
 * registry's {@link TrustTransactionType.Clearance}. Every other posting path refuses a take-on
 * type and refuses an entry dated on or before the account's take-on cutover date ({@code
 * DATED_BEFORE_TAKE_ON}, 409) — checked under the posting lock in {@link #postedNow}, and with a
 * plain read on the two unposted saves. {@link #linkBankLine} refuses a row cleared at the cutover
 * date ({@code CLEARED_AT_CUTOVER}, 409). The lock order above is unchanged: {@code recordOpening}
 * takes the posting lock last, like every other path.
 */
@Service
public class TrustPostingService {

  /** 409 code: a non-take-on entry dated on or before an account's take-on cutover date (657A). */
  public static final String DATED_BEFORE_TAKE_ON = "DATED_BEFORE_TAKE_ON";

  /** 409 code: an entry cleared at the cutover date offered for a bank line (657A). */
  public static final String CLEARED_AT_CUTOVER = "CLEARED_AT_CUTOVER";

  /** "31 October 2026" — the cutover date in a refusal (X3). */
  private static final DateTimeFormatter TAKE_ON_DATE =
      DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

  /**
   * What a closed matter refuses (founder ruling 2026-11-29): "This matter is closed. Reopen it to
   * post trust money to it." ({@link ProjectLifecycleGuard#requireNotClosed}).
   */
  static final String POST_TRUST_MONEY = "post trust money to it";

  private final TrustTransactionRepository transactionRepository;
  private final ClientLedgerCardRepository ledgerCardRepository;
  private final TrustAccountRepository trustAccountRepository;
  private final ProjectLifecycleGuard lifecycleGuard;
  private final FinalReconciliationWindow finalReconciliationWindow;
  private final Clock clock;

  public TrustPostingService(
      TrustTransactionRepository transactionRepository,
      ClientLedgerCardRepository ledgerCardRepository,
      TrustAccountRepository trustAccountRepository,
      ProjectLifecycleGuard lifecycleGuard,
      FinalReconciliationWindow finalReconciliationWindow,
      Clock clock) {
    this.transactionRepository = transactionRepository;
    this.ledgerCardRepository = ledgerCardRepository;
    this.trustAccountRepository = trustAccountRepository;
    this.lifecycleGuard = lifecycleGuard;
    this.finalReconciliationWindow = finalReconciliationWindow;
    this.clock = clock;
  }

  /**
   * Refuses (400) trust money for a CLOSED or ARCHIVED matter: "Matter is closed" / "This matter is
   * closed. Reopen it to post trust money to it." (archived: "Restore it"). A null matter (a
   * client-less or legacy row) is not checked. Reads the matter's status {@code FOR KEY SHARE} and
   * holds it to the end of the caller's transaction (class Javadoc, closed matters). {@code
   * MANDATORY}: the lock is the caller's.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void requireMatterOpen(UUID matterId) {
    if (matterId != null) {
      lifecycleGuard.requireNotClosed(matterId, POST_TRUST_MONEY);
    }
  }

  /**
   * {@link #requireMatterOpen} for the two matters of a transfer (source and target), in ascending
   * UUID order — the order two client anchors are taken in. Either may be null; the same matter is
   * checked once.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void requireMattersOpen(UUID first, UUID second) {
    if (first == null || second == null || first.equals(second)) {
      requireMatterOpen(first != null ? first : second);
      return;
    }
    boolean ascending = first.compareTo(second) < 0;
    requireMatterOpen(ascending ? first : second);
    requireMatterOpen(ascending ? second : first);
  }

  /**
   * Ensures the client's lock anchor exists, then takes its row lock (ADR-231 lock kept, ADR-378).
   * The native {@code INSERT … ON CONFLICT DO NOTHING} handles two concurrent first postings for
   * the client; the {@code FOR UPDATE} re-query then serialises every posting for it, so a
   * sufficiency check on the derived balance and the posting it guards cannot race. Two clients are
   * locked in ascending UUID order by the caller. Joins the caller's transaction (mandatory): the
   * lock is held until that transaction ends.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void lockClient(UUID trustAccountId, UUID customerId) {
    ledgerCardRepository.insertLockAnchorIfAbsent(trustAccountId, customerId);
    ledgerCardRepository
        .findByAccountAndCustomerForUpdate(trustAccountId, customerId)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Lock anchor missing after upsert for account="
                        + trustAccountId
                        + " customer="
                        + customerId));
  }

  /** A row whose type posts when recorded (approval = NONE): persisted RECORDED and posted now. */
  @Transactional
  public TrustTransaction record(TrustTransaction draft) {
    return record(draft, false);
  }

  /**
   * RG-a2: {@link #record} for a bank line recorded from the statement ({@code
   * StatementLinePostingService.recordFromLine}). On a CLOSED account the posting lock admits it
   * when its type is {@link TrustTransactionType#recordableAfterClose} and it is dated in the
   * account's final-reconciliation window; any other row is refused as by {@link #record}.
   */
  @Transactional
  public TrustTransaction recordBankLine(TrustTransaction draft) {
    return record(draft, true);
  }

  private TrustTransaction record(TrustTransaction draft, boolean bankLine) {
    requireMatterOpen(draft.getProjectId());
    var type = TrustTransactionType.of(draft.getTransactionType());
    if (type.recordedOnlyAtTakeOn()) {
      throw new IllegalStateException(
          "record is not the posting path for " + type + " (a take-on type: recordOpening only)");
    }
    require(type.approval() == TrustTransactionType.Approval.NONE, type, "record");
    draft.setStatus("RECORDED");
    draft.applyPosting(type.effectFor(draft.getAmount()), postedNow(draft, bankLine ? type : null));
    return transactionRepository.save(draft);
  }

  /**
   * A row whose type needs approval (approval = REQUIRED): persisted AWAITING_APPROVAL with its
   * ledger and zero effects (unposted).
   */
  @Transactional
  public TrustTransaction recordAwaitingApproval(TrustTransaction draft) {
    requireMatterOpen(draft.getProjectId());
    var type = TrustTransactionType.of(draft.getTransactionType());
    require(
        type.approval() == TrustTransactionType.Approval.REQUIRED, type, "recordAwaitingApproval");
    // Unposted: a plain read. postOnApproval re-checks under the posting lock.
    requireAfterTakeOn(draft, takeOnCutoverOf(draft));
    draft.setStatus("AWAITING_APPROVAL");
    draft.applyPosting(TrustLedgerEffect.zero(type.ledger()), null);
    return transactionRepository.save(draft);
  }

  /**
   * A WITH_PAIR row (§16.2.1 — {@code UNIDENT_ALLOC_IN} from 647D; {@code INV_RECEIVE}, {@code
   * INV_RETURN} and their {@code FIRM_INV_*} twins from 648A): never recorded on its own; posted
   * now, in the transaction that posts {@code pair}, taking its pair's status and — when the pair
   * was approved — its approvers ("take effect with their pair and inherit whatever control their
   * pair had"). The pair is posted and {@code APPROVED} (a placement's receive leg) or {@code
   * RECORDED} (a withdrawal's return leg — the withdrawal needs no approval, §16.3.7). {@code
   * MANDATORY}: a pair leg must never post outside its pair's transaction.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public TrustTransaction recordWithPair(TrustTransaction draft, TrustTransaction pair) {
    requireMatterOpen(draft.getProjectId());
    var type = TrustTransactionType.of(draft.getTransactionType());
    require(type.approval() == TrustTransactionType.Approval.WITH_PAIR, type, "recordWithPair");
    boolean approved = "APPROVED".equals(pair.getStatus());
    if (pair.getPostedAt() == null || !(approved || "RECORDED".equals(pair.getStatus()))) {
      throw new IllegalStateException("recordWithPair: pair " + pair.getId() + " is not posted");
    }
    // The pair's status must be the one its own type posts with: REQUIRED → APPROVED, NONE →
    // RECORDED — so a leg never inherits a status (and approvers) its pair could not have earned.
    var pairApproval = TrustTransactionType.of(pair.getTransactionType()).approval();
    var pairPostsAs =
        switch (pairApproval) {
          case REQUIRED -> "APPROVED";
          case NONE -> "RECORDED";
          // AT_SIGN_OFF (657A): a take-on row is never a pair
          case WITH_PAIR, WITH_ORIGINAL, AT_SIGN_OFF -> null;
        };
    if (!pair.getStatus().equals(pairPostsAs)) {
      throw new IllegalStateException(
          "recordWithPair: pair "
              + pair.getId()
              + " is "
              + pair.getStatus()
              + " but its type "
              + pair.getTransactionType()
              + " posts with approval "
              + pairApproval);
    }
    draft.setStatus(pair.getStatus());
    if (approved) {
      draft.setApprovedBy(pair.getApprovedBy());
      draft.setApprovedAt(pair.getApprovedAt());
      draft.setSecondApprovedBy(pair.getSecondApprovedBy());
      draft.setSecondApprovedAt(pair.getSecondApprovedAt());
    }
    draft.applyPosting(type.effectFor(draft.getAmount()), postedNow(draft));
    return transactionRepository.save(draft);
  }

  /**
   * Final approval of a REQUIRED row: APPROVED, effects from the registry, posted now. The caller
   * has done maker-checker and the sufficiency check under the client's lock anchor. Sets {@code
   * approvedBy}/{@code approvedAt} only when unset (dual mode's first approver is already recorded;
   * single mode sets them before calling). A credit contra posts through {@link
   * #postReversalOnApproval}, never here.
   */
  @Transactional
  public TrustTransaction postOnApproval(TrustTransaction pending, UUID approverId) {
    requireAwaitingApproval(pending, "postOnApproval");
    requireMatterOpen(pending.getProjectId());
    var type = TrustTransactionType.of(pending.getTransactionType());
    require(type.approval() == TrustTransactionType.Approval.REQUIRED, type, "postOnApproval");
    markApproved(pending, approverId);
    pending.applyPosting(type.effectFor(pending.getAmount()), postedNow(pending));
    return transactionRepository.save(pending);
  }

  /**
   * Final approval of a credit contra ({@code NEEDS_APPROVAL} rule): the {@code REVERSAL} becomes
   * APPROVED and posts the negation of {@code original}'s effect now; the original keeps its
   * effects and is marked {@code REVERSED} (§16.3.11 — the H-a fix). The caller has locked the
   * pending row and the original, done maker-checker and checked the client still covers it.
   */
  @Transactional
  public TrustTransaction postReversalOnApproval(
      TrustTransaction pending, TrustTransaction original, UUID approverId) {
    requireAwaitingApproval(pending, "postReversalOnApproval");
    requireContraOf(pending, original);
    requireMatterOpen(pending.getProjectId());
    markApproved(pending, approverId);
    pending.applyPosting(contraOf(original), postedNow(pending));
    var saved = transactionRepository.save(pending);
    markReversed(original, saved);
    return saved;
  }

  /**
   * Dual mode's first approval of a REQUIRED row: records the first approver and leaves the row
   * AWAITING_APPROVAL and unposted (the second approval posts it through {@link #postOnApproval}).
   */
  @Transactional
  public TrustTransaction recordFirstApproval(TrustTransaction pending, UUID approverId) {
    requireAwaitingApproval(pending, "recordFirstApproval");
    requireMatterOpen(pending.getProjectId());
    pending.setApprovedBy(approverId);
    pending.setApprovedAt(clock.instant());
    return transactionRepository.save(pending);
  }

  /** Rejects a row awaiting approval: REJECTED, never posted (effects stay zero). */
  @Transactional
  public TrustTransaction reject(TrustTransaction pending, UUID rejecterId, String reason) {
    requireAwaitingApproval(pending, "reject");
    pending.setRejectedBy(rejecterId);
    pending.setRejectedAt(clock.instant());
    pending.setRejectionReason(reason);
    pending.setStatus("REJECTED");
    return transactionRepository.save(pending);
  }

  /**
   * An opening entry of a trust take-on (Phase 93 657A, ADR-386, architecture §17.3.9): a {@code
   * TAKE_ON}-origin type, posted {@code APPROVED} with the take-on's trust signer as approver and
   * the sign-off time as {@code approved_at} (FD-25, ADR-387 — the investment flows require an
   * approved placement), effects from the registry, and {@code cleared_at_cutover} from the type's
   * {@link TrustTransactionType.Clearance}. The row must name the authority's batch and be dated at
   * its cutover date. It runs no sufficiency or cover check (the commit's self-check is the proof,
   * 657C) and no {@code DATED_BEFORE_TAKE_ON} guard (a shared investment account may already be
   * taken on at the same date). Nothing is published: this service publishes no event, and the
   * commit publishes no {@code TrustTransactionRecordedEvent} (no portal email can fire). {@code
   * MANDATORY}: only inside the commit's transaction, after the caller's locks — the posting lock
   * is taken here last (global lock order, class Javadoc).
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public TrustTransaction recordOpening(TrustTransaction draft, OpeningAuthority authority) {
    Objects.requireNonNull(authority, "authority");
    var type = TrustTransactionType.of(draft.getTransactionType());
    require(type.approval() == TrustTransactionType.Approval.AT_SIGN_OFF, type, "recordOpening");
    requireMatterOpen(draft.getProjectId());
    if (!authority.batchId().equals(draft.getTakeOnBatchId())) {
      throw new IllegalStateException(
          "recordOpening: the row names take-on batch "
              + draft.getTakeOnBatchId()
              + " but the authority is for batch "
              + authority.batchId());
    }
    if (!authority.cutoverDate().equals(draft.getTransactionDate())) {
      throw new IllegalStateException(
          "recordOpening: an opening entry is dated at the cutover date "
              + authority.cutoverDate()
              + ", not "
              + draft.getTransactionDate());
    }
    draft.setStatus("APPROVED");
    draft.setApprovedBy(authority.signedBy());
    draft.setApprovedAt(authority.signedAt());
    lockForPosting(draft);
    if (accountIsClosed(draft)) {
      throw new IllegalStateException(
          "recordOpening: trust account " + draft.getTrustAccountId() + " is closed");
    }
    draft.applyPosting(type.effectFor(draft.getAmount()), clock.instant());
    draft.applyClearance(type.clearance());
    return transactionRepository.save(draft);
  }

  /**
   * Links (or, with a null {@code bankStatementLineId}, unlinks) a row and a bank statement line —
   * reconciliation's only write to a trust row. Effects, status and {@code posted_at} are
   * untouched. A row cleared at the cutover date is never linked (409 {@code CLEARED_AT_CUTOVER};
   * also {@code chk_trust_txn_cutover_cleared}).
   */
  @Transactional
  public TrustTransaction linkBankLine(TrustTransaction transaction, UUID bankStatementLineId) {
    if (bankStatementLineId != null && transaction.isClearedAtCutover()) {
      throw clearedAtCutover();
    }
    transaction.setBankStatementLineId(bankStatementLineId);
    return transactionRepository.save(transaction);
  }

  /** The X3 refusal for a cleared row offered to a bank line (shared with manual match). */
  public static ResourceConflictException clearedAtCutover() {
    return new ResourceConflictException(
        "Cleared at the cutover date",
        "This entry is part of the take-on position, which was cleared at the cutover date. It"
            + " cannot be matched to a bank statement line.",
        Map.of("code", CLEARED_AT_CUTOVER));
  }

  /**
   * A {@code REVERSAL} row for {@code original}, by the original type's reversal rule — this method
   * alone decides the reversal's status (§16.3.11). IMMEDIATE / PAIR / VIA_PAIR / OWNER (the caller
   * has already confined OWNER to its owner's own path): the contra posts RECORDED now with the
   * negation of the original's effect, and the original is marked {@code REVERSED} (its effects
   * untouched). NEEDS_APPROVAL: the contra is saved AWAITING_APPROVAL (unposted) and the original
   * is untouched until {@link #postReversalOnApproval}. Any other rule is refused. The reversal's
   * date is the caller's ({@code reversalDate}). Either way the contra carries the original's
   * ledger target — creditor account, investment and unidentified deposit (647A, 646B found.md,
   * 647B; {@link #contraDraft} copies client and matter) — so a {@code NON_CLIENT} contra satisfies
   * {@code chk_trust_txn_ledger_target}. Charge detail is not copied ({@code
   * chk_trust_txn_charge}).
   */
  @Transactional
  public TrustTransaction postReversal(TrustTransaction reversal, TrustTransaction original) {
    return postReversal(reversal, original, false);
  }

  /**
   * RG-a2: {@link #postReversal} for the contra of a row recorded from a bank statement line, when
   * the line is unmatched ({@code TrustTransactionService.reverseForUnmatch}). On a CLOSED account
   * the posting lock admits it when the original's type is {@link
   * TrustTransactionType#recordableAfterClose} and the contra is dated in the account's
   * final-reconciliation window; any other contra is refused as by {@link #postReversal}.
   */
  @Transactional
  public TrustTransaction postUnmatchReversal(
      TrustTransaction reversal, TrustTransaction original) {
    return postReversal(reversal, original, true);
  }

  private TrustTransaction postReversal(
      TrustTransaction reversal, TrustTransaction original, boolean bankLine) {
    var originalType = TrustTransactionType.of(original.getTransactionType());
    var rule = originalType.reversal();
    reversal.setReversalOf(original.getId());
    reversal.copyLedgerTargetFrom(original);
    requireContraOf(reversal, original);
    requireMatterOpen(reversal.getProjectId());
    return switch (rule) {
      case IMMEDIATE, PAIR, VIA_PAIR, OWNER -> {
        reversal.setStatus("RECORDED");
        reversal.applyPosting(
            contraOf(original), postedNow(reversal, bankLine ? originalType : null));
        var saved = transactionRepository.save(reversal);
        markReversed(original, saved);
        yield saved;
      }
      case NEEDS_APPROVAL -> {
        // Unposted: a plain read. postReversalOnApproval re-checks under the posting lock.
        requireAfterTakeOn(reversal, takeOnCutoverOf(reversal));
        reversal.setStatus("AWAITING_APPROVAL");
        reversal.applyPosting(TrustLedgerEffect.zero(original.getLedger()), null);
        yield transactionRepository.save(reversal);
      }
      default ->
          throw new InvalidStateException(
              "Cannot reverse transaction",
              "Transaction type " + original.getTransactionType() + " cannot be reversed");
    };
  }

  /**
   * A {@code REVERSAL} draft for {@code original} (648B OQ-2: moved here from {@code
   * TrustTransactionService} so every reversing caller — the generic and unmatch paths, and {@code
   * TrustInvestmentService.reverseInterest} — builds the same shape without a bean cycle): the
   * original's account, amount, client, matter and counterparty, reference {@code REV-} + the
   * original's (truncated to the 200-character column), {@code reason} as its description, dated
   * {@code reversalDate}, recorded by {@code memberId}; no status — {@link #postReversal} decides
   * it from the original's reversal rule and copies the rest of the ledger target.
   */
  public static TrustTransaction contraDraft(
      TrustTransaction original, String reason, LocalDate reversalDate, UUID memberId) {
    return new TrustTransaction(
        original.getTrustAccountId(),
        "REVERSAL",
        original.getAmount(),
        original.getCustomerId(),
        original.getProjectId(),
        original.getCounterpartyCustomerId(),
        reversalReference(original.getReference()),
        reason,
        reversalDate,
        null, // status: decided by postReversal from the original's reversal rule
        memberId);
  }

  /** {@code REV-} + the original reference, truncated to the 200-character column. */
  private static String reversalReference(String originalReference) {
    String ref = "REV-" + originalReference;
    if (ref.length() > 200) {
      ref = ref.substring(0, 200);
    }
    return ref;
  }

  /**
   * §16.10.3: the registry's effect for the original, negated, on the original's ledger — the one
   * place the contra's sign is decided (also read by the approval check in {@code
   * TrustTransactionService}).
   */
  static TrustLedgerEffect contraOf(TrustTransaction original) {
    return TrustTransactionType.of(original.getTransactionType())
        .effectFor(original.getAmount())
        .negated();
  }

  /**
   * The {@code posted_at} of a row about to post, read under its account's posting lock (650A F-1):
   * {@code FOR SHARE} on the trust account row, held until the posting's transaction ends. Postings
   * share it; the Rule 54.15 list's {@code FOR UPDATE} on the same row waits for every posting in
   * flight to commit before it reads the books, and a posting that starts while the list is locking
   * waits for it — so its {@code posted_at} falls after the list's {@code locked_at}. Taken here,
   * the one place {@code posted_at} is written, after the caller's own locks — the last step of the
   * global lock order (class Javadoc). Under that lock it also refuses a row dated on or before the
   * account's take-on cutover date (657A, {@code DATED_BEFORE_TAKE_ON}) — read after the lock, so a
   * take-on committed while this posting waited is seen. And it refuses an account closed since the
   * operation's own, unlocked status check (678A, FD-14).
   */
  private Instant postedNow(TrustTransaction row) {
    return postedNow(row, null);
  }

  /**
   * {@link #postedNow(TrustTransaction)} for a bank line recorded from the statement, or the contra
   * of one when its line is unmatched (RG-a2): {@code bankLine} is the line's type, which a closed
   * account may still admit ({@link #requireOpenAccount}); null for every other posting.
   */
  private Instant postedNow(TrustTransaction row, TrustTransactionType bankLine) {
    lockForPosting(row);
    requireOpenAccount(row, bankLine);
    requireAfterTakeOn(row, takeOnCutoverOf(row));
    return clock.instant();
  }

  /** The posting lock: FOR SHARE on the trust account row, held to commit (650A F-1). */
  private void lockForPosting(TrustTransaction row) {
    trustAccountRepository.findByIdForShare(row.getTrustAccountId());
  }

  /**
   * 678A (FD-14, HB-4): no money lands on a closed account. Read after the posting lock, which a
   * close waits for and is waited for by: a close that committed before it is seen here, one that
   * comes after sees this posting. 400, in the words of the operation's own closed-account refusal.
   *
   * <p>RG-a2 (founder ruling 2026-12-05): the one exception — a bank line recorded from the
   * statement, or its contra on unmatch ({@code bankLine}, the line's type), of a type {@link
   * TrustTransactionType#recordableAfterClose}, dated in the closed account's final-reconciliation
   * window. The closed date and cutover are committed values read under this lock; a date outside
   * the window is refused (400) in the window's words.
   */
  private void requireOpenAccount(TrustTransaction row, TrustTransactionType bankLine) {
    if (!accountIsClosed(row)) {
      return;
    }
    if (bankLine != null && bankLine.recordableAfterClose()) {
      LocalDate closedDate =
          trustAccountRepository.findClosedDate(row.getTrustAccountId()).orElse(null);
      if (closedDate != null) {
        finalReconciliationWindow.requireBankLineAllowed(
            row.getTrustAccountId(), closedDate, takeOnCutoverOf(row), row.getTransactionDate());
        return;
      }
    }
    throw new InvalidStateException(
        closedAccountTitle(
            TrustTransactionType.of(row.getTransactionType()), "APPROVED".equals(row.getStatus())),
        "Trust account is closed");
  }

  /** A JPQL scalar read, as {@link #takeOnCutoverOf}: the committed status, never a stale one. */
  private boolean accountIsClosed(TrustTransaction row) {
    return trustAccountRepository
        .findStatus(row.getTrustAccountId())
        .filter(status -> status == TrustAccountStatus.CLOSED)
        .isPresent();
  }

  /**
   * The title the operation stamping a {@code type} row already uses for its refusals (Phase 95
   * P-8); {@code onApproval} tells a credit contra posted by its approval from one posted at once.
   */
  static String closedAccountTitle(TrustTransactionType type, boolean onApproval) {
    return switch (type) {
      case DEPOSIT -> "Cannot record deposit";
      case TRANSFER_OUT, TRANSFER_IN -> "Cannot record transfer";
      case PAYMENT,
          FEE_TRANSFER,
          REFUND,
          UNIDENT_ALLOC_OUT,
          UNIDENT_FUND_PAY,
          INV_PLACE,
          FIRM_INV_PLACE ->
          "Cannot approve transaction";
      case REVERSAL -> onApproval ? "Cannot approve transaction" : "Cannot reverse transaction";
      case FUND_INTEREST, FUND_SWEEP, BANK_CHARGE, CHARGE_REFUND, UNIDENTIFIED_DEPOSIT ->
          "Cannot record statement line";
      case UNIDENT_ALLOC_IN -> "Cannot allocate deposit";
      case INV_RECEIVE, FIRM_INV_RECEIVE -> "Cannot place investment";
      case INV_WITHDRAW, INV_RETURN, FIRM_INV_WITHDRAW, FIRM_INV_RETURN ->
          "Cannot withdraw investment";
      case INV_INTEREST, FUND_INV_SHARE -> "Cannot record investment interest";
      case TAKEON_CLIENT,
          TAKEON_FUND,
          TAKEON_FUND_DEBIT,
          TAKEON_UNIDENTIFIED,
          TAKEON_INVESTMENT,
          TAKEON_FIRM_INV_OUT,
          TAKEON_FIRM_INV_IN,
          TAKEON_PAY_UNPRES,
          TAKEON_PAY_OFFSET,
          TAKEON_DEP_TRANSIT,
          TAKEON_DEP_OFFSET ->
          throw new IllegalStateException(type + " posts only through recordOpening");
    };
  }

  /**
   * The account's take-on cutover date, or null — a JPQL scalar read, so it is the committed value
   * even when the account is already managed in this persistence context.
   */
  private LocalDate takeOnCutoverOf(TrustTransaction row) {
    return trustAccountRepository.findTakeOnCutoverDate(row.getTrustAccountId()).orElse(null);
  }

  /**
   * Phase 93 (§17.3.11, FD-1): a taken-on account accepts no entry dated on or before its cutover
   * date — the take-on position is what the partner signed and the auditor received. Reversals are
   * dated by their own reversal date and refused the same way. 409 {@code DATED_BEFORE_TAKE_ON}.
   */
  private static void requireAfterTakeOn(TrustTransaction row, LocalDate cutover) {
    if (cutover != null && !row.getTransactionDate().isAfter(cutover)) {
      throw new ResourceConflictException(
          "Entry dated before the take-on",
          "This account was taken on at "
              + TAKE_ON_DATE.format(cutover)
              + ". Entries on or before that date belong in the previous system's books.",
          Map.of("code", DATED_BEFORE_TAKE_ON));
    }
  }

  /** The original stays posted with its effects; it is only marked as reversed by the contra. */
  private void markReversed(TrustTransaction original, TrustTransaction contra) {
    if (original.getPostedAt() == null) {
      throw new IllegalStateException(
          "Reversing an unposted " + original.getStatus() + " row " + original.getId());
    }
    original.setReversedById(contra.getId());
    original.setStatus("REVERSED");
    transactionRepository.save(original);
  }

  private void markApproved(TrustTransaction pending, UUID approverId) {
    if (pending.getApprovedBy() == null) {
      pending.setApprovedBy(approverId);
      pending.setApprovedAt(clock.instant());
    }
    pending.setStatus("APPROVED");
  }

  private static void requireContraOf(TrustTransaction reversal, TrustTransaction original) {
    if (!"REVERSAL".equals(reversal.getTransactionType())
        || !original.getId().equals(reversal.getReversalOf())
        || reversal.getAmount().compareTo(original.getAmount()) != 0) {
      throw new IllegalStateException(
          "Row " + reversal.getId() + " is not the contra of " + original.getId());
    }
  }

  private static void requireAwaitingApproval(TrustTransaction pending, String operation) {
    if (!"AWAITING_APPROVAL".equals(pending.getStatus())) {
      throw new IllegalStateException(operation + " on a " + pending.getStatus() + " row");
    }
  }

  private static void require(boolean ok, TrustTransactionType type, String operation) {
    if (!ok) {
      throw new IllegalStateException(
          operation
              + " is not the posting path for "
              + type
              + " (approval "
              + type.approval()
              + ")");
    }
  }
}
