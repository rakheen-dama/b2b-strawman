package io.b2mash.b2b.b2bstrawman.billingrun;

import io.b2mash.b2b.b2bstrawman.billingrun.dto.BillingRunDtos.BillingRunItemResponse;
import io.b2mash.b2b.b2bstrawman.billingrun.dto.BillingRunDtos.BillingRunPreviewResponse;
import io.b2mash.b2b.b2bstrawman.billingrun.dto.BillingRunDtos.DisbursementResponse;
import io.b2mash.b2b.b2bstrawman.billingrun.dto.BillingRunDtos.ExpenseResponse;
import io.b2mash.b2b.b2bstrawman.billingrun.dto.BillingRunDtos.LoadPreviewRequest;
import io.b2mash.b2b.b2bstrawman.billingrun.dto.BillingRunDtos.TimeEntryResponse;
import io.b2mash.b2b.b2bstrawman.billingrun.dto.BillingRunDtos.UpdateEntrySelectionsRequest;
import io.b2mash.b2b.b2bstrawman.customer.Customer;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.expense.Expense;
import io.b2mash.b2b.b2bstrawman.expense.ExpenseRepository;
import io.b2mash.b2b.b2bstrawman.fielddefinition.EntityType;
import io.b2mash.b2b.b2bstrawman.prerequisite.PrerequisiteContext;
import io.b2mash.b2b.b2bstrawman.prerequisite.PrerequisiteService;
import io.b2mash.b2b.b2bstrawman.prerequisite.PrerequisiteViolation;
import io.b2mash.b2b.b2bstrawman.timeentry.TimeEntryRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.disbursement.DisbursementRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles billing run preview loading, item retrieval, entry selection, and customer
 * inclusion/exclusion. Extracted from BillingRunService as a focused collaborator.
 */
@Service
public class BillingRunSelectionService {

  private static final Logger log = LoggerFactory.getLogger(BillingRunSelectionService.class);

  private final BillingRunRepository billingRunRepository;
  private final BillingRunItemRepository billingRunItemRepository;
  private final BillingRunEntrySelectionRepository billingRunEntrySelectionRepository;
  private final CustomerRepository customerRepository;
  private final PrerequisiteService prerequisiteService;
  private final TimeEntryRepository timeEntryRepository;
  private final ExpenseRepository expenseRepository;
  private final DisbursementRepository disbursementRepository;
  private final EntityManager entityManager;

  public BillingRunSelectionService(
      BillingRunRepository billingRunRepository,
      BillingRunItemRepository billingRunItemRepository,
      BillingRunEntrySelectionRepository billingRunEntrySelectionRepository,
      CustomerRepository customerRepository,
      PrerequisiteService prerequisiteService,
      TimeEntryRepository timeEntryRepository,
      ExpenseRepository expenseRepository,
      DisbursementRepository disbursementRepository,
      EntityManager entityManager) {
    this.billingRunRepository = billingRunRepository;
    this.billingRunItemRepository = billingRunItemRepository;
    this.billingRunEntrySelectionRepository = billingRunEntrySelectionRepository;
    this.customerRepository = customerRepository;
    this.prerequisiteService = prerequisiteService;
    this.timeEntryRepository = timeEntryRepository;
    this.expenseRepository = expenseRepository;
    this.disbursementRepository = disbursementRepository;
    this.entityManager = entityManager;
  }

