package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorComparison;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.AccountPart;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.Totals;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;

/**
 * The firm-wide creditor list's shared mapping and paging (Phase 95 683A/683B): used by the live
 * view ({@link FirmCreditorListService}) and the stored list ({@link FirmMonthlyListService}) so
 * live and frozen rows, the account order, the comparison and the paging are one implementation,
 * and neither service calls into the other for them. Stateless: the account order reads through the
 * repository it is handed. The only {@code report} use is the {@link
 * ClientTrustBalancesQuery#assembleFirmWide} surface's public records and constants (D-211, D-222).
 */
final class FirmCreditorRows {

  /** Rows per page when none is asked for (683A; 683B's stored list too). */
  static final int DEFAULT_PAGE_SIZE = 50;

  /** The most rows on one page. */
  static final int MAX_PAGE_SIZE = 200;

  private FirmCreditorRows() {}

  /** The requested page of rows: default 50, at most 200. */
  static PageRequest pageOf(Pageable pageable) {
    int number = pageable.isPaged() ? pageable.getPageNumber() : 0;
    int size =
        pageable.isPaged()
            ? Math.max(1, Math.min(MAX_PAGE_SIZE, pageable.getPageSize()))
            : DEFAULT_PAGE_SIZE;
    return PageRequest.of(number, size);
  }

  /** One page of {@code all}; {@code totalElements} counts every element. */
  static <T> PagedModel<T> page(List<T> all, PageRequest page) {
    return page(all, page, Function.identity());
  }

  /**
   * One page of {@code all}, mapping only the page's elements; {@code totalElements} counts every
   * element.
   */
  static <S, T> PagedModel<T> page(
      List<S> all, PageRequest page, Function<? super S, ? extends T> map) {
    int from = (int) Math.min(page.getOffset(), all.size());
    int to = (int) Math.min(page.getOffset() + page.getPageSize(), all.size());
    List<T> content = all.subList(from, to).stream().<T>map(map).toList();
    return new PagedModel<>(new PageImpl<>(content, page, all.size()));
  }

  /**
   * The in-scope accounts (the parts' ids) in the product account order (§20.3.1.7, D-3, D-216),
   * each mapped with its part.
   */
  static <T> List<T> inProductOrder(
      TrustAccountRepository trustAccountRepository,
      List<AccountPart> parts,
      BiFunction<TrustAccount, AccountPart, T> map) {
    Map<UUID, AccountPart> byId =
        parts.stream().collect(Collectors.toMap(AccountPart::trustAccountId, Function.identity()));
    return trustAccountRepository.findAllOrdered(true).stream()
        .filter(a -> byId.containsKey(a.getId()))
        .map(a -> map.apply(a, byId.get(a.getId())))
        .toList();
  }

  /** The live comparison (X3), from the firm-wide assembly's totals. */
  static FirmCreditorComparison comparison(Totals totals) {
    return new FirmCreditorComparison(
        totals.creditorTotal(),
        totals.bankTotal(),
        totals.investmentAccountTotal(),
        totals.difference(),
        totals.trustCashNote());
  }

  /** A stored list's comparison (X3), from its frozen totals. */
  static FirmCreditorComparison comparison(TrustFirmMonthlyList stored) {
    return new FirmCreditorComparison(
        stored.getCreditorTotal(),
        stored.getBankTotal(),
        stored.getInvestmentAccountTotal(),
        stored.getDifference(),
        ClientTrustBalancesQuery.TRUST_CASH_NOTE);
  }

  /** The row mapper for one assembly: {@link #row} with that assembly's {@link #accountCounts}. */
  static Function<Map<String, Object>, FirmCreditorRow> rowMapper(List<AccountPart> parts) {
    var accountCounts = accountCounts(parts);
    return r -> row(r, accountCounts);
  }

  /**
   * Per client, the number of in-scope accounts with a line for them (general or invested), counted
   * once per account: one pass over the lines.
   */
  static Map<UUID, Integer> accountCounts(List<AccountPart> parts) {
    var counts = new HashMap<UUID, Integer>();
    for (var part : parts) {
      part.lines().stream()
          .filter(
              l ->
                  l.clientId() != null
                      && (l.kind() == CreditorLine.Kind.CLIENT
                          || l.kind() == CreditorLine.Kind.CLIENT_INVESTMENT))
          .map(CreditorLine::clientId)
          .distinct()
          .forEach(clientId -> counts.merge(clientId, 1, Integer::sum));
    }
    return counts;
  }

  /**
   * A report row as a typed row. A person's {@code accountCount} is the number of accounts with a
   * line for them (general or invested); every other row is one account's line.
   */
  static FirmCreditorRow row(Map<String, Object> r, Map<UUID, Integer> accountCounts) {
    var kind = CreditorLine.Kind.valueOf((String) r.get(ClientTrustBalancesQuery.KIND));
    var clientId = (UUID) r.get(ClientTrustBalancesQuery.CUSTOMER_ID);
    int accountCount =
        kind == CreditorLine.Kind.CLIENT && clientId != null
            ? accountCounts.getOrDefault(clientId, 1)
            : 1;
    return new FirmCreditorRow(
        kind,
        (String) r.get(ClientTrustBalancesQuery.CLIENT_NAME),
        clientId,
        (UUID) r.get(ClientTrustBalancesQuery.TRUST_ACCOUNT_ID),
        accountCount,
        (BigDecimal) r.get(ClientTrustBalancesQuery.GENERAL_BALANCE),
        (BigDecimal) r.get(ClientTrustBalancesQuery.INVESTED_BALANCE),
        (BigDecimal) r.get(ClientTrustBalancesQuery.BALANCE),
        (String) r.get(ClientTrustBalancesQuery.RECEIVED_DATE),
        (String) r.get(ClientTrustBalancesQuery.BANK_DESCRIPTION),
        (String) r.get(ClientTrustBalancesQuery.SOURCE));
  }
}
