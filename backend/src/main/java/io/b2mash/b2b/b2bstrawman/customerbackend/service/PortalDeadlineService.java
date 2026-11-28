package io.b2mash.b2b.b2bstrawman.customerbackend.service;

import io.b2mash.b2b.b2bstrawman.customerbackend.dto.PortalDeadlineResponse;
import io.b2mash.b2b.b2bstrawman.customerbackend.model.PortalDeadlineStatus;
import io.b2mash.b2b.b2bstrawman.customerbackend.model.PortalDeadlineView;
import io.b2mash.b2b.b2bstrawman.customerbackend.repository.PortalDeadlineViewRepository;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Service backing the portal deadline endpoints (Epic 497A). Owns the module gate, default
 * date-range computation (today..today+60d, or today..today+N for {@code within=<N>d}; no lower
 * bound for the past-looking status filters, D-127), read-model queries, and response-record
 * mapping so the controller stays thin per CLAUDE.md controller discipline.
 *
 * <p>Status is derived at read time (G89-F71): every response carries {@link
 * PortalDeadlineStatus#effective} on {@code LocalDate.now(clock)}, and the {@code status} filter
 * matches the same rule, so a deadline that has entered the DUE_SOON window or passed reads so
 * without any re-sync.
 *
 * <p>Per ADR-254 ("portal surfaces hide disabled modules") a disabled {@code deadlines} module
 * surfaces as 404 (not 403) so a disabled vertical feature is indistinguishable from missing data.
 */
@Service
public class PortalDeadlineService {

  /**
   * Module ID guarding the customer-portal deadline view (Epic 497A, ADR-254/256). Distinct from
   * the firm-side {@code regulatory_deadlines} module in {@link
   * io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleRegistry}: this slug is owned here, not in
   * the registry, so it is a source-of-truth constant for vertical-profile slug validation.
   */
  public static final String MODULE_ID = "deadlines";

  /** Default list window when {@code to} is not supplied by the caller. */
  private static final int DEFAULT_LOOKAHEAD_DAYS = 60;

  /** Largest {@code within=<N>d} window a caller may ask for. */
  private static final int MAX_WITHIN_DAYS = 365;

  /** {@code within} is a whole number of days with a {@code d} suffix, e.g. {@code 14d}. */
  private static final Pattern WITHIN_PATTERN = Pattern.compile("([0-9]{1,3})d");

  /**
   * Status filters that look into the past (D-127): an overdue deadline is due before today, and a
   * completed or cancelled one usually is, so a default window starting at today would hide them.
   * With no {@code from} these filters have no lower date bound.
   */
  private static final Set<String> OPEN_LOWER_BOUND_STATUS_FILTERS =
      Set.of(
          PortalDeadlineStatus.OVERDUE,
          PortalDeadlineStatus.COMPLETED,
          PortalDeadlineStatus.CANCELLED);

  private static final Set<String> VALID_STATUS_FILTERS =
      Set.of(
          PortalDeadlineStatus.UPCOMING,
          PortalDeadlineStatus.DUE_SOON,
          PortalDeadlineStatus.OVERDUE,
          PortalDeadlineStatus.COMPLETED,
          PortalDeadlineStatus.CANCELLED);

  private final PortalDeadlineViewRepository deadlineRepo;
  private final VerticalModuleGuard moduleGuard;
  private final Clock clock;

  public PortalDeadlineService(
      PortalDeadlineViewRepository deadlineRepo, VerticalModuleGuard moduleGuard, Clock clock) {
    this.deadlineRepo = deadlineRepo;
    this.moduleGuard = moduleGuard;
    this.clock = clock;
  }

  /**
   * Lists deadlines visible to the authenticated portal contact's customer, ordered by due date.
   *
   * <ul>
   *   <li>Null {@code to} defaults to {@code today+60d}, or to {@code today+N} when {@code
   *       within=<N>d} is sent (N from 1 to 365, on the same SA-calendar today). The portal home
   *       card sends {@code within=14d}. {@code within} only moves the upper bound; the lower bound
   *       follows the rules below. Sending both {@code within} and {@code to} is a 400, as is a
   *       malformed or out-of-range {@code within}. A blank {@code within} counts as absent.
   *   <li>Null {@code from} defaults to {@code today} for "all statuses", {@code UPCOMING} and
   *       {@code DUE_SOON}. For {@code OVERDUE}, {@code COMPLETED} and {@code CANCELLED} it means
   *       no lower bound (D-127): those rows are mostly due before today, so a window starting at
   *       today would leave the Overdue filter always empty and hide every past completed or
   *       cancelled item.
   *   <li>An explicit {@code from} is always honoured; {@code from} after {@code to} is a 400.
   *   <li>Null {@code status} returns every status. A non-null {@code status} that is not one of
   *       the constrained values (case-insensitive) is rejected with 400 to avoid silently
   *       returning an empty list.
   * </ul>
   */
  public List<PortalDeadlineResponse> listForContact(
      LocalDate from, LocalDate to, String within, String status) {
    requireDeadlinesEnabled();
    LocalDate today = LocalDate.now(clock);
    String normalisedStatus = null;
    if (status != null && !status.isBlank()) {
      String upper = status.toUpperCase();
      if (!VALID_STATUS_FILTERS.contains(upper)) {
        throw new InvalidStateException(
            "Invalid status filter",
            "status must be one of UPCOMING, DUE_SOON, OVERDUE, COMPLETED, CANCELLED");
      }
      normalisedStatus = upper;
    }
    LocalDate effectiveFrom;
    if (from != null) {
      effectiveFrom = from;
    } else if (normalisedStatus != null
        && OPEN_LOWER_BOUND_STATUS_FILTERS.contains(normalisedStatus)) {
      effectiveFrom = null; // open-ended: the repository treats a null bound as unbounded
    } else {
      effectiveFrom = today;
    }
    Integer withinDays = parseWithinDays(within);
    if (withinDays != null && to != null) {
      throw new InvalidStateException("Invalid window", "Send either within or to, not both");
    }
    LocalDate effectiveTo =
        to != null ? to : today.plusDays(withinDays != null ? withinDays : DEFAULT_LOOKAHEAD_DAYS);
    if (effectiveFrom != null && effectiveFrom.isAfter(effectiveTo)) {
      throw new InvalidStateException("Invalid date range", "from must be on or before to");
    }
    UUID customerId = RequestScopes.requireCustomerId();
    return deadlineRepo
        .findByCustomer(customerId, effectiveFrom, effectiveTo, normalisedStatus, today)
        .stream()
        .map(v -> toResponse(v, today))
        .toList();
  }

  /**
   * Returns a single deadline identified by {@code (sourceEntity, id)}. Customer scoping happens in
   * the repo query — a portal contact for tenant A cannot read a tenant B deadline even by guessing
   * a valid pair, because the shared portal schema is keyed on {@code customer_id}.
   */
  public PortalDeadlineResponse getForContact(String sourceEntity, UUID id) {
    requireDeadlinesEnabled();
    UUID customerId = RequestScopes.requireCustomerId();
    LocalDate today = LocalDate.now(clock);
    return deadlineRepo
        .findByCustomerIdAndSourceEntityAndId(customerId, sourceEntity, id)
        .map(v -> toResponse(v, today))
        .orElseThrow(() -> new ResourceNotFoundException("Deadline", id));
  }

  /**
   * Parses {@code within=<N>d} into N. Null or blank → null (not sent); anything other than a whole
   * number of days from 1 to {@link #MAX_WITHIN_DAYS} with a {@code d} suffix → 400.
   */
  private static Integer parseWithinDays(String within) {
    if (within == null || within.isBlank()) {
      return null;
    }
    Matcher m = WITHIN_PATTERN.matcher(within);
    if (m.matches()) {
      int days = Integer.parseInt(m.group(1));
      if (days >= 1 && days <= MAX_WITHIN_DAYS) {
        return days;
      }
    }
    throw new InvalidStateException(
        "Invalid window", "within must be a whole number of days from 1d to 365d");
  }

  // ── Gates ─────────────────────────────────────────────────────────────

  private void requireDeadlinesEnabled() {
    if (!moduleGuard.isModuleEnabled(MODULE_ID)) {
      throw ResourceNotFoundException.withDetail(
          "Deadlines not available", "Deadline visibility is not available for this organization");
    }
  }

  /**
   * Maps a read-model row to the portal response with its <b>effective</b> status on {@code today}
   * (G89-F71): the status stored at sync time goes stale as the calendar moves, so only a terminal
   * one is kept.
   */
  private static PortalDeadlineResponse toResponse(PortalDeadlineView v, LocalDate today) {
    return new PortalDeadlineResponse(
        v.id(),
        v.sourceEntity(),
        v.deadlineType(),
        v.label(),
        v.dueDate(),
        PortalDeadlineStatus.effective(v.status(), v.dueDate(), today),
        v.descriptionSanitised(),
        v.matterId());
  }
}
