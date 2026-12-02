package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static org.assertj.core.api.Assertions.assertThat;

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
 * P-1 (a) (Phase 95 683B): what a firm-wide month allows — the one predicate the lock hook and the
 * all-accounts page share. Totals that do not tie with no late entry cannot be reached through the
 * product's APIs (each locked list balances), so the four outcomes and both sentences are pinned
 * here over hand-built assemblies; {@link FirmMonthlyListLockIntegrationTest} covers the others end
 * to end.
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

  @Test
  void aLateEntry_isLateEntry_evenWhenTheTotalsTie() {
    var list = list(true, "0.00", part(List.of()), part(List.of(lateEntry())));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.LATE_ENTRY);
    assertThat(FirmMonthlyListService.notStoredReason(list))
        .isEqualTo(
            "Not stored: an entry dated in or before this month was recorded after one of the"
                + " accounts was locked.");
  }

  @Test
  void aLateEntry_winsOverTotalsThatDoNotTie() {
    var list = list(true, "-600.00", part(List.of(lateEntry())));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.LATE_ENTRY);
  }

  @Test
  void totalsThatDoNotTie_withNoLateEntry_isNotTied() {
    var list = list(true, "0.01", part(List.of()));

    assertThat(FirmMonthlyListService.decide(list)).isEqualTo(Outcome.NOT_TIED);
    assertThat(FirmMonthlyListService.notStoredReason(list))
        .isEqualTo("Not stored: the accounts' locked lists do not add up to the trust money held.");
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
