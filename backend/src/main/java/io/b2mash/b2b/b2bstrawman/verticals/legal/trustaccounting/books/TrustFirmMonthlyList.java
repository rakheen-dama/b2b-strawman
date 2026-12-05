package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * The firm-wide Rule 54.15 list of trust creditors at one month end, frozen (Phase 95 683B,
 * §20.2.3, §20.3.9.3, ADR-408, L-1): the in-scope accounts as frozen ({@link #getAccounts()}), the
 * report's firm-wide rows ({@link #getLines()}: one row per person — general and invested over
 * every account — the Fund line per account, each unidentified deposit; section 86(3) lines are
 * left out, they net to nil), the creditor total, the banking and investment accounts' money sides,
 * the difference, the late entries ({@link #getLateEntries()}), who completed the set and when.
 *
 * <p>Written once by {@link FirmMonthlyListService}, from locked lists only, in the completion that
 * locks the last in-scope account. RG-b (founder 2026-12-05, P-1 reversed; supersedes P-1 (a)): it
 * is stored also when entries were recorded between the accounts' locks — those entries are frozen
 * with it and the locked lists' difference may then be non-zero; totals that do not tie with no
 * late entry are still never stored (V42's CHECK is the backstop). Never updated or deleted, like
 * {@link TrustMonthlyList}.
 */
@Entity
@Immutable
@Table(name = "trust_firm_monthly_lists")
public class TrustFirmMonthlyList {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  /** The last day of a calendar month; one list per month end (UNIQUE). */
  @Column(name = "period_end", nullable = false, updatable = false)
  private LocalDate periodEnd;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "accounts", nullable = false, columnDefinition = "jsonb", updatable = false)
  private List<FirmMonthlyListAccount> accounts = new ArrayList<>();

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "lines", nullable = false, columnDefinition = "jsonb", updatable = false)
  private List<FirmCreditorRow> lines = new ArrayList<>();

  @Column(name = "creditor_total", nullable = false, precision = 15, scale = 2, updatable = false)
  private BigDecimal creditorTotal;

  /** The banking accounts' money sides (adjusted bank balances as locked). */
  @Column(name = "bank_total", nullable = false, precision = 15, scale = 2, updatable = false)
  private BigDecimal bankTotal;

  /** The investment accounts' money sides. */
  @Column(
      name = "investment_account_total",
      nullable = false,
      precision = 15,
      scale = 2,
      updatable = false)
  private BigDecimal investmentAccountTotal;

  /**
   * The locked lists' creditor total less their money sides: zero unless late entries were stored
   * with the list (RG-b; CHECK in V42, a backstop).
   */
  @Column(name = "difference", nullable = false, precision = 15, scale = 2, updatable = false)
  private BigDecimal difference;

  /**
   * The entries recorded after an in-scope account's list was locked and dated on or before that
   * list's period end, as they stood when this list was stored (RG-b); empty for most months.
   */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "late_entries", nullable = false, columnDefinition = "jsonb", updatable = false)
  private List<FirmMonthlyListLateEntry> lateEntries = new ArrayList<>();

  /** The member whose reconciliation completed the set. */
  @Column(name = "locked_by", nullable = false, updatable = false)
  private UUID lockedBy;

  @Column(name = "locked_at", nullable = false, updatable = false)
  private Instant lockedAt;

  protected TrustFirmMonthlyList() {}

  public TrustFirmMonthlyList(
      LocalDate periodEnd,
      List<FirmMonthlyListAccount> accounts,
      List<FirmCreditorRow> lines,
      BigDecimal creditorTotal,
      BigDecimal bankTotal,
      BigDecimal investmentAccountTotal,
      BigDecimal difference,
      List<FirmMonthlyListLateEntry> lateEntries,
      UUID lockedBy,
      Instant lockedAt) {
    this.periodEnd = periodEnd;
    this.accounts = new ArrayList<>(accounts);
    this.lines = new ArrayList<>(lines);
    this.creditorTotal = creditorTotal;
    this.bankTotal = bankTotal;
    this.investmentAccountTotal = investmentAccountTotal;
    this.difference = difference;
    this.lateEntries = new ArrayList<>(lateEntries);
    this.lockedBy = lockedBy;
    this.lockedAt = lockedAt;
  }

  public UUID getId() {
    return id;
  }

  public LocalDate getPeriodEnd() {
    return periodEnd;
  }

  public List<FirmMonthlyListAccount> getAccounts() {
    return List.copyOf(accounts);
  }

  public List<FirmCreditorRow> getLines() {
    return List.copyOf(lines);
  }

  public BigDecimal getCreditorTotal() {
    return creditorTotal;
  }

  public BigDecimal getBankTotal() {
    return bankTotal;
  }

  public BigDecimal getInvestmentAccountTotal() {
    return investmentAccountTotal;
  }

  public BigDecimal getDifference() {
    return difference;
  }

  public List<FirmMonthlyListLateEntry> getLateEntries() {
    return lateEntries == null ? List.of() : List.copyOf(lateEntries);
  }

  public UUID getLockedBy() {
    return lockedBy;
  }

  public Instant getLockedAt() {
    return lockedAt;
  }
}
