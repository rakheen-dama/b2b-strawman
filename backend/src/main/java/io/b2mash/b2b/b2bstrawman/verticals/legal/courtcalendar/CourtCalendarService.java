package io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar;

import io.b2mash.b2b.b2bstrawman.audit.AuditDeltaBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.event.CourtDateCancelledEvent;
import io.b2mash.b2b.b2bstrawman.event.CourtDateScheduledEvent;
import io.b2mash.b2b.b2bstrawman.exception.EntityNoun;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.ProjectLifecycleGuard;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CourtCalendarService {

  private static final String MODULE_ID = "court_calendar";

  private static final Set<String> VALID_DATE_TYPES =
      Set.of(
          "HEARING",
          "TRIAL",
          "MOTION",
          "MEDIATION",
          "ARBITRATION",
          "PRE_TRIAL",
          "CASE_MANAGEMENT",
          "TAXATION",
          "OTHER");

  private static final String SCHEDULED = "SCHEDULED";
  private static final String POSTPONED = "POSTPONED";
  private static final String HEARD = "HEARD";

  /**
   * D-135(b): what a refused court-date write on a CLOSED / ARCHIVED matter tells the user to do
   * after reopening / restoring it ("This matter is closed. Reopen it to change court dates.").
   */
  static final String CLOSED_MATTER_CHANGE = "change court dates";

  /**
   * Open court-date statuses — what the {@code NO_OPEN_COURT_DATES} closure gate counts (from today
   * on) and what an override close cancels. One list so the two cannot drift.
   */
  public static final List<String> OPEN_STATUSES = List.of(SCHEDULED, POSTPONED);

  /** The reason (stored as the outcome) on a court date an override close cancelled. */
  public static final String MATTER_CLOSED_REASON = "Matter closed";

  private static final Map<String, Set<String>> ALLOWED_TRANSITIONS =
      Map.of(
          "SCHEDULED", Set.of("POSTPONED", "HEARD", "CANCELLED"),
          "POSTPONED", Set.of("HEARD", "CANCELLED"));

  private final CourtDateRepository courtDateRepository;
  private final PrescriptionTrackerRepository prescriptionTrackerRepository;
  private final VerticalModuleGuard moduleGuard;
  private final ProjectRepository projectRepository;
  private final CustomerRepository customerRepository;
  private final AuditService auditService;
  private final Clock clock;
  private final ApplicationEventPublisher eventPublisher;
  private final MemberNameResolver memberNameResolver;
  private final ProjectLifecycleGuard projectLifecycleGuard;

  public CourtCalendarService(
      CourtDateRepository courtDateRepository,
      PrescriptionTrackerRepository prescriptionTrackerRepository,
      VerticalModuleGuard moduleGuard,
      ProjectRepository projectRepository,
      CustomerRepository customerRepository,
      AuditService auditService,
      Clock clock,
      ApplicationEventPublisher eventPublisher,
      MemberNameResolver memberNameResolver,
      ProjectLifecycleGuard projectLifecycleGuard) {
    this.courtDateRepository = courtDateRepository;
    this.prescriptionTrackerRepository = prescriptionTrackerRepository;
    this.moduleGuard = moduleGuard;
    this.projectRepository = projectRepository;
    this.customerRepository = customerRepository;
    this.auditService = auditService;
    this.clock = clock;
    this.eventPublisher = eventPublisher;
    this.memberNameResolver = memberNameResolver;
    this.projectLifecycleGuard = projectLifecycleGuard;
  }

  // --- DTO Records ---

  public record CreateCourtDateRequest(
      @NotNull UUID matterId,
      @NotBlank String dateType,
      @NotNull LocalDate scheduledDate,
      LocalTime scheduledTime,
      @NotBlank String courtName,
      String courtReference,
      String judgeMagistrate,
      String description,
      Integer reminderDays) {}

  public record UpdateCourtDateRequest(
      @NotBlank String dateType,
      @NotNull LocalDate scheduledDate,
      LocalTime scheduledTime,
      @NotBlank String courtName,
      String courtReference,
      String judgeMagistrate,
      String description,
      Integer reminderDays) {}

  public record CourtDateResponse(
      UUID id,
      UUID matterId,
      String matterName,
      UUID clientId,
      String clientName,
      String dateType,
      LocalDate scheduledDate,
      LocalTime scheduledTime,
      String courtName,
      String courtReference,
      String judgeMagistrate,
      String description,
      String status,
      String outcome,
      String statusBeforeOutcome,
      int reminderDays,
      UUID createdBy,
      Instant createdAt,
      Instant updatedAt) {}

  public record PostponeRequest(@NotNull LocalDate newDate, String reason) {}

  public record CancelRequest(String reason) {}

  public record OutcomeRequest(@NotBlank String outcome) {}

  public record CourtDateFilters(
      LocalDate dateFrom,
      LocalDate dateTo,
      String dateType,
      String status,
      UUID customerId,
      UUID projectId) {}

  public record UpcomingCourtDateItem(
      UUID id,
      UUID matterId,
      String matterName,
      String dateType,
      LocalDate scheduledDate,
      String courtName,
      String status,
      long daysUntil) {}

  public record UpcomingPrescriptionWarningItem(
      UUID id,
      UUID matterId,
      String matterName,
      String prescriptionType,
      LocalDate prescriptionDate,
      String status,
      long daysUntil) {}

  public record UpcomingResponse(
      List<UpcomingCourtDateItem> courtDates,
      List<UpcomingPrescriptionWarningItem> prescriptionWarnings) {}

  // --- Service Methods ---

  @Transactional
  public CourtDateResponse createCourtDate(CreateCourtDateRequest request, UUID memberId) {
    moduleGuard.requireModule(MODULE_ID);
    // The guard reads the matter status FOR KEY SHARE (404 if absent) before anything else.
    requireMatterNotClosed(request.matterId());

    var project =
        projectRepository
            .findById(request.matterId())
            .orElseThrow(
                () -> new ResourceNotFoundException(EntityNoun.MATTER, request.matterId()));

    validateDateType(request.dateType());

    int reminderDays = request.reminderDays() != null ? request.reminderDays() : 7;

    var courtDate =
        new CourtDate(
            request.matterId(),
            project.getCustomerId(),
            request.dateType(),
            request.scheduledDate(),
            request.scheduledTime(),
            request.courtName(),
            request.courtReference(),
            request.judgeMagistrate(),
            request.description(),
            reminderDays,
            memberId);

    var saved = courtDateRepository.save(courtDate);

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("court_date.created")
            .entityType("court_date")
            .entityId(saved.getId())
            .details(
                Map.of(
                    "project_id", saved.getProjectId().toString(),
                    "date_type", saved.getDateType(),
                    "scheduled_date", saved.getScheduledDate().toString(),
                    "court_name", saved.getCourtName()))
            .build());

    publishScheduled(saved, memberId);

    return toResponse(saved);
  }

  @Transactional
  public CourtDateResponse updateCourtDate(UUID id, UpdateCourtDateRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    var courtDate =
        courtDateRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("CourtDate", id));
    requireMatterNotClosed(courtDate.getProjectId());

    requireMutableState(courtDate);
    validateDateType(request.dateType());

    var portalFieldsBefore = PortalFields.of(courtDate);

    courtDate.setDateType(request.dateType());
    courtDate.setScheduledDate(request.scheduledDate());
    courtDate.setScheduledTime(request.scheduledTime());
    courtDate.setCourtName(request.courtName());
    courtDate.setCourtReference(request.courtReference());
    courtDate.setJudgeMagistrate(request.judgeMagistrate());
    courtDate.setDescription(request.description());
    if (request.reminderDays() != null) {
      courtDate.setReminderDays(request.reminderDays());
    }
    courtDate.setUpdatedAt(Instant.now());

    var saved = courtDateRepository.save(courtDate);

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("court_date.updated")
            .entityType("court_date")
            .entityId(saved.getId())
            .details(
                Map.of(
                    "date_type", saved.getDateType(),
                    "scheduled_date", saved.getScheduledDate().toString(),
                    "court_name", saved.getCourtName()))
            .build());

    // Only a SCHEDULED row is a live portal deadline (a POSTPONED original was removed from the
    // portal by the postpone — D5), and only the portal-visible fields matter.
    if (SCHEDULED.equals(saved.getStatus()) && !portalFieldsBefore.equals(PortalFields.of(saved))) {
      publishScheduled(saved, RequestScopes.requireMemberId());
    }

    return toResponse(saved);
  }

  @Transactional
  public CourtDateResponse postponeCourtDate(UUID id, PostponeRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    var original =
        courtDateRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("CourtDate", id));
    requireMatterNotClosed(original.getProjectId());

    validateTransition(original.getStatus(), "POSTPONED");

    // 1. Mark original as POSTPONED (keep original date)
    original.setStatus("POSTPONED");
    if (request.reason() != null && !request.reason().isBlank()) {
      original.setOutcome("Postponed: " + request.reason());
    }
    original.setUpdatedAt(Instant.now());
    courtDateRepository.save(original);

    // 2. Create new SCHEDULED entry with the new date
    var newCourtDate =
        new CourtDate(
            original.getProjectId(),
            original.getCustomerId(),
            original.getDateType(),
            request.newDate(),
            original.getScheduledTime(),
            original.getCourtName(),
            original.getCourtReference(),
            original.getJudgeMagistrate(),
            "Rescheduled from " + original.getScheduledDate(),
            original.getReminderDays(),
            original.getCreatedBy());

    var saved = courtDateRepository.save(newCourtDate);

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("court_date.postponed")
            .entityType("court_date")
            .entityId(original.getId())
            .details(
                Map.of(
                    "new_date",
                    request.newDate().toString(),
                    "reason",
                    request.reason() != null ? request.reason() : "",
                    "new_entry_id",
                    saved.getId().toString()))
            .build());

    UUID actorId = RequestScopes.requireMemberId();
    publishCancelled(original, "POSTPONED", actorId);
    publishScheduled(saved, actorId);

    return toResponse(saved);
  }

  @Transactional
  public CourtDateResponse cancelCourtDate(UUID id, CancelRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    var courtDate =
        courtDateRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("CourtDate", id));
    requireMatterNotClosed(courtDate.getProjectId());

    validateTransition(courtDate.getStatus(), "CANCELLED");
    // A POSTPONED original is no longer a portal deadline (D5) — its cancel publishes nothing, so
    // it does not come back as Cancelled next to the rescheduled row (mirrors recordOutcome).
    boolean wasScheduled = SCHEDULED.equals(courtDate.getStatus());

    courtDate.setStatus("CANCELLED");
    if (request.reason() != null) {
      courtDate.setOutcome(request.reason());
    }
    courtDate.setUpdatedAt(Instant.now());

    var saved = courtDateRepository.save(courtDate);

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("court_date.cancelled")
            .entityType("court_date")
            .entityId(saved.getId())
            .details(Map.of("reason", request.reason() != null ? request.reason() : ""))
            .build());

    if (wasScheduled) {
      publishCancelled(saved, "CANCELLED", RequestScopes.requireMemberId());
    }

    return toResponse(saved);
  }

  /**
   * Founder ruling 2026-11-29: an override close cancels the matter's open court dates — exactly
   * the set {@code NO_OPEN_COURT_DATES} counts ({@link #OPEN_STATUSES}, dated today or later) —
   * with the reason "Matter closed", the same state change and portal event as {@link
   * #cancelCourtDate}. Returns the cancelled ids; the caller writes the per-entry audit rows, which
   * carry the closure log id.
   *
   * <p>Called only from {@code MatterClosureService.performClose}, inside its transaction ({@code
   * MANDATORY}) while it holds the matter {@code FOR UPDATE}. It therefore skips {@link
   * ProjectLifecycleGuard#requireNotClosed}: the close is what makes the matter CLOSED, and the
   * lock already excludes every concurrent court-date write. The public guard is unchanged.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public List<UUID> cancelOpenCourtDatesOnOverrideClose(UUID matterId, UUID actorId) {
    var open =
        courtDateRepository.findByProjectIdAndStatusInAndScheduledDateGreaterThanEqual(
            matterId, OPEN_STATUSES, LocalDate.now(clock));
    for (var courtDate : open) {
      // As in cancelCourtDate: a POSTPONED original is no longer a portal deadline (D5).
      boolean wasScheduled = SCHEDULED.equals(courtDate.getStatus());
      courtDate.setStatus("CANCELLED");
      courtDate.setOutcome(MATTER_CLOSED_REASON);
      courtDate.setUpdatedAt(Instant.now());
      courtDateRepository.save(courtDate);
      if (wasScheduled) {
        publishCancelled(courtDate, "CANCELLED", actorId);
      }
    }
    return open.stream().map(CourtDate::getId).toList();
  }

  @Transactional
  public CourtDateResponse recordOutcome(UUID id, OutcomeRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    var courtDate =
        courtDateRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("CourtDate", id));
    requireMatterNotClosed(courtDate.getProjectId());

    validateTransition(courtDate.getStatus(), HEARD);
    // A POSTPONED original is no longer a portal deadline — its outcome publishes nothing (R6.4).
    boolean wasScheduled = SCHEDULED.equals(courtDate.getStatus());

    // D-132: remembered so a reopen can return to it (a postponed original stays POSTPONED), and
    // D-135(c): with the outcome it overwrites (a postponed original's "Postponed: reason").
    courtDate.setStatusBeforeOutcome(courtDate.getStatus());
    courtDate.setOutcomeBeforeOutcome(courtDate.getOutcome());
    courtDate.setStatus(HEARD);
    courtDate.setOutcome(request.outcome());
    courtDate.setUpdatedAt(Instant.now());

    var saved = courtDateRepository.save(courtDate);

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("court_date.outcome_recorded")
            .entityType("court_date")
            .entityId(saved.getId())
            .details(Map.of("outcome", request.outcome()))
            .build());

    if (wasScheduled) {
      publishScheduled(saved, RequestScopes.requireMemberId());
    }

    return toResponse(saved);
  }

  /**
   * D-132: corrects the recorded outcome of a HEARD court date. The status stays HEARD and nothing
   * is published — the portal row (COMPLETED, or none for a postponed original) is unchanged, and
   * the outcome is firm-only (B10). Audited with the old and the new text; the same text is a
   * no-op.
   */
  @Transactional
  public CourtDateResponse editOutcome(UUID id, OutcomeRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    var courtDate =
        courtDateRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("CourtDate", id));
    requireMatterNotClosed(courtDate.getProjectId());

    requireRecordedOutcome(courtDate);
    String previous = courtDate.getOutcome();
    if (request.outcome().equals(previous)) {
      return toResponse(courtDate);
    }

    courtDate.setOutcome(request.outcome());
    courtDate.setUpdatedAt(Instant.now(clock));
    var saved = courtDateRepository.save(courtDate);

    var details = new LinkedHashMap<String, Object>();
    details.putAll(new AuditDeltaBuilder().track("outcome", previous, request.outcome()).build());
    details.put("project_id", saved.getProjectId().toString());
    auditService.log(
        AuditEventBuilder.builder()
            .eventType("court_date.outcome_updated")
            .entityType("court_date")
            .entityId(saved.getId())
            .details(details)
            .build());

    return toResponse(saved);
  }

  /**
   * D-132: undoes a recorded outcome. The court date returns to the status it had when the outcome
   * was recorded ({@code statusBeforeOutcome}): SCHEDULED, or POSTPONED for a postponed original —
   * its replacement exists, so it must not come back as a live date. An outcome whose prior status
   * is unknown (recorded before tenant V38 and not provable from the audit trail) is refused, never
   * guessed. The outcome goes back to the one it replaced ({@code outcomeBeforeOutcome}, D-135(c)):
   * a postponed original's "Postponed: reason", otherwise none (the audit keeps the removed one).
   * Nothing else the outcome did is undone.
   *
   * <p>Portal: SCHEDULED publishes {@link CourtDateScheduledEvent}, so the row goes from COMPLETED
   * back to its derived status; POSTPONED publishes the postpone's {@link CourtDateCancelledEvent}
   * (reason POSTPONED), which deletes the original's row exactly as the postpone did (B4).
   */
  @Transactional
  public CourtDateResponse reopenCourtDate(UUID id) {
    moduleGuard.requireModule(MODULE_ID);

    var courtDate =
        courtDateRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("CourtDate", id));
    requireMatterNotClosed(courtDate.getProjectId());

    requireRecordedOutcome(courtDate);
    String reopenTo = courtDate.getStatusBeforeOutcome();
    if (!SCHEDULED.equals(reopenTo) && !POSTPONED.equals(reopenTo)) {
      throw new InvalidStateException(
          "Cannot reopen this court date",
          "The status this court date had before its outcome was recorded is not known, so it"
              + " cannot be reopened. Edit the outcome instead.");
    }
    String previousOutcome = courtDate.getOutcome();
    String restoredOutcome = courtDate.getOutcomeBeforeOutcome();

    courtDate.setStatus(reopenTo);
    courtDate.setOutcome(restoredOutcome);
    courtDate.setStatusBeforeOutcome(null);
    courtDate.setOutcomeBeforeOutcome(null);
    courtDate.setUpdatedAt(Instant.now(clock));
    var saved = courtDateRepository.save(courtDate);

    var details = new LinkedHashMap<String, Object>();
    details.putAll(
        new AuditDeltaBuilder()
            .track("status", HEARD, reopenTo)
            .track("outcome", previousOutcome, restoredOutcome)
            .build());
    details.put("project_id", saved.getProjectId().toString());
    auditService.log(
        AuditEventBuilder.builder()
            .eventType("court_date.reopened")
            .entityType("court_date")
            .entityId(saved.getId())
            .details(details)
            .build());

    UUID actorId = RequestScopes.requireMemberId();
    if (SCHEDULED.equals(reopenTo)) {
      publishScheduled(saved, actorId);
    } else {
      publishCancelled(saved, POSTPONED, actorId);
    }

    return toResponse(saved);
  }

  @Transactional(readOnly = true)
  public Page<CourtDateResponse> list(CourtDateFilters filters, Pageable pageable) {
    moduleGuard.requireModule(MODULE_ID);

    var page =
        courtDateRepository.findByFilters(
            filters.dateFrom(),
            filters.dateTo(),
            filters.dateType(),
            filters.status(),
            filters.customerId(),
            filters.projectId(),
            pageable);

    // Batch-fetch projects and customers to avoid N+1 queries
    var projectIds =
        page.getContent().stream().map(CourtDate::getProjectId).collect(Collectors.toSet());
    var customerIds =
        page.getContent().stream().map(CourtDate::getCustomerId).collect(Collectors.toSet());

    var projectMap =
        projectIds.isEmpty()
            ? Map.<UUID, io.b2mash.b2b.b2bstrawman.project.Project>of()
            : projectRepository.findByIdIn(projectIds).stream()
                .collect(
                    Collectors.toMap(
                        io.b2mash.b2b.b2bstrawman.project.Project::getId, Function.identity()));

    var customerMap =
        customerIds.isEmpty()
            ? Map.<UUID, io.b2mash.b2b.b2bstrawman.customer.Customer>of()
            : customerRepository.findByIdIn(customerIds).stream()
                .collect(
                    Collectors.toMap(
                        io.b2mash.b2b.b2bstrawman.customer.Customer::getId, Function.identity()));

    return page.map(entity -> toResponse(entity, projectMap, customerMap));
  }

  @Transactional(readOnly = true)
  public CourtDateResponse getById(UUID id) {
    moduleGuard.requireModule(MODULE_ID);

    var courtDate =
        courtDateRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("CourtDate", id));

    return toResponse(courtDate);
  }

  private static final int UPCOMING_COURT_DATE_DAYS = 30;
  private static final int UPCOMING_PRESCRIPTION_DAYS = 90;

  @Transactional(readOnly = true)
  public UpcomingResponse getUpcoming() {
    moduleGuard.requireModule(MODULE_ID);

    var today = LocalDate.now(clock);

    // Upcoming court dates within lookahead window
    var rawCourtDates =
        courtDateRepository.findByStatusInAndScheduledDateBetween(
            List.of("SCHEDULED", "POSTPONED"), today, today.plusDays(UPCOMING_COURT_DATE_DAYS));

    // Prescription warnings within lookahead window
    var rawPrescriptions =
        prescriptionTrackerRepository.findByStatusInAndPrescriptionDateBetween(
            List.of("RUNNING", "WARNED"), today, today.plusDays(UPCOMING_PRESCRIPTION_DAYS));

    // Batch-fetch all referenced projects to avoid N+1
    var allProjectIds =
        Stream.concat(
                rawCourtDates.stream().map(CourtDate::getProjectId),
                rawPrescriptions.stream().map(PrescriptionTracker::getProjectId))
            .collect(Collectors.toSet());

    var projectMap =
        allProjectIds.isEmpty()
            ? Map.<UUID, io.b2mash.b2b.b2bstrawman.project.Project>of()
            : projectRepository.findByIdIn(allProjectIds).stream()
                .collect(
                    Collectors.toMap(
                        io.b2mash.b2b.b2bstrawman.project.Project::getId, Function.identity()));

    var courtDates =
        rawCourtDates.stream()
            .map(
                cd -> {
                  var project = projectMap.get(cd.getProjectId());
                  long daysUntil = ChronoUnit.DAYS.between(today, cd.getScheduledDate());
                  return new UpcomingCourtDateItem(
                      cd.getId(),
                      cd.getProjectId(),
                      project != null ? project.getName() : null,
                      cd.getDateType(),
                      cd.getScheduledDate(),
                      cd.getCourtName(),
                      cd.getStatus(),
                      daysUntil);
                })
            .toList();

    var prescriptionWarnings =
        rawPrescriptions.stream()
            .map(
                pt -> {
                  var project = projectMap.get(pt.getProjectId());
                  long daysUntil = ChronoUnit.DAYS.between(today, pt.getPrescriptionDate());
                  return new UpcomingPrescriptionWarningItem(
                      pt.getId(),
                      pt.getProjectId(),
                      project != null ? project.getName() : null,
                      pt.getPrescriptionType(),
                      pt.getPrescriptionDate(),
                      pt.getStatus(),
                      daysUntil);
                })
            .toList();

    return new UpcomingResponse(courtDates, prescriptionWarnings);
  }

  // --- Private Helpers ---

  private static final Set<String> TERMINAL_STATES = Set.of("HEARD", "CANCELLED");

  /**
   * D-135(b): no court-date write on a CLOSED or ARCHIVED matter — the user reopens (or restores)
   * the matter first. Runs before any other check and before anything is written (a postpone's
   * replacement row included), and holds the matter row FOR KEY SHARE until commit so a concurrent
   * closure cannot pass its NO_OPEN_COURT_DATES gate on a stale count.
   */
  private void requireMatterNotClosed(UUID matterId) {
    projectLifecycleGuard.requireNotClosed(matterId, CLOSED_MATTER_CHANGE);
  }

  private void requireMutableState(CourtDate courtDate) {
    if (TERMINAL_STATES.contains(courtDate.getStatus())) {
      throw new InvalidStateException(
          "Court date is in a terminal state",
          "Cannot modify a court date with status " + courtDate.getStatus());
    }
  }

  /** Edit outcome and reopen act on a court date with a recorded outcome only (D-132). */
  private void requireRecordedOutcome(CourtDate courtDate) {
    if (!HEARD.equals(courtDate.getStatus())) {
      throw new InvalidStateException(
          "Court date has no recorded outcome",
          "Only a court date with a recorded outcome can be corrected or reopened; this one is "
              + courtDate.getStatus());
    }
  }

  private void validateTransition(String currentStatus, String targetStatus) {
    var allowed = ALLOWED_TRANSITIONS.getOrDefault(currentStatus, Set.of());
    if (!allowed.contains(targetStatus)) {
      throw new InvalidStateException(
          "Invalid court date state transition",
          "Cannot transition from " + currentStatus + " to " + targetStatus);
    }
  }

  private void validateDateType(String dateType) {
    if (!VALID_DATE_TYPES.contains(dateType)) {
      throw new InvalidStateException(
          "Invalid date type",
          "Date type '" + dateType + "' is not valid. Valid types: " + VALID_DATE_TYPES);
    }
  }

  private CourtDateResponse toResponse(CourtDate entity) {
    String projectName = null;
    String customerName = null;

    var project = projectRepository.findById(entity.getProjectId()).orElse(null);
    if (project != null) {
      projectName = project.getName();
    }

    var customer = customerRepository.findById(entity.getCustomerId()).orElse(null);
    if (customer != null) {
      customerName = customer.getName();
    }

    return buildResponse(entity, projectName, customerName);
  }

  private CourtDateResponse toResponse(
      CourtDate entity,
      Map<UUID, io.b2mash.b2b.b2bstrawman.project.Project> projectMap,
      Map<UUID, io.b2mash.b2b.b2bstrawman.customer.Customer> customerMap) {
    var project = projectMap.get(entity.getProjectId());
    var customer = customerMap.get(entity.getCustomerId());
    return buildResponse(
        entity,
        project != null ? project.getName() : null,
        customer != null ? customer.getName() : null);
  }

  private CourtDateResponse buildResponse(
      CourtDate entity, String projectName, String customerName) {
    return new CourtDateResponse(
        entity.getId(),
        entity.getProjectId(),
        projectName,
        entity.getCustomerId(),
        customerName,
        entity.getDateType(),
        entity.getScheduledDate(),
        entity.getScheduledTime(),
        entity.getCourtName(),
        entity.getCourtReference(),
        entity.getJudgeMagistrate(),
        entity.getDescription(),
        entity.getStatus(),
        entity.getOutcome(),
        entity.getStatusBeforeOutcome(),
        entity.getReminderDays(),
        entity.getCreatedBy(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  // --- Portal deadline events (Phase 89 633B, ADR-363) ---

  /**
   * The court-date fields that reach the portal deadline row (label, due date, description). Firm-
   * only fields (time, judge, description, reminder days) are deliberately not part of it.
   */
  private record PortalFields(
      String dateType, LocalDate scheduledDate, String courtName, String courtReference) {
    static PortalFields of(CourtDate cd) {
      return new PortalFields(
          cd.getDateType(), cd.getScheduledDate(), cd.getCourtName(), cd.getCourtReference());
    }
  }

  /** Publishes {@link CourtDateScheduledEvent} — carries no judge, outcome or description (B10). */
  private void publishScheduled(CourtDate cd, UUID actorId) {
    eventPublisher.publishEvent(
        new CourtDateScheduledEvent(
            "court_date.scheduled",
            "court_date",
            cd.getId(),
            cd.getProjectId(),
            actorId,
            resolveActorName(actorId),
            RequestScopes.requireTenantId(),
            RequestScopes.requireOrgId(),
            Instant.now(),
            Map.of(
                "date_type", cd.getDateType(),
                "scheduled_date", cd.getScheduledDate().toString(),
                "court_name", nullToEmpty(cd.getCourtName()),
                "court_reference", nullToEmpty(cd.getCourtReference()),
                "status", cd.getStatus(),
                "project_id", cd.getProjectId().toString()),
            cd.getCustomerId(),
            cd.getDateType(),
            cd.getScheduledDate(),
            cd.getCourtName(),
            cd.getCourtReference(),
            cd.getStatus()));
  }

  /**
   * Publishes {@link CourtDateCancelledEvent}; {@code reasonLiteral} is a status literal, never the
   * user's reason text (stored in the firm-only outcome field — D1). Carries the same portal-safe
   * fields as {@link #publishScheduled} so a cancel can keep the portal row as CANCELLED (D-130).
   */
  private void publishCancelled(CourtDate cd, String reasonLiteral, UUID actorId) {
    eventPublisher.publishEvent(
        new CourtDateCancelledEvent(
            "court_date.cancelled",
            "court_date",
            cd.getId(),
            cd.getProjectId(),
            actorId,
            resolveActorName(actorId),
            RequestScopes.requireTenantId(),
            RequestScopes.requireOrgId(),
            Instant.now(),
            Map.of("reason", reasonLiteral, "project_id", cd.getProjectId().toString()),
            cd.getCustomerId(),
            reasonLiteral,
            cd.getDateType(),
            cd.getScheduledDate(),
            cd.getCourtName(),
            cd.getCourtReference()));
  }

  private String resolveActorName(UUID actorId) {
    return actorId != null ? memberNameResolver.resolveNameOrNull(actorId) : null;
  }

  private static String nullToEmpty(String s) {
    return s == null ? "" : s;
  }
}
