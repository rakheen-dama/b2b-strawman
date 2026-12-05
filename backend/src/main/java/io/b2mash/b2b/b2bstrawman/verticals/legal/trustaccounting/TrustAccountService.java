package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static io.b2mash.b2b.b2bstrawman.exception.ConstraintViolations.violates;

import io.b2mash.b2b.b2bstrawman.audit.AuditEventBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.customer.Customer;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceConflictException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.member.ProjectAccessService;
import io.b2mash.b2b.b2bstrawman.multitenancy.ActorContext;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard.CloseBlocker;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard.CloseCheck;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard.ClosePromotion;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard.CloseSuccessor;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.IntegrityMessages;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListRepository.LockedThroughRow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.creditor.TrustCreditorLedgerService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.dto.MatterTrustBalanceResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.dto.MatterTrustBalanceResponse.MatterAccountBalance;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.MatterAccountBalanceRow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedgerQueryRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionRepository;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TrustAccountService {

  private static final String MODULE_ID = "trust_accounting";

  /** V40 (ADR-404): at most one primary; with its CHECK, at most one ACTIVE banking primary. */
  private static final String ONE_PRIMARY = "uq_trust_accounts_one_primary";

  private static final String UPDATE_REFUSED = "Cannot update trust account";

  /** SQL's {@code is_primary DESC, opened_date, id}; as text, since UUID compares signed. */
  private static final Comparator<TrustAccount> ACCOUNT_ORDER =
      Comparator.comparing(TrustAccount::isPrimary)
          .reversed()
          .thenComparing(TrustAccount::getOpenedDate)
          .thenComparing(account -> account.getId().toString());

  private final TrustAccountRepository trustAccountRepository;
  private final VerticalModuleGuard moduleGuard;
  private final AuditService auditService;
  private final Clock clock;
  private final ProjectAccessService projectAccessService;
  private final TrustLedgerQueryRepository ledgerQueries;
  private final OrgSettingsService orgSettingsService;
  private final TrustCreditorLedgerService creditorLedgerService;
  private final TrustInvestmentRepository investmentRepository;
  private final TrustMonthlyListRepository monthlyListRepository;
  private final TrustTransactionRepository transactionRepository;
  private final TrustPrimaryLock primaryLock;
  private final TrustAccountDefaults accountDefaults;
  private final TrustAccountCloseGuard closeGuard;
  private final TrustSnapshotReads snapshotReads;
  private final CustomerRepository customerRepository;

  public TrustAccountService(
      TrustAccountRepository trustAccountRepository,
      VerticalModuleGuard moduleGuard,
      AuditService auditService,
      Clock clock,
      ProjectAccessService projectAccessService,
      TrustLedgerQueryRepository ledgerQueries,
      OrgSettingsService orgSettingsService,
      TrustCreditorLedgerService creditorLedgerService,
      TrustInvestmentRepository investmentRepository,
      TrustMonthlyListRepository monthlyListRepository,
      TrustTransactionRepository transactionRepository,
      TrustPrimaryLock primaryLock,
      TrustAccountDefaults accountDefaults,
      TrustAccountCloseGuard closeGuard,
      TrustSnapshotReads snapshotReads,
      CustomerRepository customerRepository) {
    this.trustAccountRepository = trustAccountRepository;
    this.moduleGuard = moduleGuard;
    this.auditService = auditService;
    this.clock = clock;
    this.projectAccessService = projectAccessService;
    this.ledgerQueries = ledgerQueries;
    this.orgSettingsService = orgSettingsService;
    this.creditorLedgerService = creditorLedgerService;
    this.investmentRepository = investmentRepository;
    this.monthlyListRepository = monthlyListRepository;
    this.transactionRepository = transactionRepository;
    this.primaryLock = primaryLock;
    this.accountDefaults = accountDefaults;
    this.closeGuard = closeGuard;
    this.snapshotReads = snapshotReads;
    this.customerRepository = customerRepository;
  }

  // --- DTO Records ---

  public record CreateTrustAccountRequest(
      @NotBlank String accountName,
      @NotBlank String bankName,
      @NotBlank String branchCode,
      @NotBlank String accountNumber,
      String accountType,
      Boolean isPrimary,
      Boolean requireDualApproval,
      BigDecimal paymentApprovalThreshold,
      LocalDate openedDate,
      String notes,
      // ADR-379: required when accountType is INVESTMENT, refused otherwise.
      InvestmentBasis investmentBasis) {

    /** A non-investment account (GENERAL, SECTION_86): no investment basis. */
    public CreateTrustAccountRequest(
        String accountName,
        String bankName,
        String branchCode,
        String accountNumber,
        String accountType,
        Boolean isPrimary,
        Boolean requireDualApproval,
        BigDecimal paymentApprovalThreshold,
        LocalDate openedDate,
        String notes) {
      this(
          accountName,
          bankName,
          branchCode,
          accountNumber,
          accountType,
          isPrimary,
          requireDualApproval,
          paymentApprovalThreshold,
          openedDate,
          notes,
          null);
    }
  }

  public record UpdateTrustAccountRequest(
      String accountName,
      String bankName,
      String branchCode,
      String accountNumber,
      Boolean requireDualApproval,
      BigDecimal paymentApprovalThreshold,
      String notes,
      // ADR-379: null = unchanged; set only on an INVESTMENT account, refused otherwise.
      InvestmentBasis investmentBasis,
      // 678A: null = unchanged; bounded by today, the take-on cutover date and the first entry.
      LocalDate openedDate) {

    /** An update that leaves the opened date unchanged. */
    public UpdateTrustAccountRequest(
        String accountName,
        String bankName,
        String branchCode,
        String accountNumber,
        Boolean requireDualApproval,
        BigDecimal paymentApprovalThreshold,
        String notes,
        InvestmentBasis investmentBasis) {
      this(
          accountName,
          bankName,
          branchCode,
          accountNumber,
          requireDualApproval,
          paymentApprovalThreshold,
          notes,
          investmentBasis,
          null);
    }
  }

  /**
   * {@code expectedPrimaryId}: the primary the user was looking at; null (or omitted) = there was
   * none. When the firm's primary is now another account, or there is one where there was none (or
   * none where there was one), the request is refused (409 {@code PRIMARY_CHANGED}).
   */
  public record MakePrimaryRequest(UUID expectedPrimaryId) {}

  /**
   * One trust account as every screen reads it. FU-95-7 (XC-2, §20.6.7): no full account number —
   * {@code accountNumberLast4} names the account ({@link TrustAccountLabels}); the full number is
   * read only through {@link #getTrustAccountNumber} (MANAGE_TRUST, the Settings edit dialog).
   */
  public record TrustAccountResponse(
      UUID id,
      String accountName,
      String bankName,
      String branchCode,
      TrustAccountType accountType,
      // Null unless the account is INVESTMENT (ADR-379).
      InvestmentBasis investmentBasis,
      // Derived from the type and the basis (OL-1: GENERAL and SECTION_86 → S86_2).
      TrustAccountSection section,
      boolean isPrimary,
      boolean requireDualApproval,
      BigDecimal paymentApprovalThreshold,
      TrustAccountStatus status,
      LocalDate openedDate,
      LocalDate closedDate,
      String notes,
      Instant createdAt,
      Instant updatedAt,
      // 650D (§16.3.10, ADR-382): the latest period end of the account's locked Rule 54.15 lists;
      // null when none. Posting dialogs warn (never refuse) on a date on or before it.
      LocalDate lockedThrough,
      // Phase 93 (657A): the take-on cutover date; null unless the account was taken on. Posting
      // dialogs may not date an entry on or before it (409 DATED_BEFORE_TAKE_ON).
      LocalDate takeOnCutoverDate,
      // 678A (§20.3.1.7): the last four characters of the account number, null when it is too short
      // to mask — every label shows these, never the full number.
      String accountNumberLast4,
      // 678A (ADR-405): the account screens open on ({@link TrustAccountDefaults}); at most one.
      boolean isDefault) {}

  /**
   * FU-95-7: an account's full number, for the Settings edit dialog only (MANAGE_TRUST, enforced on
   * the controller). Every other response carries the last four.
   */
  public record TrustAccountNumberResponse(UUID id, String accountNumber) {}

  // --- Service Methods ---

  /**
   * The matter Overview "Trust balance" tile and the matter's Trust tab (Phase 89 §14.3.18,
   * G88-M13): the sum of the matter's posted trust entries (only those tagged with this matter —
   * client money held without a matter tag counts on no matter), and the accounts and clients it is
   * made of (681A), read on one snapshot so that they always sum to it. Deliberately NOT
   * module-guarded (no 403), unlike every other method here: with trust accounting off the matter
   * reports nothing — 200 with zero, even if trust rows were recorded before the profile was
   * cleared — and the frontend hides the tile ({@code trust_transactions} exists in every tenant).
   * Matter visibility is checked first, so a caller who cannot view the matter (or an unknown id)
   * gets 404 via {@link ProjectAccessService#requireViewAccess} regardless of the module. Pure read
   * — no audit. Not {@code @Transactional}: the snapshot is a transaction of its own ({@link
   * TrustSnapshotReads}).
   */
  public MatterTrustBalanceResponse matterBalance(UUID projectId, ActorContext actor) {
    projectAccessService.requireViewAccess(projectId, actor);
    var currency = orgSettingsService.getDefaultCurrency();
    if (!moduleGuard.isModuleEnabled(MODULE_ID)) {
      return new MatterTrustBalanceResponse(projectId, BigDecimal.ZERO, currency, List.of());
    }
    return snapshotReads.read(
        () ->
            new MatterTrustBalanceResponse(
                projectId,
                ledgerQueries.matterBalance(projectId),
                currency,
                matterAccounts(projectId)));
  }

  /** One row per account and client, in the client read's account order, then by client name. */
  private List<MatterAccountBalance> matterAccounts(UUID projectId) {
    var rows = ledgerQueries.matterBalancesByAccount(projectId);
    if (rows.isEmpty()) {
      return List.of();
    }
    var accounts =
        trustAccountRepository
            .findAllById(rows.stream().map(MatterAccountBalanceRow::getTrustAccountId).toList())
            .stream()
            .collect(Collectors.toMap(TrustAccount::getId, Function.identity()));
    var clientNames =
        customerRepository
            .findByIdIn(
                rows.stream()
                    .map(MatterAccountBalanceRow::getCustomerId)
                    .collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.toMap(Customer::getId, Customer::getName));
    return rows.stream()
        .sorted(
            Comparator.comparing(
                    (MatterAccountBalanceRow row) -> accounts.get(row.getTrustAccountId()),
                    ACCOUNT_ORDER)
                .thenComparing(row -> clientName(clientNames, row))
                .thenComparing(MatterAccountBalanceRow::getCustomerId))
        .map(
            row -> {
              var account = accounts.get(row.getTrustAccountId());
              return new MatterAccountBalance(
                  account.getId(),
                  account.getAccountName(),
                  TrustAccountLabels.maskedLast4(account.getAccountNumber()),
                  row.getCustomerId(),
                  clientName(clientNames, row),
                  row.getGeneralBalance(),
                  row.getInvestedBalance(),
                  row.getGeneralBalance().add(row.getInvestedBalance()));
            })
        .toList();
  }

  private static String clientName(Map<UUID, String> names, MatterAccountBalanceRow row) {
    return names.getOrDefault(row.getCustomerId(), "(deleted customer)");
  }

  /** The ACTIVE accounts, in the fixed order of {@link #listTrustAccounts(boolean)}. */
  @Transactional(readOnly = true)
  public List<TrustAccountResponse> listTrustAccounts() {
    return listTrustAccounts(false);
  }

  /**
   * The firm's trust accounts in one fixed order (§20.3.1.7): ACTIVE before CLOSED, the primary
   * first, banking before investment, then opened date and id. Exactly one row carries {@code
   * isDefault}, or none when no banking account is open.
   */
  @Transactional(readOnly = true)
  public List<TrustAccountResponse> listTrustAccounts(boolean includeClosed) {
    moduleGuard.requireModule(MODULE_ID);

    var accounts = trustAccountRepository.findAllOrdered(includeClosed);
    var lockedThrough = lockedThroughByAccount(accounts.stream().map(TrustAccount::getId).toList());
    var defaultId = defaultAccountId();
    return accounts.stream()
        .map(a -> toResponse(a, lockedThrough.get(a.getId()), a.getId().equals(defaultId)))
        .toList();
  }

  @Transactional(readOnly = true)
  public TrustAccountResponse getTrustAccount(UUID id) {
    moduleGuard.requireModule(MODULE_ID);

    var account =
        trustAccountRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", id));

    return toResponse(account);
  }

  /** FU-95-7: the full account number, for the edit dialog; a pure read like getTrustAccount. */
  @Transactional(readOnly = true)
  public TrustAccountNumberResponse getTrustAccountNumber(UUID id) {
    moduleGuard.requireModule(MODULE_ID);

    var account =
        trustAccountRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", id));

    return new TrustAccountNumberResponse(account.getId(), account.getAccountNumber());
  }

  /**
   * Opens an account. A banking account with {@code isPrimary} null becomes the primary when the
   * firm has none; {@code true} when there is one is refused (409 {@code PRIMARY_EXISTS}); {@code
   * false} is honoured. An investment account is never primary (ADR-404).
   */
  @Transactional
  public TrustAccountResponse createTrustAccount(CreateTrustAccountRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    boolean dualApproval =
        request.requireDualApproval() != null ? request.requireDualApproval() : false;
    TrustAccountType accountType =
        request.accountType() != null
            ? TrustAccountType.valueOf(request.accountType())
            : TrustAccountType.GENERAL;
    requireBasisMatchesType(accountType, request.investmentBasis(), true);
    boolean primary = false;
    if (accountType == TrustAccountType.INVESTMENT) {
      if (Boolean.TRUE.equals(request.isPrimary())) {
        throw new InvalidStateException(
            "Investment accounts can't be primary",
            "Only a trust banking account (general or section 86) can be the primary account.");
      }
    } else {
      primaryLock.acquire();
      boolean hasPrimary = trustAccountRepository.existsPrimary(); // read after the lock
      if (Boolean.TRUE.equals(request.isPrimary()) && hasPrimary) {
        throw new ResourceConflictException(
            "This firm already has a primary trust account",
            "Create the account without \"Set as primary\", then use Make primary on it.",
            Map.of("code", "PRIMARY_EXISTS"));
      }
      primary = request.isPrimary() != null ? request.isPrimary() : !hasPrimary;
    }

    var account =
        new TrustAccount(
            request.accountName(),
            request.bankName(),
            request.branchCode(),
            request.accountNumber(),
            accountType,
            primary,
            dualApproval,
            request.paymentApprovalThreshold(),
            request.openedDate() != null ? request.openedDate() : LocalDate.now(clock),
            request.notes(),
            request.investmentBasis());

    var saved = savePrimaryChange(account);

    var createdDetails = new LinkedHashMap<String, Object>();
    createdDetails.put("account_name", saved.getAccountName());
    createdDetails.put("bank_name", saved.getBankName());
    createdDetails.put("account_type", saved.getAccountType().name());
    createdDetails.put("is_primary", saved.isPrimary());
    if (saved.getInvestmentBasis() != null) {
      createdDetails.put("investment_basis", saved.getInvestmentBasis().name());
    }
    auditService.log(
        AuditEventBuilder.builder()
            .eventType("trust_account.created")
            .entityType("trust_account")
            .entityId(saved.getId())
            .details(createdDetails)
            .build());

    // Every trust account carries its two non-client creditor ledgers (ADR-376)
    for (var creditorAccount : creditorLedgerService.openDefaultAccounts(saved.getId())) {
      auditService.log(
          AuditEventBuilder.builder()
              .eventType("trust_creditor_account.created")
              .entityType("trust_creditor_account")
              .entityId(creditorAccount.getId())
              .details(
                  Map.of(
                      "trust_account_id", saved.getId().toString(),
                      "account_type", creditorAccount.getAccountType().name(),
                      "name", creditorAccount.getName()))
              .build());
    }

    return toResponse(saved);
  }

  @Transactional
  public TrustAccountResponse updateTrustAccount(UUID id, UpdateTrustAccountRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    // Locked: a basis change serialises with a placement into the account (648A, which takes the
    // same row lock on the investment account)
    var account =
        trustAccountRepository
            .findByIdForUpdate(id)
            .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", id));

    if (TrustAccountStatus.CLOSED == account.getStatus()) {
      throw new InvalidStateException(UPDATE_REFUSED, "Account is closed and cannot be modified");
    }

    var priorBasis = account.getInvestmentBasis();
    if (request.investmentBasis() != null) {
      requireBasisMatchesType(account.getAccountType(), request.investmentBasis(), false);
      // 648C found.md F-2: the basis classifies the investments the account holds (section 86(3)
      // or 86(4)), so it cannot change while any is held
      if (request.investmentBasis() != priorBasis
          && investmentRepository.existsByInvestmentAccountIdAndStatusIn(
              id, List.of("ACTIVE", "MATURED"))) {
        throw new InvalidStateException(
            "Cannot change investment basis",
            "This investment account holds investments; withdraw them before changing its basis.");
      }
      account.setInvestmentBasis(request.investmentBasis());
    }

    if (request.accountName() != null) {
      account.setAccountName(request.accountName());
    }
    if (request.bankName() != null) {
      account.setBankName(request.bankName());
    }
    if (request.branchCode() != null) {
      account.setBranchCode(request.branchCode());
    }
    if (request.accountNumber() != null) {
      account.setAccountNumber(request.accountNumber());
    }
    if (request.requireDualApproval() != null) {
      account.setRequireDualApproval(request.requireDualApproval());
    }
    if (request.paymentApprovalThreshold() != null) {
      account.setPaymentApprovalThreshold(request.paymentApprovalThreshold());
    }
    if (request.notes() != null) {
      account.setNotes(request.notes());
    }
    var priorOpenedDate = account.getOpenedDate();
    if (request.openedDate() != null && !request.openedDate().equals(priorOpenedDate)) {
      requireOpenedDateWithinBounds(account, request.openedDate());
      account.setOpenedDate(request.openedDate());
    }

    var saved = trustAccountRepository.save(account);

    var updatedDetails = new LinkedHashMap<String, Object>();
    updatedDetails.put("account_name", saved.getAccountName());
    updatedDetails.put("bank_name", saved.getBankName());
    if (saved.getInvestmentBasis() != null) {
      updatedDetails.put("investment_basis", saved.getInvestmentBasis().name());
      // A basis change moves the account between s86(3) and s86(4) (Rule 54.28) — keep the prior
      if (priorBasis != null && priorBasis != saved.getInvestmentBasis()) {
        updatedDetails.put("investment_basis_from", priorBasis.name());
      }
    }
    if (!saved.getOpenedDate().equals(priorOpenedDate)) {
      updatedDetails.put("opened_date_from", priorOpenedDate.toString());
      updatedDetails.put("opened_date_to", saved.getOpenedDate().toString());
    }
    auditService.log(
        AuditEventBuilder.builder()
            .eventType("trust_account.updated")
            .entityType("trust_account")
            .entityId(saved.getId())
            .details(updatedDetails)
            .build());

    return toResponse(saved);
  }

  /**
   * Moves the firm's primary flag to the account (ADR-404). Already primary → 200 with no change
   * and no audit; a stale page ({@link MakePrimaryRequest}) → 409. The old primary is cleared and
   * flushed before the new one is set, so {@code uq_trust_accounts_one_primary} never sees two.
   */
  @Transactional
  public TrustAccountResponse makePrimary(UUID id, MakePrimaryRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    primaryLock.acquire();
    // The first read of the row in this transaction: a locking read does not refresh an entity
    // that is already loaded.
    var target =
        trustAccountRepository
            .findByIdForUpdate(id)
            .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", id));
    if (!target.isBanking()) {
      throw new InvalidStateException(
          "Investment accounts can't be primary", "Investment accounts can't be primary.");
    }
    if (TrustAccountStatus.CLOSED == target.getStatus()) {
      throw new InvalidStateException(
          "A closed account can't be primary", "A closed account can't be primary.");
    }
    if (target.isPrimary()) {
      return toResponse(target);
    }
    // Locked too: clearing the flag rewrites the whole row, so it must be the committed one.
    var current = trustAccountRepository.findPrimaryForUpdate().orElse(null);
    // Null = "there was none": refused too when there is one now (§20.4.1, ADR-404)
    if (!Objects.equals(current == null ? null : current.getId(), request.expectedPrimaryId())) {
      throw primaryChanged();
    }
    if (current != null) {
      current.setPrimary(false);
      trustAccountRepository.saveAndFlush(current);
    }
    target.setPrimary(true);
    var saved = savePrimaryChange(target);
    auditPrimaryChanged(current, saved, "user");

    return toResponse(saved);
  }

  /** What would stop the account from closing, and who becomes primary; changes nothing. */
  @Transactional(readOnly = true)
  public CloseCheck closeCheck(UUID id) {
    moduleGuard.requireModule(MODULE_ID);

    var account =
        trustAccountRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", id));
    requireNotAlreadyClosed(account);

    var blockers = closeGuard.check(id);
    var successor = successorOf(account);
    return new CloseCheck(
        blockers.isEmpty() && !successor.required(),
        account.isPrimary(),
        successor,
        blockers,
        closeGuard.warnings(account));
  }

  /**
   * Closes the account when nothing blocks it ({@link TrustAccountCloseGuard}; 409 {@code
   * CLOSE_BLOCKED} with every blocker). Closing the primary promotes the only other open banking
   * account, is refused while two or more are open (409 {@code PRIMARY_NEEDS_SUCCESSOR}), and
   * leaves the firm without a primary when there is none (FD-5).
   */
  @Transactional
  public TrustAccountResponse closeTrustAccount(UUID id) {
    moduleGuard.requireModule(MODULE_ID);

    primaryLock.acquire(); // the primary may move
    // Waits for every posting in flight on the account (their FOR SHARE lock, held to commit)
    var account =
        trustAccountRepository
            .findByIdForUpdate(id)
            .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", id));
    requireNotAlreadyClosed(account);

    var blockers = closeGuard.check(id);
    if (!blockers.isEmpty()) {
      throw closeBlocked(blockers);
    }
    boolean wasPrimary = account.isPrimary();
    var successor = successorOf(account);
    if (successor.required()) {
      throw primaryNeedsSuccessor(successor.activeBankingAccounts());
    }

    account.close(LocalDate.now(clock));
    var saved = trustAccountRepository.saveAndFlush(account);

    if (successor.promotes() != null) {
      var promotedId = successor.promotes().id();
      // Locked, and its first read here: setting the flag rewrites the whole row
      var promoted =
          trustAccountRepository
              .findByIdForUpdate(promotedId)
              .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", promotedId));
      promoted.setPrimary(true);
      savePrimaryChange(promoted);
      auditPrimaryChanged(saved, promoted, "closed_previous_primary");
    }

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("trust_account.closed")
            .entityType("trust_account")
            .entityId(saved.getId())
            .details(
                Map.of(
                    "account_name", saved.getAccountName(),
                    "closed_date", saved.getClosedDate().toString(),
                    "was_primary", wasPrimary))
            .build());

    return toResponse(saved);
  }

  // --- Private Helpers ---

  /**
   * ADR-379: an INVESTMENT account carries its basis (required on create); no other type carries
   * one. Thrown before anything is saved. The DB CHECK {@code chk_trust_account_investment_basis}
   * is the backstop.
   */
  private static void requireBasisMatchesType(
      TrustAccountType type, InvestmentBasis basis, boolean creating) {
    if (type == TrustAccountType.INVESTMENT) {
      if (creating && basis == null) {
        throw new InvalidStateException(
            "Investment basis required",
            "An investment account needs its basis: section 86(3) (the firm invests surplus trust"
                + " money) or section 86(4) (invested on a client's instruction).");
      }
    } else if (basis != null) {
      throw new InvalidStateException(
          "Investment basis not allowed",
          "Only an investment account carries an investment basis. A trust banking account"
              + " reports under section 86(2).");
    }
  }

  /**
   * 678A (§20.3.1.4): the opened date may not be in the future, after the take-on cutover date (the
   * inverse of {@code ACCOUNT_OPENED_AFTER_CUTOVER}), or after the account's first entry in any
   * status. The cutover comes before the first entry: a taken-on account's first entries are its
   * opening rows at the cutover date. Read under the account's lock, which waits for postings in
   * flight.
   */
  private void requireOpenedDateWithinBounds(TrustAccount account, LocalDate openedDate) {
    if (openedDate.isAfter(LocalDate.now(clock))) {
      throw new InvalidStateException(UPDATE_REFUSED, "The opened date can't be in the future.");
    }
    var cutover = account.getTakeOnCutoverDate();
    if (cutover != null && openedDate.isAfter(cutover)) {
      throw new InvalidStateException(
          UPDATE_REFUSED,
          "The account was taken on at "
              + IntegrityMessages.date(cutover)
              + ". The opened date can't be after the take-on date.");
    }
    var firstEntry = transactionRepository.findFirstEntryDate(account.getId()).orElse(null);
    if (firstEntry != null && openedDate.isAfter(firstEntry)) {
      throw new InvalidStateException(
          UPDATE_REFUSED,
          "The account has entries from "
              + IntegrityMessages.date(firstEntry)
              + ". The opened date can't be after the first entry.");
    }
  }

  private static void requireNotAlreadyClosed(TrustAccount account) {
    if (TrustAccountStatus.CLOSED == account.getStatus()) {
      throw new InvalidStateException("Cannot close trust account", "Account is already closed");
    }
  }

  /**
   * What closing {@code account} does to the primary flag (FD-5). Scalars only — the promoted
   * account's entity is first loaded under its row lock, by the close.
   */
  private CloseSuccessor successorOf(TrustAccount account) {
    var others =
        trustAccountRepository.findActiveBankingRefs().stream()
            .filter(ref -> !ref.getId().equals(account.getId()))
            .toList();
    if (!account.isPrimary() || others.size() != 1) {
      return new CloseSuccessor(account.isPrimary() && others.size() >= 2, others.size(), null);
    }
    var next = others.getFirst();
    return new CloseSuccessor(
        false,
        1,
        new ClosePromotion(
            next.getId(),
            TrustAccountLabels.label(next.getAccountName(), next.getAccountNumber())));
  }

  /** 409 {@code CLOSE_BLOCKED}: every blocker, as the close check lists them (AU-3). */
  private static ResourceConflictException closeBlocked(List<CloseBlocker> blockers) {
    return new ResourceConflictException(
        "This account can't be closed yet",
        blockers.stream().map(CloseBlocker::message).collect(Collectors.joining(" ")),
        Map.of("code", "CLOSE_BLOCKED", "blockers", blockers));
  }

  private static ResourceConflictException primaryNeedsSuccessor(int activeBankingAccounts) {
    return new ResourceConflictException(
        "Choose a new primary account first",
        "This is the primary account and "
            + activeBankingAccounts
            + " other banking accounts are open. Make one of them primary, then close this one.",
        Map.of("code", "PRIMARY_NEEDS_SUCCESSOR", "activeBankingAccounts", activeBankingAccounts));
  }

  private static ResourceConflictException primaryChanged() {
    return new ResourceConflictException(
        "The primary account has changed",
        "Someone else changed the primary trust account. Reload to see the current primary.",
        Map.of("code", "PRIMARY_CHANGED"));
  }

  /**
   * Saves and flushes an account whose primary flag may have been set. A second primary is refused
   * by {@code uq_trust_accounts_one_primary}: 409 {@code PRIMARY_CHANGED}, never a 500 (the lock
   * makes this unreachable in practice; the index is the backstop).
   */
  private TrustAccount savePrimaryChange(TrustAccount account) {
    try {
      return trustAccountRepository.saveAndFlush(account);
    } catch (DataIntegrityViolationException e) {
      if (!violates(e, ONE_PRIMARY)) {
        throw e;
      }
      throw primaryChanged();
    }
  }

  /**
   * {@code trust_account.primary_changed} on the new primary; {@code from} null = there was none.
   */
  private void auditPrimaryChanged(TrustAccount from, TrustAccount to, String reason) {
    var details = new LinkedHashMap<String, Object>();
    if (from != null) {
      details.put("from_account_id", from.getId().toString());
      details.put("from_account_name", from.getAccountName());
    }
    details.put("to_account_id", to.getId().toString());
    details.put("to_account_name", to.getAccountName());
    details.put("reason", reason);
    auditService.log(
        AuditEventBuilder.builder()
            .eventType("trust_account.primary_changed")
            .entityType("trust_account")
            .entityId(to.getId())
            .details(details)
            .build());
  }

  /** The default account's id (ADR-405), or null when no banking account is open. */
  private UUID defaultAccountId() {
    return accountDefaults.defaultBankingAccount().map(TrustAccount::getId).orElse(null);
  }

  /**
   * 650D: the latest locked Rule 54.15 list period end of each account (absent = none) — one
   * statement for all of them, none for an empty list.
   */
  private Map<UUID, LocalDate> lockedThroughByAccount(Collection<UUID> accountIds) {
    if (accountIds.isEmpty()) {
      return Map.of();
    }
    return monthlyListRepository.findLockedThroughByTrustAccountIdIn(accountIds).stream()
        .collect(
            Collectors.toMap(
                LockedThroughRow::getTrustAccountId, LockedThroughRow::getLockedThrough));
  }

  /** One account's response (get / create / update / make primary / close). */
  private TrustAccountResponse toResponse(TrustAccount entity) {
    return toResponse(
        entity,
        lockedThroughByAccount(List.of(entity.getId())).get(entity.getId()),
        entity.getId().equals(defaultAccountId()));
  }

  private TrustAccountResponse toResponse(
      TrustAccount entity, LocalDate lockedThrough, boolean isDefault) {
    return new TrustAccountResponse(
        entity.getId(),
        entity.getAccountName(),
        entity.getBankName(),
        entity.getBranchCode(),
        entity.getAccountType(),
        entity.getInvestmentBasis(),
        entity.getSection(),
        entity.isPrimary(),
        entity.getRequireDualApproval(),
        entity.getPaymentApprovalThreshold(),
        entity.getStatus(),
        entity.getOpenedDate(),
        entity.getClosedDate(),
        entity.getNotes(),
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        lockedThrough,
        entity.getTakeOnCutoverDate(),
        TrustAccountLabels.maskedLast4(entity.getAccountNumber()),
        isDefault);
  }
}
