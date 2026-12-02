package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustSnapshotReads;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.FirmWideList;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.Totals;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

/**
 * The period end of "Trust creditors, all accounts" against a fixed "today" (683A review,
 * CodeRabbit): on the last day of a month that month end is today, not the future, so it is read;
 * the day before, it is in the future (400). A fixed clock pins "today"; {@link
 * FirmCreditorListIntegrationTest} covers the rules through the API.
 */
class FirmCreditorListPeriodUnitTest {

  private static final ZoneId ZONE = ZoneId.of("Africa/Johannesburg");
  private static final LocalDate NOVEMBER_END = LocalDate.of(2026, 11, 30);

  @Test
  void onAMonthEnd_thatMonthEndIsRead() {
    var response = service(NOVEMBER_END).get(NOVEMBER_END, Pageable.unpaged());

    assertThat(response.periodEnd()).isEqualTo(NOVEMBER_END);
  }

  @Test
  void theDayBefore_thatMonthEndIsInTheFuture() {
    var service = service(NOVEMBER_END.minusDays(1));

    assertThatThrownBy(() -> service.get(NOVEMBER_END, Pageable.unpaged()))
        .isInstanceOf(InvalidStateException.class)
        .satisfies(
            e ->
                assertThat(((InvalidStateException) e).getBody().getDetail())
                    .isEqualTo("The period end cannot be in the future"));
  }

  @Test
  void noPeriodEnd_onAMonthEnd_isStillTheMonthEndBefore() {
    var response = service(NOVEMBER_END).get(null, Pageable.unpaged());

    assertThat(response.periodEnd()).isEqualTo(LocalDate.of(2026, 10, 31));
  }

  @SuppressWarnings("unchecked")
  private static FirmCreditorListService service(LocalDate today) {
    var query = mock(ClientTrustBalancesQuery.class);
    when(query.assembleFirmWide(any()))
        .thenAnswer(
            invocation ->
                new FirmWideList(
                    invocation.getArgument(0),
                    List.of(),
                    Map.of(),
                    new Totals(
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        "Trust cash is not recorded in Kazi",
                        false,
                        null),
                    List.of()));
    var snapshotReads = mock(TrustSnapshotReads.class);
    when(snapshotReads.read(any()))
        .thenAnswer(invocation -> ((Supplier<Object>) invocation.getArgument(0)).get());
    return new FirmCreditorListService(
        query,
        mock(TrustAccountRepository.class),
        mock(VerticalModuleGuard.class),
        snapshotReads,
        mock(FirmMonthlyListService.class),
        Clock.fixed(today.atTime(12, 0).atZone(ZONE).toInstant(), ZONE));
  }
}
