package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.project.ProjectLifecycleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.FinalReconciliationWindow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerCardRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.OpeningAuthorities;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Phase 95 678A (task 678.7, P-8, FD-14): the refusal of a posting on a closed account, under the
 * posting lock — the title the operation already uses, for every transaction type (a new type fails
 * here until it is given one), detail "Trust account is closed"; an unknown status is no refusal.
 */
class ClosedAccountPostingTitlesTest {

  private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
  private static final UUID ACCOUNT = UUID.randomUUID();
  private static final UUID MEMBER = UUID.randomUUID();
  private static final String DETAIL = "Trust account is closed";
  private static final LocalDate CLOSED_ON = LocalDate.of(2026, 11, 15);
  private static final LocalDate LINE_DATE = LocalDate.of(2026, 11, 30);

  private static final Map<TrustTransactionType, String> TITLES =
      new EnumMap<>(
          Map.ofEntries(
              Map.entry(TrustTransactionType.DEPOSIT, "Cannot record deposit"),
              Map.entry(TrustTransactionType.TRANSFER_OUT, "Cannot record transfer"),
              Map.entry(TrustTransactionType.TRANSFER_IN, "Cannot record transfer"),
              Map.entry(TrustTransactionType.PAYMENT, "Cannot approve transaction"),
              Map.entry(TrustTransactionType.FEE_TRANSFER, "Cannot approve transaction"),
              Map.entry(TrustTransactionType.REFUND, "Cannot approve transaction"),
              Map.entry(TrustTransactionType.UNIDENT_ALLOC_OUT, "Cannot approve transaction"),
              Map.entry(TrustTransactionType.UNIDENT_FUND_PAY, "Cannot approve transaction"),
              Map.entry(TrustTransactionType.INV_PLACE, "Cannot approve transaction"),
              Map.entry(TrustTransactionType.FIRM_INV_PLACE, "Cannot approve transaction"),
              Map.entry(TrustTransactionType.REVERSAL, "Cannot reverse transaction"),
              Map.entry(TrustTransactionType.FUND_INTEREST, "Cannot record statement line"),
              Map.entry(TrustTransactionType.FUND_SWEEP, "Cannot record statement line"),
              Map.entry(TrustTransactionType.BANK_CHARGE, "Cannot record statement line"),
              Map.entry(TrustTransactionType.CHARGE_REFUND, "Cannot record statement line"),
              Map.entry(TrustTransactionType.UNIDENTIFIED_DEPOSIT, "Cannot record statement line"),
              Map.entry(TrustTransactionType.UNIDENT_ALLOC_IN, "Cannot allocate deposit"),
              Map.entry(TrustTransactionType.INV_RECEIVE, "Cannot place investment"),
              Map.entry(TrustTransactionType.FIRM_INV_RECEIVE, "Cannot place investment"),
              Map.entry(TrustTransactionType.INV_WITHDRAW, "Cannot withdraw investment"),
              Map.entry(TrustTransactionType.INV_RETURN, "Cannot withdraw investment"),
              Map.entry(TrustTransactionType.FIRM_INV_WITHDRAW, "Cannot withdraw investment"),
              Map.entry(TrustTransactionType.FIRM_INV_RETURN, "Cannot withdraw investment"),
              Map.entry(TrustTransactionType.INV_INTEREST, "Cannot record investment interest"),
              Map.entry(TrustTransactionType.FUND_INV_SHARE, "Cannot record investment interest")));

  private TrustTransactionRepository repository;
  private TrustAccountRepository accounts;
  private FinalReconciliationWindow window;
  private TrustPostingService service;

