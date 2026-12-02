package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorComparison;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorRow;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.web.PagedModel;

/**
 * One stored firm-wide monthly list (Phase 95 683B, §20.3.9.3, ADR-408): the frozen accounts, the
 * frozen comparison, one page of the frozen rows (the totals cover every row), who completed the
 * set and when ({@code lockedOn}: the SA date of {@code lockedAt}). Never a full account number
 * (HB-10).
 */
public record FirmMonthlyListResponse(
    UUID id,
    LocalDate periodEnd,
    List<FirmMonthlyListAccount> accounts,
    FirmCreditorComparison comparison,
    PagedModel<FirmCreditorRow> rows,
    UUID lockedBy,
    String lockedByName,
    Instant lockedAt,
    LocalDate lockedOn) {

  /**
   * A stored list without its accounts and rows: the list endpoint's items and the all-accounts
   * view's reference to the month's stored list.
   */
  public record FirmMonthlyListSummary(
      UUID id,
      LocalDate periodEnd,
      int accountCount,
      BigDecimal creditorTotal,
      UUID lockedBy,
      String lockedByName,
      Instant lockedAt,
      LocalDate lockedOn) {}
}
