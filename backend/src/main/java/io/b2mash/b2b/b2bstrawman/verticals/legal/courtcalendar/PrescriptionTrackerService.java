package io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar;

import io.b2mash.b2b.b2bstrawman.audit.AuditEventBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.event.PrescriptionDeadlineClearedEvent;
import io.b2mash.b2b.b2bstrawman.event.PrescriptionDeadlineSetEvent;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrescriptionTrackerService {

  private static final String MODULE_ID = "court_calendar";

  /**
   * What a prescription-tracker write on a CLOSED or ARCHIVED matter is refused for ("This matter
   * is closed. Reopen it to add or change prescription trackers."). Founder ruling 2026-11-29.
   */
  static final String CLOSED_MATTER_CHANGE = "add or change prescription trackers";

  /**
   * Running statuses — what the {@code NO_OPEN_PRESCRIPTIONS} closure gate counts and what an
   * override close stops or expires. One list so the two cannot drift.
   */
  public static final List<String> OPEN_STATUSES = List.of("RUNNING", "WARNED");

  /**
   * Founder ruling 2026-11-29: an override close stops the matter's running trackers that are still
   * in date. Not INTERRUPTED (service of process, s15) — that has a legal meaning; one whose last
   * day has passed becomes EXPIRED instead. Terminal: a reopen does not restart it; the fee earner
   * adds a new tracker.
   */
  static final String STOPPED = "STOPPED";

  /** The claim prescribed: the last day to serve has passed (set by the daily job, or a close). */
  static final String EXPIRED = "EXPIRED";

  private static final Set<String> VALID_TYPES =
      Set.of("GENERAL_3Y", "DEBT_6Y", "MORTGAGE_30Y", "DELICT_3Y", "CONTRACT_3Y", "CUSTOM");

  private final PrescriptionTrackerRepository prescriptionTrackerRepository;
  private final VerticalModuleGuard moduleGuard;
  private final ProjectRepository projectRepository;
  private final CustomerRepository customerRepository;
  private final AuditService auditService;
  private final Clock clock;
  private final ApplicationEventPublisher eventPublisher;
  private final MemberNameResolver memberNameResolver;
  private final ProjectLifecycleGuard projectLifecycleGuard;

  public PrescriptionTrackerService(
      PrescriptionTrackerRepository prescriptionTrackerRepository,
      VerticalModuleGuard moduleGuard,
      ProjectRepository projectRepository,
      CustomerRepository customerRepository,
      AuditService auditService,
      Clock clock,
      ApplicationEventPublisher eventPublisher,
      MemberNameResolver memberNameResolver,
      ProjectLifecycleGuard projectLifecycleGuard) {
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

  public record CreatePrescriptionTrackerRequest(
      @NotNull UUID matterId,
      @NotNull LocalDate causeOfActionDate,
      @NotBlank String prescriptionType,
      Integer customYears,
      String notes) {}

  public record UpdatePrescriptionTrackerRequest(
      @NotNull LocalDate causeOfActionDate,
      @NotBlank String prescriptionType,
      Integer customYears,
      String notes) {}

  public record InterruptRequest(
      @NotNull LocalDate interruptionDate, @NotBlank String interruptionReason) {}

  public record PrescriptionTrackerResponse(
      UUID id,
      UUID matterId,
      String matterName,
      UUID clientId,
      String clientName,
      LocalDate causeOfActionDate,
      String prescriptionType,
      Integer customYears,
      LocalDate prescriptionDate,
      LocalDate interruptionDate,
      String interruptionReason,
      String status,
      String notes,
      UUID createdBy,
      Instant createdAt,
      Instant updatedAt) {}

  public record PrescriptionTrackerFilters(String status, UUID customerId, UUID projectId) {}

  // --- Service Methods ---

  @Transactional
  public PrescriptionTrackerResponse create(
      CreatePrescriptionTrackerRequest request, UUID memberId) {
    moduleGuard.requireModule(MODULE_ID);
    // 404 if the matter is unknown, 400 if CLOSED / ARCHIVED (held FOR KEY SHARE).
    projectLifecycleGuard.requireNotClosed(request.matterId(), CLOSED_MATTER_CHANGE);

    var project =
        projectRepository
            .findById(request.matterId())
            .orElseThrow(
                () -> new ResourceNotFoundException(EntityNoun.MATTER, request.matterId()));

    validatePrescriptionType(request.prescriptionType());

    var prescriptionDate =
        PrescriptionRuleRegistry.calculatePrescriptionDate(
            request.causeOfActionDate(), request.prescriptionType(), request.customYears());

    var tracker =
        new PrescriptionTracker(
            request.matterId(),
            project.getCustomerId(),
            request.causeOfActionDate(),
            request.prescriptionType(),
            request.customYears(),
            prescriptionDate,
            request.notes(),
            memberId);

    var saved = prescriptionTrackerRepository.save(tracker);

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("prescription_tracker.created")
            .entityType("prescription_tracker")
            .entityId(saved.getId())
            .details(
                Map.of(
                    "project_id", saved.getProjectId().toString(),
                    "prescription_type", saved.getPrescriptionType(),
                    "cause_of_action_date", saved.getCauseOfActionDate().toString(),
                    "prescription_date", saved.getPrescriptionDate().toString()))
            .build());

    publishSet(saved, memberId);

    return toResponse(saved);
  }

  @Transactional
  public PrescriptionTrackerResponse update(UUID id, UpdatePrescriptionTrackerRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    var tracker =
        prescriptionTrackerRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("PrescriptionTracker", id));
    projectLifecycleGuard.requireNotClosed(tracker.getProjectId(), CLOSED_MATTER_CHANGE);

    requireNotIn(tracker, TERMINAL_STATES);
    validatePrescriptionType(request.prescriptionType());

    var prescriptionDate =
        PrescriptionRuleRegistry.calculatePrescriptionDate(
            request.causeOfActionDate(), request.prescriptionType(), request.customYears());

    tracker.setCauseOfActionDate(request.causeOfActionDate());
    tracker.setPrescriptionType(request.prescriptionType());
    tracker.setCustomYears(request.customYears());
    tracker.setPrescriptionDate(prescriptionDate);
    tracker.setNotes(request.notes());
    tracker.setUpdatedAt(Instant.now());

    var saved = prescriptionTrackerRepository.save(tracker);

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("prescription_tracker.updated")
            .entityType("prescription_tracker")
            .entityId(saved.getId())
            .details(
                Map.of(
                    "prescription_type", saved.getPrescriptionType(),
                    "cause_of_action_date", saved.getCauseOfActionDate().toString(),
                    "prescription_date", saved.getPrescriptionDate().toString()))
            .build());

    publishSet(saved, RequestScopes.requireMemberId());

    return toResponse(saved);
  }

  @Transactional
  public PrescriptionTrackerResponse interrupt(UUID id, InterruptRequest request) {
    moduleGuard.requireModule(MODULE_ID);

    var tracker =
        prescriptionTrackerRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("PrescriptionTracker", id));
    projectLifecycleGuard.requireNotClosed(tracker.getProjectId(), CLOSED_MATTER_CHANGE);

    // Interrupt records a past event (service of process, s15(1)), so it stays available once the
    // tracker is EXPIRED and is judged by the date entered, not by today (founder ruling
    // 2026-11-28, tasks/legal/prescription-computation-2026-11-28.md).
    requireNotIn(tracker, INTERRUPT_BLOCKING_STATES);
    requireInterruptionInTime(tracker, request.interruptionDate());

    tracker.setStatus("INTERRUPTED");
    tracker.setInterruptionDate(request.interruptionDate());
    tracker.setInterruptionReason(request.interruptionReason());
    tracker.setUpdatedAt(Instant.now());

    var saved = prescriptionTrackerRepository.save(tracker);

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("prescription_tracker.interrupted")
            .entityType("prescription_tracker")
            .entityId(saved.getId())
            .details(
                Map.of(
                    "interruption_date", saved.getInterruptionDate().toString(),
                    "interruption_reason", saved.getInterruptionReason()))
            .build());

    publishCleared(saved, RequestScopes.requireMemberId(), "INTERRUPTED");

    return toResponse(saved);
  }

  /** What an override close did to the matter's running trackers, by group. */
  public record OverrideCloseTrackers(List<UUID> stopped, List<UUID> expired) {}

  /**
   * Founder ruling 2026-11-29: an override close resolves the matter's running trackers — exactly
   * the set {@code NO_OPEN_PRESCRIPTIONS} counts ({@link #OPEN_STATUSES}). One whose last day to
   * serve has already passed ({@link #hasPrescribed}, the rule {@link #computeEffectiveStatus}
   * uses) has prescribed: it becomes {@code EXPIRED}, exactly as the daily job would set it ({@code
   * CourtDateReminderJob}: status only, no event, no portal change), so it can still record a
   * service on or before its last day. Every other one is {@code STOPPED} and its portal deadline
   * cleared (as an interrupt does). Returns the ids by group; the caller writes the audit rows,
   * which carry the closure log id.
   *
   * <p>Called only from {@code MatterClosureService.performClose} (enforced by {@code
   * OverrideCloseCallersArchTest}), inside its transaction ({@code MANDATORY}) while it holds the
   * matter {@code FOR UPDATE}, so it needs no closed-matter guard.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public OverrideCloseTrackers resolveOpenTrackersOnOverrideClose(UUID matterId, UUID actorId) {
    LocalDate today = LocalDate.now(clock);
    var open = prescriptionTrackerRepository.findByProjectIdAndStatusIn(matterId, OPEN_STATUSES);
    List<UUID> stopped = new ArrayList<>();
    List<UUID> expired = new ArrayList<>();
    for (var tracker : open) {
      if (hasPrescribed(tracker.getPrescriptionDate(), today)) {
        tracker.setStatus(EXPIRED);
        prescriptionTrackerRepository.save(tracker);
        expired.add(tracker.getId());
      } else {
        tracker.setStatus(STOPPED);
        tracker.setUpdatedAt(Instant.now());
        prescriptionTrackerRepository.save(tracker);
        publishCleared(tracker, actorId, STOPPED);
        stopped.add(tracker.getId());
      }
    }
    return new OverrideCloseTrackers(List.copyOf(stopped), List.copyOf(expired));
  }

  /**
   * The prescription date is the last day to serve, so a tracker is still live on it and has
   * prescribed (EXPIRED) only from the day after. One rule for the effective status, the override
   * close and the {@code NO_OPEN_PRESCRIPTIONS} gate's {@code expiredCount} (its query uses the
   * same strict "before today").
   */
  public static boolean hasPrescribed(LocalDate prescriptionDate, LocalDate today) {
    return prescriptionDate.isBefore(today);
  }

  @Transactional(readOnly = true)
  public Page<PrescriptionTrackerResponse> list(
      PrescriptionTrackerFilters filters, Pageable pageable) {
    moduleGuard.requireModule(MODULE_ID);

    var page =
        prescriptionTrackerRepository.findByFilters(
            filters.status(), filters.customerId(), filters.projectId(), pageable);

    var projectIds =
        page.getContent().stream()
            .map(PrescriptionTracker::getProjectId)
            .collect(Collectors.toSet());
    var customerIds =
        page.getContent().stream()
            .map(PrescriptionTracker::getCustomerId)
            .collect(Collectors.toSet());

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
  public PrescriptionTrackerResponse getById(UUID id) {
    moduleGuard.requireModule(MODULE_ID);

    var tracker =
        prescriptionTrackerRepository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("PrescriptionTracker", id));

    return toResponse(tracker);
  }

  // --- Private Helpers ---

  /**
   * Warning threshold in days — matches {@link CourtDateReminderJob#PRESCRIPTION_LOOKAHEAD_DAYS}.
   */
  private static final int PRESCRIPTION_WARNING_DAYS = 90;

  private static final Set<String> TERMINAL_STATES = Set.of("INTERRUPTED", EXPIRED, STOPPED);

  /**
   * Interrupt is still allowed once EXPIRED; an earlier interruption blocks it, and so does a stop
   * (a stopped tracker is never interrupted, edited or restarted — founder ruling 2026-11-29).
   */
  private static final Set<String> INTERRUPT_BLOCKING_STATES = Set.of("INTERRUPTED", STOPPED);

  /**
   * Computes the effective prescription status dynamically at query time. Terminal states
   * (INTERRUPTED, EXPIRED, STOPPED) are returned as-is. For RUNNING/WARNED trackers, the
   * prescription date is compared against today to determine if the tracker has expired or entered
   * the warning window. The prescription date is the last day to serve, so it is still live on that
   * day and EXPIRED only from the day after.
   */
  private String computeEffectiveStatus(PrescriptionTracker entity) {
    if (TERMINAL_STATES.contains(entity.getStatus())) {
      return entity.getStatus();
    }
    LocalDate today = LocalDate.now(clock);
    if (hasPrescribed(entity.getPrescriptionDate(), today)) {
      return EXPIRED;
    }
    long daysRemaining = ChronoUnit.DAYS.between(today, entity.getPrescriptionDate());
    if (daysRemaining <= PRESCRIPTION_WARNING_DAYS) {
      return "WARNED";
    }
    return entity.getStatus();
  }

  private void requireNotIn(PrescriptionTracker tracker, Set<String> blockingStates) {
    if (STOPPED.equals(tracker.getStatus()) && blockingStates.contains(STOPPED)) {
      throw new InvalidStateException(
          "Prescription tracker is stopped",
          "This tracker was stopped when the matter closed. Add a new tracker if one is needed.");
    }
    if (blockingStates.contains(tracker.getStatus())) {
      throw new InvalidStateException(
          "Prescription tracker is in a terminal state",
          "Cannot modify a prescription tracker with status " + tracker.getStatus());
    }
  }

  /**
   * An interruption must have happened (not in the future) and on or before the last day to serve;
   * after it the claim had already prescribed.
   */
  private void requireInterruptionInTime(PrescriptionTracker tracker, LocalDate interruptionDate) {
    if (interruptionDate.isAfter(LocalDate.now(clock))) {
      throw new InvalidStateException(
          "Interruption date is in the future",
          "The interruption date ("
              + interruptionDate
              + ") is in the future. Record the interruption once it has happened.");
    }
    if (interruptionDate.isAfter(tracker.getPrescriptionDate())) {
      throw new InvalidStateException(
          "Interruption date is after the last day to serve",
          "The interruption date ("
              + interruptionDate
              + ") is after the last day to serve ("
              + tracker.getPrescriptionDate()
              + "). The claim had already prescribed, so it cannot be interrupted.");
    }
  }

  private void validatePrescriptionType(String prescriptionType) {
    if (!VALID_TYPES.contains(prescriptionType)) {
      throw new InvalidStateException(
          "Invalid prescription type",
          "Prescription type '" + prescriptionType + "' is not valid. Valid types: " + VALID_TYPES);
    }
  }

  private PrescriptionTrackerResponse toResponse(PrescriptionTracker entity) {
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

  private PrescriptionTrackerResponse toResponse(
      PrescriptionTracker entity,
      Map<UUID, io.b2mash.b2b.b2bstrawman.project.Project> projectMap,
      Map<UUID, io.b2mash.b2b.b2bstrawman.customer.Customer> customerMap) {
    var project = projectMap.get(entity.getProjectId());
    var customer = customerMap.get(entity.getCustomerId());
    return buildResponse(
        entity,
        project != null ? project.getName() : null,
        customer != null ? customer.getName() : null);
  }

  private PrescriptionTrackerResponse buildResponse(
      PrescriptionTracker entity, String projectName, String customerName) {
    return new PrescriptionTrackerResponse(
        entity.getId(),
        entity.getProjectId(),
        projectName,
        entity.getCustomerId(),
        customerName,
        entity.getCauseOfActionDate(),
        entity.getPrescriptionType(),
        entity.getCustomYears(),
        entity.getPrescriptionDate(),
        entity.getInterruptionDate(),
        entity.getInterruptionReason(),
        computeEffectiveStatus(entity),
        entity.getNotes(),
        entity.getCreatedBy(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  // --- Portal deadline events (Phase 89 633B, ADR-363) ---

  /**
   * Publishes {@link PrescriptionDeadlineSetEvent} — carries no cause-of-action date, notes or
   * interruption data (B10).
   */
  private void publishSet(PrescriptionTracker t, UUID actorId) {
    eventPublisher.publishEvent(
        new PrescriptionDeadlineSetEvent(
            "prescription.deadline_set",
            "prescription_tracker",
            t.getId(),
            t.getProjectId(),
            actorId,
            resolveActorName(actorId),
            RequestScopes.requireTenantId(),
            RequestScopes.requireOrgId(),
            Instant.now(),
            Map.of(
                "prescription_type", t.getPrescriptionType(),
                "prescription_date", t.getPrescriptionDate().toString(),
                "project_id", t.getProjectId().toString()),
            t.getCustomerId(),
            t.getPrescriptionType(),
            t.getPrescriptionDate()));
  }

  /**
   * Publishes {@link PrescriptionDeadlineClearedEvent}; the reason is a status literal ({@code
   * INTERRUPTED} or {@code STOPPED}), never the firm's interruption reason (D1).
   */
  private void publishCleared(PrescriptionTracker t, UUID actorId, String reasonLiteral) {
    eventPublisher.publishEvent(
        new PrescriptionDeadlineClearedEvent(
            "prescription.deadline_cleared",
            "prescription_tracker",
            t.getId(),
            t.getProjectId(),
            actorId,
            resolveActorName(actorId),
            RequestScopes.requireTenantId(),
            RequestScopes.requireOrgId(),
            Instant.now(),
            Map.of("reason", reasonLiteral, "project_id", t.getProjectId().toString()),
            t.getCustomerId(),
            reasonLiteral));
  }

  private String resolveActorName(UUID actorId) {
    return actorId != null ? memberNameResolver.resolveNameOrNull(actorId) : null;
  }
}