  @BeforeEach
  void setUp() {
    repository = mock(TrustTransactionRepository.class);
    when(repository.save(any(TrustTransaction.class))).thenAnswer(i -> i.getArgument(0));
    accounts = mock(TrustAccountRepository.class);
    when(accounts.findTakeOnCutoverDate(ACCOUNT)).thenReturn(Optional.empty());
    when(accounts.findStatus(ACCOUNT)).thenReturn(Optional.of(TrustAccountStatus.CLOSED));
    when(accounts.findClosedDate(ACCOUNT)).thenReturn(Optional.of(CLOSED_ON));
    window = mock(FinalReconciliationWindow.class);
    service =
        new TrustPostingService(
            repository,
            mock(ClientLedgerCardRepository.class),
            accounts,
            mock(ProjectLifecycleGuard.class),
            window,
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  // --- RG-a2: a bank line from the statement, inside the final-reconciliation window ---------

  /** The four bank-line types a closed account still records from its statement. */
  @Test
  void theTypesRecordableAfterClose_areTheFourBankLinesOnTheFundLedger() {
    assertThat(
            EnumSet.allOf(TrustTransactionType.class).stream()
                .filter(TrustTransactionType::recordableAfterClose))
        .containsExactlyInAnyOrder(
            TrustTransactionType.FUND_INTEREST,
            TrustTransactionType.FUND_SWEEP,
            TrustTransactionType.BANK_CHARGE,
            TrustTransactionType.CHARGE_REFUND);
  }

  /** Such a line posts on a closed account; the window is asked with the committed values. */
  @ParameterizedTest
  @MethodSource("recordableAfterClose")
  void aBankLine_onAClosedAccount_postsWhenTheWindowAllowsIt(TrustTransactionType type) {
    var row = service.recordBankLine(draft(type, "RECORDED"));
    assertThat(row.getPostedAt()).isEqualTo(NOW);
    verify(window).requireBankLineAllowed(ACCOUNT, CLOSED_ON, null, LINE_DATE);
  }

  /** The window's refusal (a line outside it) comes through and nothing is saved. */
  @Test
  void aBankLineOutsideTheWindow_isRefusedInTheWindowsWords() {
    doThrow(new InvalidStateException("Account closed", "outside"))
        .when(window)
        .requireBankLineAllowed(ACCOUNT, CLOSED_ON, null, LINE_DATE);
    assertThatThrownBy(
            () -> service.recordBankLine(draft(TrustTransactionType.BANK_CHARGE, "RECORDED")))
        .isInstanceOfSatisfying(
            InvalidStateException.class,
            e -> assertThat(e.getBody().getTitle()).isEqualTo("Account closed"));
    verify(repository, never()).save(any(TrustTransaction.class));
  }

  /** Any other type through the bank-line path, and a bank-line type through record: refused. */
  @Test
  void everyOtherPosting_onAClosedAccount_isStillRefused() {
    assertRefused(
        () -> service.recordBankLine(draft(TrustTransactionType.UNIDENTIFIED_DEPOSIT, "RECORDED")),
        "Cannot record statement line");
    assertRefused(
        () -> service.recordBankLine(draft(TrustTransactionType.DEPOSIT, "RECORDED")),
        "Cannot record deposit");
    assertRefused(
        () -> service.record(draft(TrustTransactionType.BANK_CHARGE, "RECORDED")),
        "Cannot record statement line");
    verify(window, never()).requireBankLineAllowed(any(), any(), any(), any());
  }

  /** The contra of a bank line on unmatch posts on a closed account, inside the window. */
  @Test
  void anUnmatchContraOfABankLine_posts() {
    var charge = posted(TrustTransactionType.BANK_CHARGE);
    var contra = service.postUnmatchReversal(draft(TrustTransactionType.REVERSAL, null), charge);
    assertThat(contra.getPostedAt()).isEqualTo(NOW);
    verify(window).requireBankLineAllowed(ACCOUNT, CLOSED_ON, null, LINE_DATE);
  }

  /** Any other unmatch contra, and a bank line's contra on the generic path: refused. */
  @Test
  void everyOtherContra_onAClosedAccount_isStillRefused() {
    var payment = posted(TrustTransactionType.PAYMENT);
    assertRefused(
        () -> service.postUnmatchReversal(draft(TrustTransactionType.REVERSAL, null), payment),
        "Cannot reverse transaction");
    var otherCharge = posted(TrustTransactionType.BANK_CHARGE);
    assertRefused(
        () -> service.postReversal(draft(TrustTransactionType.REVERSAL, null), otherCharge),
        "Cannot reverse transaction");
    verify(window, never()).requireBankLineAllowed(any(), any(), any(), any());
  }

  static Stream<TrustTransactionType> recordableAfterClose() {
    return Stream.of(TrustTransactionType.values())
        .filter(TrustTransactionType::recordableAfterClose);
  }

  @Test
  void everyTypeHasATitle_orIsATakeOnTypeWithNone() {
    Set<TrustTransactionType> takeOn = EnumSet.noneOf(TrustTransactionType.class);
    for (var type : TrustTransactionType.values()) {
      if (type.recordedOnlyAtTakeOn()) {
        takeOn.add(type);
        assertThatThrownBy(() -> TrustPostingService.closedAccountTitle(type, false))
            .isInstanceOf(IllegalStateException.class);
      } else {
        assertThat(TrustPostingService.closedAccountTitle(type, false))
            .as("%s", type)
            .isEqualTo(TITLES.get(type))
            .isNotNull();
      }
    }
    var covered = EnumSet.copyOf(TITLES.keySet());
    covered.addAll(takeOn);
    assertThat(covered).containsExactlyInAnyOrder(TrustTransactionType.values());
    assertThat(TrustPostingService.closedAccountTitle(TrustTransactionType.REVERSAL, true))
        .isEqualTo("Cannot approve transaction");
  }

  /** Every type posted when recorded, through {@code record}. */
  @ParameterizedTest
  @MethodSource("postedWhenRecorded")
  void aTypePostedWhenRecorded_isRefusedOnAClosedAccount(TrustTransactionType type) {
    assertRefused(() -> service.record(draft(type, "RECORDED")), TITLES.get(type));
  }

  /** Every type posted on its approval, through {@code postOnApproval}. */
  @ParameterizedTest
  @MethodSource("postedOnApproval")
  void aTypePostedOnApproval_isRefusedOnAClosedAccount(TrustTransactionType type) {
    assertRefused(
        () -> service.postOnApproval(draft(type, "AWAITING_APPROVAL"), MEMBER), TITLES.get(type));
  }

  static Stream<TrustTransactionType> postedWhenRecorded() {
    return TITLES.keySet().stream()
        .filter(type -> type.approval() == TrustTransactionType.Approval.NONE);
  }

  static Stream<TrustTransactionType> postedOnApproval() {
    return TITLES.keySet().stream()
        .filter(type -> type.approval() == TrustTransactionType.Approval.REQUIRED);
  }

  /** A contra posted at once, and one posted by its approval. */
  @Test
  void aReversal_isRefusedInTheWordsOfItsOwnOperation() {
    var payment = posted(TrustTransactionType.PAYMENT);
    assertRefused(
        () -> service.postReversal(draft(TrustTransactionType.REVERSAL, "RECORDED"), payment),
        "Cannot reverse transaction");

    var deposit = posted(TrustTransactionType.DEPOSIT);
    var contra = draft(TrustTransactionType.REVERSAL, "AWAITING_APPROVAL");
    contra.setReversalOf(deposit.getId());
    contra.copyLedgerTargetFrom(deposit);
    assertRefused(
        () -> service.postReversalOnApproval(contra, deposit, MEMBER),
        "Cannot approve transaction");
  }

  /**
   * A take-on refuses a closed account long before (ACCOUNT_CLOSED): this one is a broken caller.
   */
  @Test
  void anOpeningEntry_onAClosedAccount_isAnIllegalState() {
    var batch = UUID.randomUUID();
    var cutover = LocalDate.of(2026, 10, 31);
    var draft =
        new TrustTransaction(
            ACCOUNT,
            "TAKEON_CLIENT",
            new BigDecimal("100.00"),
            UUID.randomUUID(),
            UUID.randomUUID(),
            null,
            "CAP-2",
            "Opening",
            cutover,
            null,
            MEMBER);
    draft.setTakeOnBatchId(batch);
    assertThatThrownBy(
            () -> service.recordOpening(draft, OpeningAuthorities.of(batch, cutover, MEMBER, NOW)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("recordOpening: trust account " + ACCOUNT + " is closed");
    verify(repository, never()).save(any(TrustTransaction.class));
  }

  @Test
  void theStatusIsReadAfterThePostingLock() {
    assertThatThrownBy(() -> service.record(draft(TrustTransactionType.DEPOSIT, "RECORDED")))
        .isInstanceOf(InvalidStateException.class);
    var order = inOrder(accounts);
    order.verify(accounts).findByIdForShare(ACCOUNT);
    order.verify(accounts).findStatus(ACCOUNT);
  }

  @Test
  void anOpenOrUnknownStatus_isNotRefused() {
    for (var status :
        List.of(Optional.of(TrustAccountStatus.ACTIVE), Optional.<TrustAccountStatus>empty())) {
      when(accounts.findStatus(ACCOUNT)).thenReturn(status);
      var row = service.record(draft(TrustTransactionType.DEPOSIT, "RECORDED"));
      assertThat(row.getPostedAt()).isEqualTo(NOW);
    }
  }

  private void assertRefused(Runnable posting, String title) {
    assertThatThrownBy(posting::run)
        .isInstanceOfSatisfying(
            InvalidStateException.class,
            e -> {
              assertThat(e.getBody().getStatus()).isEqualTo(400);
              assertThat(e.getBody().getTitle()).isEqualTo(title);
              assertThat(e.getBody().getDetail()).isEqualTo(DETAIL);
            });
    verify(repository, never()).save(any(TrustTransaction.class));
  }

  /** A row of {@code type} posted while the account was open (with an id, as the contra needs). */
  private static TrustTransaction posted(TrustTransactionType type) {
    var row = draft(type, "RECORDED");
    ReflectionTestUtils.setField(row, "id", UUID.randomUUID());
    row.applyPosting(type.effectFor(row.getAmount()), NOW);
    return row;
  }

  private static TrustTransaction draft(TrustTransactionType type, String status) {
    return new TrustTransaction(
        ACCOUNT,
        type.name(),
        new BigDecimal("100.00"),
        UUID.randomUUID(),
        UUID.randomUUID(),
        null,
        "CAP-1",
        "Closed account",
        LINE_DATE,
        status,
        MEMBER);
  }
}