  @Transactional
  public BillingRunPreviewResponse loadPreview(UUID billingRunId, LoadPreviewRequest request) {
    var run =
        billingRunRepository
            .findById(billingRunId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRun", billingRunId));

    if (run.getStatus() != BillingRunStatus.PREVIEW) {
      throw new InvalidStateException(
          "Cannot load preview",
          "Only billing runs in PREVIEW status can be previewed. Current status: "
              + run.getStatus());
    }

    billingRunEntrySelectionRepository.deleteByBillingRunId(billingRunId);
    billingRunItemRepository.deleteByBillingRunId(billingRunId);
    entityManager.flush();

    List<ClientDiscoveryRow> discoveredCustomers = discoverEligibleCustomers(run, request);

    List<BillingRunItemResponse> itemResponses = new ArrayList<>();
    BigDecimal totalUnbilledAmount = BigDecimal.ZERO;

    for (var row : discoveredCustomers) {
      var previewItem = createPreviewItem(billingRunId, row, run);
      itemResponses.add(previewItem.response());
      if (!previewItem.hasIssues()) {
        totalUnbilledAmount = totalUnbilledAmount.add(previewItem.itemTotal());
      }
    }

    run.setTotalCustomers(discoveredCustomers.size());
    billingRunRepository.save(run);

    log.info(
        "Loaded preview for billing run {} — {} customers, total unbilled: {}",
        billingRunId,
        discoveredCustomers.size(),
        totalUnbilledAmount);

    return new BillingRunPreviewResponse(
        billingRunId, discoveredCustomers.size(), totalUnbilledAmount, itemResponses);
  }

  @Transactional(readOnly = true)
  public List<BillingRunItemResponse> getItems(UUID billingRunId) {
    billingRunRepository
        .findById(billingRunId)
        .orElseThrow(() -> new ResourceNotFoundException("BillingRun", billingRunId));

    var items = billingRunItemRepository.findByBillingRunId(billingRunId);

    List<UUID> customerIds = items.stream().map(BillingRunItem::getCustomerId).toList();
    Map<UUID, Customer> customerMap =
        customerRepository.findAllById(customerIds).stream()
            .collect(Collectors.toMap(Customer::getId, Function.identity()));

    return items.stream().map(item -> toItemResponse(item, customerMap)).toList();
  }

  @Transactional(readOnly = true)
  public BillingRunItemResponse getItem(UUID billingRunId, UUID itemId) {
    billingRunRepository
        .findById(billingRunId)
        .orElseThrow(() -> new ResourceNotFoundException("BillingRun", billingRunId));

    var item =
        billingRunItemRepository
            .findById(itemId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRunItem", itemId));

    if (!item.getBillingRunId().equals(billingRunId)) {
      throw new ResourceNotFoundException("BillingRunItem", itemId);
    }

    var customer = customerRepository.findById(item.getCustomerId()).orElse(null);
    Map<UUID, Customer> customerMap =
        customer != null ? Map.of(customer.getId(), customer) : Map.of();
    return toItemResponse(item, customerMap);
  }

  @Transactional(readOnly = true)
  public List<TimeEntryResponse> getUnbilledTimeEntries(UUID billingRunId, UUID billingRunItemId) {
    validateItemBelongsToRun(billingRunId, billingRunItemId);

    var selections = billingRunEntrySelectionRepository.findByBillingRunItemId(billingRunItemId);

    List<UUID> timeEntryIds =
        selections.stream()
            .filter(s -> s.getEntryType() == EntryType.TIME_ENTRY)
            .map(BillingRunEntrySelection::getEntryId)
            .toList();

    if (timeEntryIds.isEmpty()) {
      return List.of();
    }
    return timeEntryRepository.findAllById(timeEntryIds).stream()
        .map(TimeEntryResponse::from)
        .toList();
  }

  @Transactional(readOnly = true)
  public List<ExpenseResponse> getUnbilledExpenses(UUID billingRunId, UUID billingRunItemId) {
    validateItemBelongsToRun(billingRunId, billingRunItemId);

    var selections = billingRunEntrySelectionRepository.findByBillingRunItemId(billingRunItemId);

    List<UUID> expenseIds =
        selections.stream()
            .filter(s -> s.getEntryType() == EntryType.EXPENSE)
            .map(BillingRunEntrySelection::getEntryId)
            .toList();

    if (expenseIds.isEmpty()) {
      return List.of();
    }
    return expenseRepository.findAllById(expenseIds).stream().map(ExpenseResponse::from).toList();
  }

  /**
   * OBS-2104c — surfaces approved-and-unbilled legal disbursements as cherry-pickable lines in
   * wizard step 3. Mirrors {@link #getUnbilledExpenses(UUID, UUID)} but resolves IDs against {@code
   * DisbursementRepository} (separate domain table from {@code expenses}).
   */
  @Transactional(readOnly = true)
  public List<DisbursementResponse> getUnbilledDisbursements(
      UUID billingRunId, UUID billingRunItemId) {
    validateItemBelongsToRun(billingRunId, billingRunItemId);

    var selections = billingRunEntrySelectionRepository.findByBillingRunItemId(billingRunItemId);

    List<UUID> disbursementIds =
        selections.stream()
            .filter(s -> s.getEntryType() == EntryType.LEGAL_DISBURSEMENT)
            .map(BillingRunEntrySelection::getEntryId)
            .toList();

    if (disbursementIds.isEmpty()) {
      return List.of();
    }
    return disbursementRepository.findAllById(disbursementIds).stream()
        .map(DisbursementResponse::from)
        .toList();
  }

  @Transactional
  public BillingRunItemResponse updateEntrySelection(
      UUID billingRunId, UUID billingRunItemId, UpdateEntrySelectionsRequest request) {
    var run =
        billingRunRepository
            .findById(billingRunId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRun", billingRunId));

    if (run.getStatus() != BillingRunStatus.PREVIEW) {
      throw new InvalidStateException(
          "Cannot update selections",
          "Only billing runs in PREVIEW status allow selection changes. Current status: "
              + run.getStatus());
    }

    var item =
        billingRunItemRepository
            .findById(billingRunItemId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRunItem", billingRunItemId));

    if (!item.getBillingRunId().equals(billingRunId)) {
      throw new ResourceNotFoundException("BillingRunItem", billingRunItemId);
    }

    for (var selection : request.selections()) {
      var entrySelection =
          billingRunEntrySelectionRepository
              .findByBillingRunItemIdAndEntryTypeAndEntryId(
                  billingRunItemId, selection.entryType(), selection.entryId())
              .orElseThrow(
                  () ->
                      new ResourceNotFoundException(
                          "BillingRunEntrySelection",
                          "item="
                              + billingRunItemId
                              + ", type="
                              + selection.entryType()
                              + ", entry="
                              + selection.entryId()));
      entrySelection.setIncluded(selection.included());
      billingRunEntrySelectionRepository.save(entrySelection);
    }

    recalculateItemTotals(item);
    item = billingRunItemRepository.save(item);

    var customer = customerRepository.findById(item.getCustomerId()).orElse(null);
    Map<UUID, Customer> customerMap =
        customer != null ? Map.of(customer.getId(), customer) : Map.of();
    return toItemResponse(item, customerMap);
  }

  @Transactional
  public BillingRunItemResponse excludeCustomer(UUID billingRunId, UUID billingRunItemId) {
    var run =
        billingRunRepository
            .findById(billingRunId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRun", billingRunId));

    if (run.getStatus() != BillingRunStatus.PREVIEW) {
      throw new InvalidStateException(
          "Cannot exclude client",
          "Only billing runs in PREVIEW status allow exclusions. Current status: "
              + run.getStatus());
    }

    var item =
        billingRunItemRepository
            .findById(billingRunItemId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRunItem", billingRunItemId));

    if (!item.getBillingRunId().equals(billingRunId)) {
      throw new ResourceNotFoundException("BillingRunItem", billingRunItemId);
    }

    item.markExcluded();
    item = billingRunItemRepository.save(item);

    log.info("Excluded customer item {} from billing run {}", billingRunItemId, billingRunId);

    var customer = customerRepository.findById(item.getCustomerId()).orElse(null);
    Map<UUID, Customer> customerMap =
        customer != null ? Map.of(customer.getId(), customer) : Map.of();
    return toItemResponse(item, customerMap);
  }

  @Transactional
  public BillingRunItemResponse includeCustomer(UUID billingRunId, UUID billingRunItemId) {
    var run =
        billingRunRepository
            .findById(billingRunId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRun", billingRunId));

    if (run.getStatus() != BillingRunStatus.PREVIEW) {
      throw new InvalidStateException(
          "Cannot include client",
          "Only billing runs in PREVIEW status allow inclusions. Current status: "
              + run.getStatus());
    }

    var item =
        billingRunItemRepository
            .findById(billingRunItemId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRunItem", billingRunItemId));

    if (!item.getBillingRunId().equals(billingRunId)) {
      throw new ResourceNotFoundException("BillingRunItem", billingRunItemId);
    }

    // An item with no entry selections has nothing this run can bill: its client's unbilled work
    // is all on CLOSED / ARCHIVED matters (left out at preview, founder ruling 2026-11-29).
    // Re-including it would only produce an empty draft.
    if (billingRunEntrySelectionRepository.findByBillingRunItemId(item.getId()).isEmpty()) {
      throw new InvalidStateException(
          "Nothing to bill",
          item.getFailureReason() != null
              ? item.getFailureReason() + " Reopen the matter to bill it."
              : "This client has no entries this billing run can bill.");
    }

    item.reInclude();
    item = billingRunItemRepository.save(item);

    log.info("Re-included customer item {} in billing run {}", billingRunItemId, billingRunId);

    var customer = customerRepository.findById(item.getCustomerId()).orElse(null);
    Map<UUID, Customer> customerMap =
        customer != null ? Map.of(customer.getId(), customer) : Map.of();
    return toItemResponse(item, customerMap);
  }

  // Package-private helpers used by BillingRunGenerationService

  List<UUID> resolveSelectedTimeEntryIds(BillingRunItem item) {
    return billingRunEntrySelectionRepository.findByBillingRunItemId(item.getId()).stream()
        .filter(s -> s.getEntryType() == EntryType.TIME_ENTRY && s.isIncluded())
        .map(BillingRunEntrySelection::getEntryId)
        .toList();
  }

  List<UUID> resolveSelectedExpenseIds(BillingRunItem item) {
    return billingRunEntrySelectionRepository.findByBillingRunItemId(item.getId()).stream()
        .filter(s -> s.getEntryType() == EntryType.EXPENSE && s.isIncluded())
        .map(BillingRunEntrySelection::getEntryId)
        .toList();
  }

  /**
   * OBS-2104c — resolves the list of cherry-picked, included legal disbursement IDs for a billing
   * run item. Used by {@link BillingRunGenerationService} to attach disbursements to the generated
   * draft fee note (parallel to time-entry / expense resolution).
   */
  List<UUID> resolveSelectedDisbursementIds(BillingRunItem item) {
    return billingRunEntrySelectionRepository.findByBillingRunItemId(item.getId()).stream()
        .filter(s -> s.getEntryType() == EntryType.LEGAL_DISBURSEMENT && s.isIncluded())
        .map(BillingRunEntrySelection::getEntryId)
        .toList();
  }

  /**
   * The matter of each included entry of a billing run item (a time entry's task's matter, an
   * expense's and a legal disbursement's matter), keyed by entry id. Used by {@link
   * BillingRunGenerationService} to leave CLOSED and ARCHIVED matters out of generation.
   */
  @SuppressWarnings("unchecked")
  Map<UUID, UUID> resolveSelectedEntryMatters(BillingRunItem item) {
    String sql =
        """
        SELECT s.entry_id AS entry_id, t.project_id AS matter_id
        FROM billing_run_entry_selections s
        JOIN time_entries te ON te.id = s.entry_id
        JOIN tasks t ON t.id = te.task_id
        WHERE s.billing_run_item_id = :itemId AND s.included AND s.entry_type = 'TIME_ENTRY'
        UNION ALL
        SELECT s.entry_id, e.project_id
        FROM billing_run_entry_selections s
        JOIN expenses e ON e.id = s.entry_id
        WHERE s.billing_run_item_id = :itemId AND s.included AND s.entry_type = 'EXPENSE'
        UNION ALL
        SELECT s.entry_id, ld.project_id
        FROM billing_run_entry_selections s
        JOIN legal_disbursements ld ON ld.id = s.entry_id
        WHERE s.billing_run_item_id = :itemId AND s.included
          AND s.entry_type = 'LEGAL_DISBURSEMENT'
        """;
    return ((List<Tuple>)
            entityManager
                .createNativeQuery(sql, Tuple.class)
                .setParameter("itemId", item.getId())
                .getResultList())
        .stream()
            .collect(
                Collectors.toMap(
                    t -> t.get("entry_id", UUID.class),
                    t -> t.get("matter_id", UUID.class),
                    (a, b) -> a));
  }

  /**
   * The note on a billing-run item none of whose work can be billed because every matter it is on
   * is CLOSED or ARCHIVED (founder ruling 2026-11-29); used by the preview and by generation.
   */
  static String lockedMattersSkipReason(String matterNames) {
    return truncate(LOCKED_MATTERS_SKIP_PREFIX + " (" + matterNames + ").");
  }

  private static final String LOCKED_MATTERS_SKIP_PREFIX =
      "Skipped: every selected entry is on a closed or archived matter";

  /** True for an item skipped because all the work it could bill is on locked matters. */
  static boolean isLockedMattersOnly(BillingRunItem item) {
    return item.getStatus() == BillingRunItemStatus.EXCLUDED
        && item.getFailureReason() != null
        && item.getFailureReason().startsWith(LOCKED_MATTERS_SKIP_PREFIX);
  }

  /** The note on an item generation skips because none of its entries is selected. */
  static final String NOTHING_SELECTED_REASON = "Skipped: no entries are selected to bill.";

  /** The note on an item billed without its CLOSED / ARCHIVED matters' work. */
  static String lockedMattersPartialNote(String matterNames) {
    return truncate(
        "Left out: work on closed or archived matters is not billed (" + matterNames + ").");
  }

  private static String truncate(String text) {
    return text.length() <= 1000 ? text : text.substring(0, 1000);
  }

  // --- Private helpers ---

  private void validateItemBelongsToRun(UUID billingRunId, UUID billingRunItemId) {
    billingRunRepository
        .findById(billingRunId)
        .orElseThrow(() -> new ResourceNotFoundException("BillingRun", billingRunId));

    var item =
        billingRunItemRepository
            .findById(billingRunItemId)
            .orElseThrow(() -> new ResourceNotFoundException("BillingRunItem", billingRunItemId));

    if (!item.getBillingRunId().equals(billingRunId)) {
      throw new ResourceNotFoundException("BillingRunItem", billingRunItemId);
    }
  }

  private void recalculateItemTotals(BillingRunItem item) {
    List<BillingRunEntrySelection> selections =
        billingRunEntrySelectionRepository.findByBillingRunItemId(item.getId());

    List<UUID> includedTimeEntryIds =
        selections.stream()
            .filter(s -> s.getEntryType() == EntryType.TIME_ENTRY && s.isIncluded())
            .map(BillingRunEntrySelection::getEntryId)
            .toList();

    List<UUID> includedExpenseIds =
        selections.stream()
            .filter(s -> s.getEntryType() == EntryType.EXPENSE && s.isIncluded())
            .map(BillingRunEntrySelection::getEntryId)
            .toList();

    // OBS-2104c — disbursements roll into the unbilledExpense aggregate (mirrors the
    // discoverCustomers() projection where expenses_amount + disbursements_amount sum into the
    // single unbilled_expense_amount column).
    List<UUID> includedDisbursementIds =
        selections.stream()
            .filter(s -> s.getEntryType() == EntryType.LEGAL_DISBURSEMENT && s.isIncluded())
            .map(BillingRunEntrySelection::getEntryId)
            .toList();

    BigDecimal timeAmount = BigDecimal.ZERO;
    if (!includedTimeEntryIds.isEmpty()) {
      var timeEntries = timeEntryRepository.findAllById(includedTimeEntryIds);
      timeAmount =
          timeEntries.stream()
              .map(te -> te.getBillableValue() != null ? te.getBillableValue() : BigDecimal.ZERO)
              .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    BigDecimal expenseAmount = BigDecimal.ZERO;
    if (!includedExpenseIds.isEmpty()) {
      var expenses = expenseRepository.findAllById(includedExpenseIds);
      expenseAmount =
          expenses.stream()
              .map(Expense::getBillableAmount)
              .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    if (!includedDisbursementIds.isEmpty()) {
      var disbursements = disbursementRepository.findAllById(includedDisbursementIds);
      BigDecimal disbursementAmount =
          disbursements.stream()
              .map(
                  d ->
                      d.getAmount()
                          .add(d.getVatAmount() != null ? d.getVatAmount() : BigDecimal.ZERO))
              .reduce(BigDecimal.ZERO, BigDecimal::add);
      expenseAmount = expenseAmount.add(disbursementAmount);
    }

    item.setUnbilledTimeAmount(timeAmount);
    item.setUnbilledTimeCount(includedTimeEntryIds.size());
    item.setUnbilledExpenseAmount(expenseAmount);
    item.setUnbilledExpenseCount(includedExpenseIds.size() + includedDisbursementIds.size());
  }

  private List<ClientDiscoveryRow> discoverEligibleCustomers(
      BillingRun run, LoadPreviewRequest request) {
    if (request == null || request.clientIds() == null || request.clientIds().isEmpty()) {
      return discoverCustomers(null, run.getPeriodFrom(), run.getPeriodTo(), run.getCurrency());
    } else {
      return discoverCustomers(
          request.clientIds(), run.getPeriodFrom(), run.getPeriodTo(), run.getCurrency());
    }
  }

  private record PreviewItemResult(
      BillingRunItemResponse response, boolean hasIssues, BigDecimal itemTotal) {}

  private PreviewItemResult createPreviewItem(
      UUID billingRunId, ClientDiscoveryRow row, BillingRun run) {
    var prereqCheck =
        prerequisiteService.checkForContext(
            PrerequisiteContext.INVOICE_GENERATION, EntityType.CUSTOMER, row.clientId());

    var item = new BillingRunItem(billingRunId, row.clientId());
    item.setUnbilledTimeAmount(row.unbilledTimeAmount());
    item.setUnbilledExpenseAmount(row.unbilledExpenseAmount());
    item.setUnbilledTimeCount(row.unbilledTimeCount());
    item.setUnbilledExpenseCount(row.unbilledExpenseCount());

    boolean hasIssues = !prereqCheck.passed();
    String issueReason = null;
    boolean onlyLockedWork =
        row.lockedMatterNames() != null
            && row.unbilledTimeCount() == 0
            && row.unbilledExpenseCount() == 0;
    if (hasIssues) {
      item.markExcluded();
      issueReason =
          prereqCheck.violations().stream()
              .map(PrerequisiteViolation::message)
              .collect(Collectors.joining("; "));
      item.setFailureReason(issueReason);
    } else if (onlyLockedWork) {
      // Founder ruling 2026-11-29: the client's only unbilled work is on CLOSED / ARCHIVED
      // matters — skipped, with the same reason generation gives.
      hasIssues = true;
      issueReason = lockedMattersSkipReason(row.lockedMatterNames());
      item.excludeForLockedMatters(issueReason);
    } else if (row.lockedMatterNames() != null) {
      // Part of the client's work is on CLOSED / ARCHIVED matters: billed without it, noted.
      item.setFailureReason(lockedMattersPartialNote(row.lockedMatterNames()));
    }

    item = billingRunItemRepository.save(item);

    createEntrySelections(
        item.getId(),
        row.clientId(),
        run.getPeriodFrom(),
        run.getPeriodTo(),
        run.getCurrency(),
        run.isIncludeExpenses());

    BigDecimal itemTotal =
        (row.unbilledTimeAmount() != null ? row.unbilledTimeAmount() : BigDecimal.ZERO)
            .add(
                row.unbilledExpenseAmount() != null
                    ? row.unbilledExpenseAmount()
                    : BigDecimal.ZERO);

    var response =
        new BillingRunItemResponse(
            item.getId(),
            row.clientId(),
            row.clientName(),
            item.getStatus(),
            row.unbilledTimeAmount() != null ? row.unbilledTimeAmount() : BigDecimal.ZERO,
            row.unbilledExpenseAmount() != null ? row.unbilledExpenseAmount() : BigDecimal.ZERO,
            row.unbilledTimeCount(),
            row.unbilledExpenseCount(),
            itemTotal,
            hasIssues,
            issueReason,
            null,
            item.getFailureReason(),
            isLockedMattersOnly(item));

    return new PreviewItemResult(response, hasIssues, itemTotal);
  }

  private record ClientDiscoveryRow(
      UUID clientId,
      String clientName,
      int unbilledTimeCount,
      BigDecimal unbilledTimeAmount,
      int unbilledExpenseCount,
      BigDecimal unbilledExpenseAmount,
      String lockedMatterNames) {}

  @SuppressWarnings("unchecked")
  private List<ClientDiscoveryRow> discoverCustomers(
      List<UUID> customerIds, LocalDate periodFrom, LocalDate periodTo, String currency) {
    String customerFilterClause;
    if (customerIds != null) {
      customerFilterClause = "WHERE c.lifecycle_status = 'ACTIVE' AND c.id IN :customerIds";
    } else {
      customerFilterClause = "WHERE c.lifecycle_status = 'ACTIVE'";
    }

    // OBS-2104b: rewrote the query as a set of per-customer CTEs (one per source table)
    // so the SUMs are not multiplied by the cross-product of sibling LEFT JOIN cardinalities.
    //
    // Previously the query flat-joined customers→customer_projects→projects then LEFT JOINed
    // tasks, time_entries, expenses, legal_disbursements all hanging off projects. For a
    // matter with N tasks and 1 disbursement, the disbursement row appeared N times in the
    // join product, so SUM(ld.amount + ld.vat_amount) returned `tasks_count × actual`.
    // COUNT(DISTINCT) hid the bug for the count columns; only the SUMs were inflated.
    //
    // Each CTE aggregates one source table per customer in isolation (own GROUP BY), so the
    // final SELECT joins one row per customer per source — no row multiplication possible.
    //
    // OBS-2104 invariants preserved:
    // (1) time_entries.billing_rate_currency NULL is treated as eligible (no rate card yet).
    // (2) legal_disbursements gated by billing_status='UNBILLED' AND approval_status='APPROVED'
    //     and amount billed = amount + COALESCE(vat_amount, 0).
    String sql =
        """
        WITH customer_filter AS (
            SELECT c.id AS customer_id, c.name AS customer_name
            FROM customers c
            %s
        ),
        time_agg AS (
            SELECT cp.customer_id,
                   COUNT(DISTINCT te.id) AS time_count,
                   COALESCE(SUM((te.duration_minutes / 60.0) * COALESCE(te.billing_rate_snapshot, 0)), 0) AS time_amount
            FROM customer_projects cp
            JOIN projects p ON p.id = cp.project_id AND p.status NOT IN ('CLOSED', 'ARCHIVED')
            JOIN tasks t ON t.project_id = cp.project_id
            JOIN time_entries te ON te.task_id = t.id
            WHERE te.billable = true
              AND te.invoice_id IS NULL
              AND (te.billing_rate_currency = :currency OR te.billing_rate_currency IS NULL)
              AND te.date >= :periodFrom
              AND te.date <= :periodTo
            GROUP BY cp.customer_id
        ),
        expense_agg AS (
            SELECT cp.customer_id,
                   COUNT(DISTINCT e.id) AS expense_count,
                   COALESCE(SUM(e.amount * (1 + COALESCE(e.markup_percent, 0) / 100.0)), 0) AS expense_amount
            FROM customer_projects cp
            JOIN projects p ON p.id = cp.project_id AND p.status NOT IN ('CLOSED', 'ARCHIVED')
            JOIN expenses e ON e.project_id = cp.project_id
            WHERE e.billable = true
              AND e.invoice_id IS NULL
              AND e.currency = :currency
              AND e.date >= :periodFrom
              AND e.date <= :periodTo
            GROUP BY cp.customer_id
        ),
        disbursement_agg AS (
            SELECT cp.customer_id,
                   COUNT(DISTINCT ld.id) AS disbursement_count,
                   COALESCE(SUM(ld.amount + COALESCE(ld.vat_amount, 0)), 0) AS disbursement_amount
            FROM customer_projects cp
            JOIN projects p ON p.id = cp.project_id AND p.status NOT IN ('CLOSED', 'ARCHIVED')
            JOIN legal_disbursements ld ON ld.project_id = cp.project_id
            WHERE ld.billing_status = 'UNBILLED'
              AND ld.approval_status = 'APPROVED'
              AND ld.incurred_date >= :periodFrom
              AND ld.incurred_date <= :periodTo
            GROUP BY cp.customer_id
        ),
        locked_agg AS (
            -- Founder ruling 2026-11-29: CLOSED / ARCHIVED matters are not billed. The names of a
            -- client's locked matters that have otherwise-eligible unbilled work, for the item note.
            SELECT lm.customer_id,
                   STRING_AGG(DISTINCT lm.matter_name, ', ' ORDER BY lm.matter_name) AS locked_matter_names
            FROM (
                SELECT cp.customer_id, p.name AS matter_name
                FROM customer_projects cp
                JOIN projects p ON p.id = cp.project_id AND p.status IN ('CLOSED', 'ARCHIVED')
                JOIN tasks t ON t.project_id = cp.project_id
                JOIN time_entries te ON te.task_id = t.id
                WHERE te.billable = true
                  AND te.invoice_id IS NULL
                  AND (te.billing_rate_currency = :currency OR te.billing_rate_currency IS NULL)
                  AND te.date >= :periodFrom
                  AND te.date <= :periodTo
                UNION
                SELECT cp.customer_id, p.name
                FROM customer_projects cp
                JOIN projects p ON p.id = cp.project_id AND p.status IN ('CLOSED', 'ARCHIVED')
                JOIN expenses e ON e.project_id = cp.project_id
                WHERE e.billable = true
                  AND e.invoice_id IS NULL
                  AND e.currency = :currency
                  AND e.date >= :periodFrom
                  AND e.date <= :periodTo
                UNION
                SELECT cp.customer_id, p.name
                FROM customer_projects cp
                JOIN projects p ON p.id = cp.project_id AND p.status IN ('CLOSED', 'ARCHIVED')
                JOIN legal_disbursements ld ON ld.project_id = cp.project_id
                WHERE ld.billing_status = 'UNBILLED'
                  AND ld.approval_status = 'APPROVED'
                  AND ld.incurred_date >= :periodFrom
                  AND ld.incurred_date <= :periodTo
            ) lm
            GROUP BY lm.customer_id
        )
        SELECT
            cf.customer_id AS customer_id,
            cf.customer_name AS customer_name,
            COALESCE(ta.time_count, 0) AS unbilled_time_count,
            COALESCE(ta.time_amount, 0) AS unbilled_time_amount,
            (COALESCE(ea.expense_count, 0) + COALESCE(da.disbursement_count, 0)) AS unbilled_expense_count,
            (COALESCE(ea.expense_amount, 0) + COALESCE(da.disbursement_amount, 0)) AS unbilled_expense_amount,
            la.locked_matter_names AS locked_matter_names
        FROM customer_filter cf
        LEFT JOIN time_agg ta ON ta.customer_id = cf.customer_id
        LEFT JOIN expense_agg ea ON ea.customer_id = cf.customer_id
        LEFT JOIN disbursement_agg da ON da.customer_id = cf.customer_id
        LEFT JOIN locked_agg la ON la.customer_id = cf.customer_id
        WHERE COALESCE(ta.time_count, 0) > 0
           OR COALESCE(ea.expense_count, 0) > 0
           OR COALESCE(da.disbursement_count, 0) > 0
           OR la.locked_matter_names IS NOT NULL
        ORDER BY cf.customer_name
        """
            .formatted(customerFilterClause);

    var query =
        entityManager
            .createNativeQuery(sql, Tuple.class)
            .setParameter("currency", currency)
            .setParameter("periodFrom", periodFrom)
            .setParameter("periodTo", periodTo);

    if (customerIds != null) {
      query.setParameter("customerIds", customerIds);
    }

    List<Tuple> rows = query.getResultList();
    return rows.stream().map(this::toDiscoveryRow).toList();
  }

  private ClientDiscoveryRow toDiscoveryRow(Tuple row) {
    return new ClientDiscoveryRow(
        row.get("customer_id", UUID.class),
        row.get("customer_name", String.class),
        ((Number) row.get("unbilled_time_count")).intValue(),
        row.get("unbilled_time_amount", BigDecimal.class),
        ((Number) row.get("unbilled_expense_count")).intValue(),
        row.get("unbilled_expense_amount", BigDecimal.class),
        row.get("locked_matter_names", String.class));
  }

  @SuppressWarnings("unchecked")
  private void createEntrySelections(
      UUID billingRunItemId,
      UUID customerId,
      LocalDate periodFrom,
      LocalDate periodTo,
      String currency,
      boolean includeExpenses) {
    // OBS-2104: include NULL-currency time entries (no rate card snapshotted) so they
    // remain selectable in the wizard. Mirrors the loosened filter in discoverCustomers().
    String timeSql =
        """
        SELECT te.id
        FROM time_entries te
        JOIN tasks t ON te.task_id = t.id
        JOIN projects p ON t.project_id = p.id
        JOIN customer_projects cp ON cp.project_id = p.id
        WHERE cp.customer_id = :customerId
          AND p.status NOT IN ('CLOSED', 'ARCHIVED')
          AND te.billable = true
          AND te.invoice_id IS NULL
          AND (te.billing_rate_currency = :currency OR te.billing_rate_currency IS NULL)
          AND te.date >= :periodFrom
          AND te.date <= :periodTo
        """;

    List<UUID> timeEntryIds =
        ((List<Tuple>)
                entityManager
                    .createNativeQuery(timeSql, Tuple.class)
                    .setParameter("customerId", customerId)
                    .setParameter("currency", currency)
                    .setParameter("periodFrom", periodFrom)
                    .setParameter("periodTo", periodTo)
                    .getResultList())
            .stream().map(t -> t.get("id", UUID.class)).toList();

    List<BillingRunEntrySelection> selections = new ArrayList<>();
    for (UUID entryId : timeEntryIds) {
      selections.add(new BillingRunEntrySelection(billingRunItemId, EntryType.TIME_ENTRY, entryId));
    }

    if (includeExpenses) {
      String expenseSql =
          """
          SELECT e.id
          FROM expenses e
          JOIN projects p ON e.project_id = p.id
          JOIN customer_projects cp ON cp.project_id = p.id
          WHERE cp.customer_id = :customerId
            AND p.status NOT IN ('CLOSED', 'ARCHIVED')
            AND e.billable = true
            AND e.invoice_id IS NULL
            AND e.currency = :currency
            AND e.date >= :periodFrom
            AND e.date <= :periodTo
          """;

      List<UUID> expenseIds =
          ((List<Tuple>)
                  entityManager
                      .createNativeQuery(expenseSql, Tuple.class)
                      .setParameter("customerId", customerId)
                      .setParameter("currency", currency)
                      .setParameter("periodFrom", periodFrom)
                      .setParameter("periodTo", periodTo)
                      .getResultList())
              .stream().map(t -> t.get("id", UUID.class)).toList();

      for (UUID entryId : expenseIds) {
        selections.add(new BillingRunEntrySelection(billingRunItemId, EntryType.EXPENSE, entryId));
      }
    }

    // OBS-2104c — persist approved-and-unbilled legal disbursements as cherry-pickable lines so
    // step 3 of the wizard can render them in a dedicated Disbursements section. Mirrors the
    // gating in discoverCustomers() so the same set of disbursements that contributes to the
    // step-2 unbilled total surfaces in step 3 (UNBILLED + APPROVED + within period). Gated on
    // includeExpenses (the wizard's existing toggle for non-time chargeables) so a time-only run
    // skips disbursements as well. The query is harmless (returns empty) when no disbursements
    // exist;
    // legal_disbursements is part of the tenant baseline.
    if (includeExpenses) {
      String disbursementSql =
          """
          SELECT ld.id
          FROM legal_disbursements ld
          JOIN customer_projects cp ON cp.project_id = ld.project_id
          JOIN projects p ON p.id = ld.project_id
          WHERE cp.customer_id = :customerId
            AND p.status NOT IN ('CLOSED', 'ARCHIVED')
            AND ld.billing_status = 'UNBILLED'
            AND ld.approval_status = 'APPROVED'
            AND ld.incurred_date >= :periodFrom
            AND ld.incurred_date <= :periodTo
          """;

      List<UUID> disbursementIds =
          ((List<Tuple>)
                  entityManager
                      .createNativeQuery(disbursementSql, Tuple.class)
                      .setParameter("customerId", customerId)
                      .setParameter("periodFrom", periodFrom)
                      .setParameter("periodTo", periodTo)
                      .getResultList())
              .stream().map(t -> t.get("id", UUID.class)).toList();

      for (UUID entryId : disbursementIds) {
        selections.add(
            new BillingRunEntrySelection(billingRunItemId, EntryType.LEGAL_DISBURSEMENT, entryId));
      }
    }

    if (!selections.isEmpty()) {
      billingRunEntrySelectionRepository.saveAll(selections);
    }
  }

  BillingRunItemResponse toItemResponse(BillingRunItem item, Map<UUID, Customer> customerMap) {
    var customer = customerMap.get(item.getCustomerId());
    String customerName = customer != null ? customer.getName() : "Unknown";

    BigDecimal timeAmount =
        item.getUnbilledTimeAmount() != null ? item.getUnbilledTimeAmount() : BigDecimal.ZERO;
    BigDecimal expenseAmount =
        item.getUnbilledExpenseAmount() != null ? item.getUnbilledExpenseAmount() : BigDecimal.ZERO;
    BigDecimal totalAmount = timeAmount.add(expenseAmount);

    boolean hasIssues = item.getStatus() == BillingRunItemStatus.EXCLUDED;

    return new BillingRunItemResponse(
        item.getId(),
        item.getCustomerId(),
        customerName,
        item.getStatus(),
        timeAmount,
        expenseAmount,
        item.getUnbilledTimeCount() != null ? item.getUnbilledTimeCount() : 0,
        item.getUnbilledExpenseCount() != null ? item.getUnbilledExpenseCount() : 0,
        totalAmount,
        hasIssues,
        item.getFailureReason(),
        item.getInvoiceId(),
        item.getFailureReason(),
        isLockedMattersOnly(item));
  }
}
