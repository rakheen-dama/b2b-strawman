package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * The trust banking accounts a firm-wide report covers for a period (Phase 95 682A, §20.3.10): the
 * "All banking accounts" Receipts &amp; Payments and the firm-level Section 35 data pack. A banking
 * account (GENERAL, SECTION_86 — never an investment account) is in scope when it is ACTIVE, or was
 * closed on or after the period's first day, or has a posted row dated in the period — so money in
 * the period is never dropped. Order: the product's one account order ({@link
 * TrustAccountRepository#findAllOrdered}, D-3) — ACTIVE before closed, the primary first, then the
 * opened date and the id.
 */
@Component
class TrustReportAccounts {

  private final TrustAccountRepository trustAccountRepository;
  private final TrustReportQueryRepository reportQueries;

  TrustReportAccounts(
      TrustAccountRepository trustAccountRepository, TrustReportQueryRepository reportQueries) {
    this.trustAccountRepository = trustAccountRepository;
    this.reportQueries = reportQueries;
  }

  /** The banking accounts in use in {@code from} to {@code to}, in the account order. */
  List<TrustAccount> bankingAccountsInUse(LocalDate from, LocalDate to) {
    var withPostings = new HashSet<>(reportQueries.accountsWithPostingsBetween(from, to));
    return trustAccountRepository.findAllOrdered(true).stream()
        .filter(TrustAccount::isBanking)
        .filter(
            a ->
                a.getStatus() == TrustAccountStatus.ACTIVE
                    || (a.getClosedDate() != null && !a.getClosedDate().isBefore(from))
                    || withPostings.contains(a.getId()))
        .toList();
  }
}
