package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger;

import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.exception.EntityNoun;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustSnapshotReads;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.ClientAccountBalanceRow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedgerQueryRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * What the firm holds in trust for one client, per account (Phase 95 681A, §20.3.4.1, ADR-406):
 * general plus section 86(4) invested, the invested money on the account it was placed from. The
 * totals are summed from the rows, which are read on one snapshot.
 */
@Service
public class ClientTrustBalancesService {

  private static final String MODULE_ID = "trust_accounting";

  private final TrustLedgerQueryRepository ledgerQueries;
  private final TrustAccountRepository trustAccountRepository;
  private final CustomerRepository customerRepository;
  private final OrgSettingsService orgSettingsService;
  private final VerticalModuleGuard moduleGuard;
  private final TrustSnapshotReads snapshotReads;

  public ClientTrustBalancesService(
      TrustLedgerQueryRepository ledgerQueries,
      TrustAccountRepository trustAccountRepository,
      CustomerRepository customerRepository,
      OrgSettingsService orgSettingsService,
      VerticalModuleGuard moduleGuard,
      TrustSnapshotReads snapshotReads) {
    this.ledgerQueries = ledgerQueries;
    this.trustAccountRepository = trustAccountRepository;
    this.customerRepository = customerRepository;
    this.orgSettingsService = orgSettingsService;
    this.moduleGuard = moduleGuard;
    this.snapshotReads = snapshotReads;
  }

  /** {@code asAt} is the date asked for: null = every posted row, as the ledger cards. */
  public record ClientTrustBalances(
      UUID clientId,
      LocalDate asAt,
      String currency,
      List<AccountBalance> accounts,
      BigDecimal generalTotal,
      BigDecimal investedTotal,
      BigDecimal totalHeld,
      int accountsHolding) {}

  public record AccountBalance(
      UUID trustAccountId,
      String accountName,
      String accountNumberLast4,
      TrustAccountType accountType,
      TrustAccountStatus status,
      boolean isPrimary,
      BigDecimal generalBalance,
      BigDecimal investedBalance,
      BigDecimal totalHeld,
      LocalDate lastTransactionDate) {}

  /** A row and what the inclusion rule needs besides it; not on the wire. */
  public record AccountActivity(AccountBalance balance, long activityCount) {

    /** The one inclusion rule (ADR-407): money held, or an entry since the date asked for. */
    public boolean included() {
      return balance.generalBalance().signum() != 0
          || balance.investedBalance().signum() != 0
          || activityCount > 0;
    }
  }

  /** The client's included accounts and their totals. No client visibility check (X1, XC-6). */
  public ClientTrustBalances forClient(UUID clientId, LocalDate asAt, LocalDate activitySince) {
    moduleGuard.requireModule(MODULE_ID);
    if (!customerRepository.existsById(clientId)) {
      throw new ResourceNotFoundException(EntityNoun.CLIENT, clientId);
    }
    var currency = orgSettingsService.getDefaultCurrency();
    var accounts =
        snapshotReads.read(() -> read(clientId, asAt, activitySince)).stream()
            .filter(AccountActivity::included)
            .map(AccountActivity::balance)
            .toList();
    var general = sum(accounts, AccountBalance::generalBalance);
    var invested = sum(accounts, AccountBalance::investedBalance);
    int holding = (int) accounts.stream().filter(a -> a.totalHeld().signum() != 0).count();
    return new ClientTrustBalances(
        clientId, asAt, currency, accounts, general, invested, general.add(invested), holding);
  }

  /**
   * Every account the client ever used, in the rows' order, included or not. Runs inside the
   * caller's {@link TrustSnapshotReads#read}.
   */
  public List<AccountActivity> read(UUID clientId, LocalDate asAt, LocalDate activitySince) {
    var rows = ledgerQueries.clientBalancesByAccount(clientId, asAt, activitySince);
    var accounts =
        trustAccountRepository
            .findAllById(rows.stream().map(ClientAccountBalanceRow::getTrustAccountId).toList())
            .stream()
            .collect(Collectors.toMap(TrustAccount::getId, Function.identity()));
    return rows.stream()
        .map(
            row ->
                new AccountActivity(
                    toBalance(row, accounts.get(row.getTrustAccountId())), row.getActivityCount()))
        .toList();
  }

  private static AccountBalance toBalance(ClientAccountBalanceRow row, TrustAccount account) {
    return new AccountBalance(
        account.getId(),
        account.getAccountName(),
        TrustAccountLabels.maskedLast4(account.getAccountNumber()),
        account.getAccountType(),
        account.getStatus(),
        account.isPrimary(),
        row.getGeneralBalance(),
        row.getInvestedBalance(),
        row.getGeneralBalance().add(row.getInvestedBalance()),
        row.getLastTransactionDate());
  }

  private static BigDecimal sum(
      List<AccountBalance> accounts, Function<AccountBalance, BigDecimal> amount) {
    return accounts.stream().map(amount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
