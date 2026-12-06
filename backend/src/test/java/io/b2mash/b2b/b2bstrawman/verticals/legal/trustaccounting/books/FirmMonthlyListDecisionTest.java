package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static org.assertj.core.api.Assertions.assertThat;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListService.Outcome;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListService.AdjustmentEntry;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.AccountPart;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.FirmWideList;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.Totals;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedger;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Phase 95 683B, RG-b (P-1 reversed): what a firm-wide month allows — the one predicate the lock
 * hook and the all-accounts page share — and the stored list's position with its late entries
 * counted (the RG-b display rule: the timing sentence, or the shortfall warning on a deficit).
 * Totals that do not tie with no late entry, and a deficit with the late entries counted, cannot be
 * reached through the product's APIs (each locked list balances; each posting moves money and
 * creditors alike), so those outcomes and sentences are pinned here over hand-built data; {@link
 * FirmMonthlyListLockIntegrationTest} covers the others end to end.
 */
class FirmMonthlyListDecisionTest {

  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);

  @Test
  void notEveryAccountLocked_isNotAllLocked_andNoReason() {
    var list = list(false, "0.00", part(List.of()));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.NOT_ALL_LOCKED);
    assertThat(FirmMonthlyListService.notStoredReason(list)).isNull();
  }

  @Test
  void noAccountInScope_isNotAllLocked() {
    var list = list(false, "0.00");

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.NOT_ALL_LOCKED);
    assertThat(FirmMonthlyListService.notStoredReason(list)).isNull();
  }

  // RG-b (P-1 reversed): a late entry stores, so there is no "not stored" sentence for it

  @Test
  void aLateEntry_isStored_evenWhenTheTotalsTie_andNoReason() {
    var list = list(true, "0.00", part(List.of()), part(List.of(lateEntry())));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.STORE_WITH_LATE_ENTRIES);
    assertThat(FirmMonthlyListService.notStoredReason(list)).isNull();
  }

  @Test
  void aLateEntry_isStored_whenTheLockedTotalsDoNotTie_andNoReason() {
    var list = list(true, "-600.00", part(List.of(lateEntry())));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.STORE_WITH_LATE_ENTRIES);
    assertThat(FirmMonthlyListService.notStoredReason(list)).isNull();
  }

  @Test
  void aLateEntry_whileAnAccountIsNotLocked_isNotAllLocked() {
    var list = list(false, "-600.00", part(List.of(lateEntry())));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.NOT_ALL_LOCKED);
  }

  // --- RG-b display rule: the position with the stored late entries counted ---

  private static final UUID BANK = UUID.randomUUID();
  private static final UUID INVESTMENT = UUID.randomUUID();

  @Test
  void noLateEntry_noPosition() {
    assertThat(FirmMonthlyListService.withLateEntries(stored("0.00", List.of()))).isNull();
  }

  @Test
  void aSection86_3PlacementBetweenTheLocks_countsOnTheMoneyOnly_andTies_timing() {
    // A locked before the placement, I after: creditors 1000, bank 1000 + investment 600
    var stored =
        stored(
            "1000.00",
            "1000.00",
            "600.00",
            "-600.00",
            List.of(late(BANK, TrustLedger.INTER_ACCOUNT, "-600.00", "-600.00")));

    var position = FirmMonthlyListService.withLateEntries(stored);

    assertThat(position.comparison().creditorTotal()).isEqualByComparingTo("1000.00");
    assertThat(position.comparison().bankTotal()).isEqualByComparingTo("400.00");
    assertThat(position.comparison().investmentAccountTotal()).isEqualByComparingTo("600.00");
    assertThat(position.comparison().difference()).isEqualByComparingTo("0");
    assertThat(position.possibleShortfall()).isFalse();
    assertThat(position.note()).isEqualTo(FirmMonthlyListService.LATE_ENTRIES_TIMING);
  }

  @Test
  void aLateEntryOnAnInvestmentAccount_movesTheInvestmentTotal() {
    var stored =
        stored(
            "1000.00",
            "1000.00",
            "0.00",
            "0.00",
            List.of(late(INVESTMENT, TrustLedger.CLIENT_INVESTMENT, "75.00", "75.00")));

    var position = FirmMonthlyListService.withLateEntries(stored);

    assertThat(position.comparison().creditorTotal()).isEqualByComparingTo("1075.00");
    assertThat(position.comparison().bankTotal()).isEqualByComparingTo("1000.00");
    assertThat(position.comparison().investmentAccountTotal()).isEqualByComparingTo("75.00");
    assertThat(position.possibleShortfall()).isFalse();
  }

  @Test
  void aDeficitWithTheLateEntriesCounted_isAPossibleShortfall_theWarning() {
    // creditors 1000 + 200 = 1200 against money 950 + 200 = 1150: R50 short
    var stored =
        stored(
            "1000.00",
            "950.00",
            "0.00",
            "50.00",
            List.of(late(BANK, TrustLedger.CLIENT, "200.00", "200.00")));

    var position = FirmMonthlyListService.withLateEntries(stored);

    assertThat(position.comparison().difference()).isEqualByComparingTo("50.00");
    assertThat(position.possibleShortfall()).isTrue();
    assertThat(position.note())
        .isEqualTo(FirmMonthlyListService.LATE_ENTRIES_SHORTFALL)
        .contains("rule 54.14.10")
        .doesNotContain("not from a shortfall");
  }

  @Test
  void aSurplusWithTheLateEntriesCounted_isNoDeficit_butDoesNotAddUp_theSurplusSentence() {
    // rule 54.14.8 is one-way: money above the trust creditors is not a deficit — but it does not
    // tie either, so the timing sentence would be untrue (RG-d, from #1950 review A: three cases)
    var stored =
        stored(
            "1000.00",
            "1000.00",
            "0.00",
            "0.00",
            List.of(late(BANK, TrustLedger.INTER_ACCOUNT, "30.00", "30.00")));

    var position = FirmMonthlyListService.withLateEntries(stored);

    assertThat(position.comparison().difference()).isEqualByComparingTo("-30.00");
    assertThat(position.possibleShortfall()).isFalse();
    assertThat(position.note())
        .isEqualTo(
            "An entry dated in or before this month was recorded after an account's list was"
                + " locked. With those entries counted, the trust money held is more than the"
                + " trust creditors: the figures do not add up, but this is not a shortfall. Find"
                + " the cause of the difference. See 'Entered after a list was locked'.")
        .doesNotContain("comes from that timing");
  }

  @Test
  void theTimingSentence_onlyWhenThePositionWithTheLateEntriesCountedTies() {
    var stored =
        stored(
            "1000.00",
            "1000.00",
            "600.00",
            "-600.00",
            List.of(late(BANK, TrustLedger.INTER_ACCOUNT, "-600.00", "-600.00")));

    assertThat(FirmMonthlyListService.withLateEntries(stored).note())
        .isEqualTo(
            "An entry dated in or before this month was recorded after an account's list was"
                + " locked. The difference shown comes from that timing, not from a shortfall."
                + " See 'Entered after a list was locked'.");
  }

  private static TrustFirmMonthlyList stored(String difference, List<FirmMonthlyListLateEntry> e) {
    return stored("1000.00", "1000.00", "0.00", difference, e);
  }

  private static TrustFirmMonthlyList stored(
      String creditorTotal,
      String bankTotal,
      String investmentAccountTotal,
      String difference,
      List<FirmMonthlyListLateEntry> lateEntries) {
    return new TrustFirmMonthlyList(
        MARCH_END,
        List.of(
            account(BANK, TrustAccountType.GENERAL),
            account(INVESTMENT, TrustAccountType.INVESTMENT)),
        List.of(),
        new BigDecimal(creditorTotal),
        new BigDecimal(bankTotal),
        new BigDecimal(investmentAccountTotal),
        new BigDecimal(difference),
        lateEntries,
        UUID.randomUUID(),
        Instant.parse("2026-04-05T08:00:00Z"));
  }

  private static FirmMonthlyListAccount account(UUID id, TrustAccountType type) {
    return new FirmMonthlyListAccount(
        id,
        "Account",
        "1234",
        type,
        null,
        UUID.randomUUID(),
        "2026-04-01",
        BigDecimal.ZERO,
        BigDecimal.ZERO);
  }

  private static FirmMonthlyListLateEntry late(
      UUID account, TrustLedger ledger, String cashbookEffect, String ledgerEffect) {
    return new FirmMonthlyListLateEntry(
        account,
        "2026-03-31",
        UUID.randomUUID(),
        "2026-03-20",
        "2026-04-02T08:00:00Z",
        "Entry",
        null,
        "REF",
        new BigDecimal(cashbookEffect),
        ledger,
        new BigDecimal(ledgerEffect));
  }

  @Test
  void totalsThatDoNotTie_withNoLateEntry_isNotTied() {
    var list = list(true, "0.01", part(List.of()));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.NOT_TIED);
    assertThat(FirmMonthlyListService.notStoredReason(list))
        .isEqualTo(
            "No locked firm-wide list for this month. The accounts' locked lists do not add up to"
                + " the trust money held. Investigate now: a shortfall must be reported to the Legal"
                + " Practice Council (rule 54.14.10).");
  }

  @Test
  void tiedAndNoLateEntry_isStore_andNoReason() {
    var list = list(true, "0.00", part(List.of()), part(List.of()));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.STORE);
    // a month that would store but has no row (locked before 683B, P-12): no reason line
    assertThat(FirmMonthlyListService.notStoredReason(list)).isNull();
  }

  private static FirmWideList list(boolean fullyLocked, String difference, AccountPart... parts) {
    return new FirmWideList(
        MARCH_END,
        List.of(),
        Map.of(),
        new Totals(
            new BigDecimal("1000.00"),
            new BigDecimal("1000.00"),
            BigDecimal.ZERO,
            new BigDecimal(difference),
            "Trust cash is not recorded in Kazi",
            fullyLocked,
            null),
        List.of(parts));
  }

  private static AccountPart part(List<AdjustmentEntry> afterLock) {
    return new AccountPart(
        UUID.randomUUID(),
        "LOCKED",
        "Locked 1 April 2026",
        UUID.randomUUID(),
        LocalDate.of(2026, 4, 1),
        new BigDecimal("1000.00"),
        true,
        new BigDecimal("1000.00"),
        List.of(),
        afterLock);
  }

  private static AdjustmentEntry lateEntry() {
    return new AdjustmentEntry(
        UUID.randomUUID(),
        LocalDate.of(2026, 3, 20),
        Instant.parse("2026-04-02T08:00:00Z"),
        "DEPOSIT",
        "Deposit",
        TrustLedger.CLIENT,
        UUID.randomUUID(),
        "Late client",
        "REF-1",
        "Deposit",
        new BigDecimal("250.00"),
        new BigDecimal("250.00"));
  }
}
