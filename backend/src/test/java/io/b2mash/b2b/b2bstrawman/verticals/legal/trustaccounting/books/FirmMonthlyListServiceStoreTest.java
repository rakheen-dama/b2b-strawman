package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.testutil.TestIds;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListService.AdjustmentEntry;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.AccountPart;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.FirmWideList;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.Totals;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedger;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * RG-b: the lock hook's store path over a hand-built assembly — the cases the product's APIs cannot
 * reach. With every account locked and a late entry, the list is stored whatever the locked lists'
 * difference, the late entries frozen with it (each naming its list's period end), and the stored
 * row's position with them counted is the shortfall warning when it is a deficit. Totals that do
 * not tie with no late entry store nothing (unchanged). Collaborators are mocks; the database shape
 * is pinned by {@code TrustFirmMonthlyListLateEntriesMigrationTest}.
 */
class FirmMonthlyListServiceStoreTest {

  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);
  private static final UUID ACCOUNT = UUID.randomUUID();
  private static final UUID LIST = UUID.randomUUID();

  private TrustFirmMonthlyListRepository repository;
  private ClientTrustBalancesQuery query;
  private AuditService auditService;
  private FirmMonthlyListService service;

  @BeforeEach
  void setUp() {
    repository = mock(TrustFirmMonthlyListRepository.class);
    var monthlyLists = mock(TrustMonthlyListRepository.class);
    var accounts = mock(TrustAccountRepository.class);
    query = mock(ClientTrustBalancesQuery.class);
    auditService = mock(AuditService.class);

    var account = mock(TrustAccount.class);
    when(account.getId()).thenReturn(ACCOUNT);
    when(account.getStatus()).thenReturn(TrustAccountStatus.ACTIVE);
    when(account.getAccountName()).thenReturn("Account A");
    when(account.getAccountNumber()).thenReturn("62000004821");
    when(account.getAccountType()).thenReturn(TrustAccountType.GENERAL);
    var locked = mock(TrustMonthlyList.class);
    when(locked.getPeriodEnd()).thenReturn(MARCH_END);

    when(repository.existsByPeriodEnd(MARCH_END)).thenReturn(false);
    when(accounts.findInScopeForMonth(MARCH_END)).thenReturn(List.of(account));
    when(accounts.findAllOrdered(true)).thenReturn(List.of(account));
    when(monthlyLists.findByTrustAccountIdAndPeriodEnd(ACCOUNT, MARCH_END))
        .thenReturn(Optional.of(locked));
    when(monthlyLists.findById(LIST)).thenReturn(Optional.of(locked));
    when(repository.saveAndFlush(any()))
        .thenAnswer(i -> TestIds.withId(i.getArgument(0), UUID.randomUUID()));

    service =
        new FirmMonthlyListService(
            repository,
            monthlyLists,
            accounts,
            query,
            mock(MemberNameResolver.class),
            auditService,
            mock(VerticalModuleGuard.class),
            Clock.fixed(Instant.parse("2026-04-05T08:00:00Z"), ZoneId.of("Africa/Johannesburg")));
  }

  @Test
  void aLateEntryLeavingADeficit_isStored_withTheEntry_andTheShortfallWarning() {
    // locked: creditors 1000 against money 950 (R50 out); the late deposit moves both by 200
    when(query.assembleFirmWide(MARCH_END))
        .thenReturn(firmWide("1000.00", "950.00", List.of(lateDeposit("200.00"))));

    service.lockIfComplete(MARCH_END, UUID.randomUUID());

    var saved = ArgumentCaptor.forClass(TrustFirmMonthlyList.class);
    verify(repository).saveAndFlush(saved.capture());
    var row = saved.getValue();
    assertThat(row.getDifference()).isEqualByComparingTo("50.00");
    assertThat(row.getLateEntries())
        .singleElement()
        .satisfies(
            e -> {
              assertThat(e.trustAccountId()).isEqualTo(ACCOUNT);
              assertThat(e.periodEnd()).isEqualTo("2026-03-31");
              assertThat(e.transactionDate()).isEqualTo("2026-03-20");
              assertThat(e.postedAt()).isEqualTo("2026-04-02T08:00:00Z");
              assertThat(e.ledger()).isEqualTo(TrustLedger.CLIENT);
              assertThat(e.cashbookEffect()).isEqualByComparingTo("200.00");
            });
    var position = FirmMonthlyListService.withLateEntries(row);
    assertThat(position.comparison().creditorTotal()).isEqualByComparingTo("1200.00");
    assertThat(position.comparison().bankTotal()).isEqualByComparingTo("1150.00");
    assertThat(position.possibleShortfall()).isTrue();
    assertThat(position.note()).isEqualTo(FirmMonthlyListService.LATE_ENTRIES_SHORTFALL);
    verify(auditService).log(any());
  }

  @Test
  void totalsThatDoNotTie_withNoLateEntry_storeNothing() {
    when(query.assembleFirmWide(MARCH_END)).thenReturn(firmWide("1000.00", "950.00", List.of()));

    service.lockIfComplete(MARCH_END, UUID.randomUUID());

    verify(repository, never()).saveAndFlush(any());
    verify(auditService, never()).log(any());
  }

  private static FirmWideList firmWide(
      String creditorTotal, String moneySide, List<AdjustmentEntry> afterLock) {
    var creditors = new BigDecimal(creditorTotal);
    var money = new BigDecimal(moneySide);
    return new FirmWideList(
        MARCH_END,
        List.of(),
        Map.of(),
        new Totals(
            creditors,
            money,
            BigDecimal.ZERO,
            creditors.subtract(money),
            ClientTrustBalancesQuery.TRUST_CASH_NOTE,
            true,
            null),
        List.of(
            new AccountPart(
                ACCOUNT,
                "LOCKED",
                "Locked 1 April 2026",
                LIST,
                LocalDate.of(2026, 4, 1),
                money,
                true,
                creditors,
                List.of(),
                afterLock)));
  }

  private static AdjustmentEntry lateDeposit(String amount) {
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
        new BigDecimal(amount),
        new BigDecimal(amount));
  }
}
