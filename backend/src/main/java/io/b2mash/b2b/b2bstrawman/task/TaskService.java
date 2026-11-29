package io.b2mash.b2b.b2bstrawman.task;

import io.b2mash.b2b.b2bstrawman.audit.AuditDeltaBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.customer.CustomerProjectRepository;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.customerbackend.event.PortalTaskCreatedEvent;
import io.b2mash.b2b.b2bstrawman.customerbackend.event.PortalTaskDeletedEvent;
import io.b2mash.b2b.b2bstrawman.customerbackend.event.PortalTaskUpdatedEvent;
import io.b2mash.b2b.b2bstrawman.event.TaskAssignedEvent;
import io.b2mash.b2b.b2bstrawman.event.TaskCancelledEvent;
import io.b2mash.b2b.b2bstrawman.event.TaskClaimedEvent;
import io.b2mash.b2b.b2bstrawman.event.TaskCompletedEvent;
import io.b2mash.b2b.b2bstrawman.event.TaskRecurrenceCreatedEvent;
import io.b2mash.b2b.b2bstrawman.event.TaskReopenedEvent;
import io.b2mash.b2b.b2bstrawman.event.TaskStatusChangedEvent;
import io.b2mash.b2b.b2bstrawman.exception.EntityNoun;
import io.b2mash.b2b.b2bstrawman.exception.ForbiddenException;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceConflictException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.fielddefinition.CustomFieldValidator;
import io.b2mash.b2b.b2bstrawman.fielddefinition.EntityType;
import io.b2mash.b2b.b2bstrawman.fielddefinition.FieldGroupResolver;
import io.b2mash.b2b.b2bstrawman.fielddefinition.FieldGroupService;
import io.b2mash.b2b.b2bstrawman.fielddefinition.dto.FieldDefinitionResponse;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.member.ProjectAccessService;
import io.b2mash.b2b.b2bstrawman.member.ProjectMemberRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.ActorContext;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.ProjectLifecycleGuard;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.timeentry.TimeEntryRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskService {

  private static final Logger log = LoggerFactory.getLogger(TaskService.class);

  private final TaskRepository taskRepository;
  private final ProjectAccessService projectAccessService;
  private final ProjectMemberRepository projectMemberRepository;
  private final AuditService auditService;
  private final ApplicationEventPublisher eventPublisher;
  private final MemberNameResolver memberNameResolver;
  private final CustomFieldValidator customFieldValidator;
  private final FieldGroupResolver fieldGroupResolver;
  private final CustomerProjectRepository customerProjectRepository;
  private final CustomerRepository customerRepository;
  private final FieldGroupService fieldGroupService;
  private final ProjectRepository projectRepository;
  private final TimeEntryRepository timeEntryRepository;
  private final ProjectLifecycleGuard projectLifecycleGuard;

  /**
   * What a task write on a CLOSED or ARCHIVED matter is refused for ("This matter is closed. Reopen
   * it to add or change tasks."). Founder ruling 2026-11-29: closing a matter locks new work.
   */
  static final String CLOSED_MATTER_CHANGE = "add or change tasks";

  private final PortalTaskEventPublisher portalTaskEventPublisher;
  private final Clock clock;

  public TaskService(
      TaskRepository taskRepository,
      ProjectAccessService projectAccessService,
      ProjectMemberRepository projectMemberRepository,
      AuditService auditService,
      ApplicationEventPublisher eventPublisher,
      MemberNameResolver memberNameResolver,
      CustomFieldValidator customFieldValidator,
      FieldGroupResolver fieldGroupResolver,
      CustomerProjectRepository customerProjectRepository,
      CustomerRepository customerRepository,
      FieldGroupService fieldGroupService,
      ProjectRepository projectRepository,
      TimeEntryRepository timeEntryRepository,
      ProjectLifecycleGuard projectLifecycleGuard,
      PortalTaskEventPublisher portalTaskEventPublisher,
      Clock clock) {
    this.taskRepository = taskRepository;
    this.projectAccessService = projectAccessService;
    this.projectMemberRepository = projectMemberRepository;
    this.auditService = auditService;
    this.eventPublisher = eventPublisher;
    this.memberNameResolver = memberNameResolver;
    this.customFieldValidator = customFieldValidator;
    this.fieldGroupResolver = fieldGroupResolver;
    this.customerProjectRepository = customerProjectRepository;
    this.customerRepository = customerRepository;
    this.fieldGroupService = fieldGroupService;
    this.projectRepository = projectRepository;
    this.timeEntryRepository = timeEntryRepository;
    this.projectLifecycleGuard = projectLifecycleGuard;
    this.portalTaskEventPublisher = portalTaskEventPublisher;
    this.clock = clock;
  }

  private static final List<TaskStatus> DEFAULT_STATUSES =
      List.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS);

  @Transactional(readOnly = true)
  public List<Task> listTasks(
      UUID projectId,
      ActorContext actor,
      String status,
      UUID assigneeId,
      String priority,
      String assigneeFilter) {
    return listTasks(projectId, actor, status, assigneeId, priority, assigneeFilter, null);
  }

  @Transactional(readOnly = true)
  public List<Task> listTasks(
      UUID projectId,
      ActorContext actor,
      String status,
      UUID assigneeId,
      String priority,
      String assigneeFilter,
      Boolean recurring) {
    projectAccessService.requireViewAccess(projectId, actor);

    List<TaskStatus> statuses = status != null ? parseStatuses(status) : DEFAULT_STATUSES;
    TaskPriority taskPriority = priority != null ? parsePriority(priority) : null;

    // Handle special "unassigned" filter
    if ("unassigned".equals(assigneeFilter)) {
      if (Boolean.TRUE.equals(recurring)) {
        return taskRepository.findByProjectIdUnassignedRecurring(projectId, statuses, taskPriority);
      }
      return taskRepository.findByProjectIdUnassigned(projectId, statuses, taskPriority);
    }

    if (Boolean.TRUE.equals(recurring)) {
      return taskRepository.findByProjectIdRecurringWithFilters(
          projectId, statuses, assigneeId, taskPriority);
    }
    return taskRepository.findByProjectIdWithFilters(projectId, statuses, assigneeId, taskPriority);
  }

  @Transactional(readOnly = true)
  public Task getTask(UUID taskId, ActorContext actor) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));
    projectAccessService.requireViewAccess(task.getProjectId(), actor);
    return task;
  }

  @Transactional
  public Task createTask(
      UUID projectId,
      String title,
      String description,
      String priority,
      String type,
      LocalDate dueDate,
      ActorContext actor) {
    return createTask(
        projectId,
        title,
        description,
        priority,
        type,
        dueDate,
        actor,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  /**
   * Creates a task, optionally pre-assigning it to a member at creation time.
   *
   * <p><strong>Permission asymmetry</strong>: pre-assignment at creation is a privileged action
   * (admin/owner only). This is intentional — assigning someone to a task before they have a chance
   * to claim it is an administrative decision. By contrast, re-assignment during the task lifecycle
   * (via {@link #updateTask}) is more permissive: the current assignee or any project lead can
   * change the assignee, reflecting the collaborative nature of ongoing work. Regular members who
   * supply {@code assigneeId} at creation have it silently ignored.
   */
  @Transactional
  public Task createTask(
      UUID projectId,
      String title,
      String description,
      String priority,
      String type,
      LocalDate dueDate,
      ActorContext actor,
      Map<String, Object> customFields,
      List<UUID> appliedFieldGroups,
      UUID assigneeId) {
    return createTask(
        projectId,
        title,
        description,
        priority,
        type,
        dueDate,
        actor,
        customFields,
        appliedFieldGroups,
        assigneeId,
        null,
        null,
        null);
  }

  @Transactional
  public Task createTask(
      UUID projectId,
      String title,
      String description,
      String priority,
      String type,
      LocalDate dueDate,
      ActorContext actor,
      Map<String, Object> customFields,
      List<UUID> appliedFieldGroups,
      UUID assigneeId,
      String recurrenceRule,
      LocalDate recurrenceEndDate) {
    return createTask(
        projectId,
        title,
        description,
        priority,
        type,
        dueDate,
        actor,
        customFields,
        appliedFieldGroups,
        assigneeId,
        recurrenceRule,
        recurrenceEndDate,
        null);
  }

  @Transactional
  public Task createTask(
      UUID projectId,
      String title,
      String description,
      String priority,
      String type,
      LocalDate dueDate,
      ActorContext actor,
      Map<String, Object> customFields,
      List<UUID> appliedFieldGroups,
      UUID assigneeId,
      String recurrenceRule,
      LocalDate recurrenceEndDate,
      BigDecimal estimatedHours) {
    // Any project member can create tasks; view access is sufficient
    projectAccessService.requireViewAccess(projectId, actor);

    // No new work on a CLOSED or ARCHIVED matter (locks the matter row FOR KEY SHARE until commit).
    projectLifecycleGuard.requireNotClosed(projectId, CLOSED_MATTER_CHANGE);

    // Validate recurrence rule format if provided
    if (recurrenceRule != null && !recurrenceRule.isBlank()) {
      try {
        RecurrenceRule.parse(recurrenceRule);
      } catch (IllegalArgumentException e) {
        throw new InvalidStateException(
            "Invalid recurrence rule", "Invalid recurrence rule format: " + e.getMessage());
      }
    }

    // Validate custom fields
    Map<String, Object> validatedFields =
        customFieldValidator.validate(
            EntityType.TASK,
            customFields != null ? customFields : new HashMap<>(),
            appliedFieldGroups);

    var task = new Task(projectId, title, description, priority, type, dueDate, actor.memberId());
    task.setCustomFields(validatedFields);
    if (appliedFieldGroups != null) {
      task.setAppliedFieldGroups(appliedFieldGroups);
    }
    if (recurrenceRule != null) {
      task.setRecurrenceRule(recurrenceRule);
    }
    if (recurrenceEndDate != null) {
      task.setRecurrenceEndDate(recurrenceEndDate);
    }
    if (estimatedHours != null) {
      task.setEstimatedHours(estimatedHours);
    }

    // Auto-apply field groups before save so audit events capture final state
    var autoApplyIds = fieldGroupService.resolveAutoApplyGroupIds(EntityType.TASK);
    if (!autoApplyIds.isEmpty()) {
      var merged =
          new ArrayList<>(
              task.getAppliedFieldGroups() != null ? task.getAppliedFieldGroups() : List.of());
      for (UUID id : autoApplyIds) {
        if (!merged.contains(id)) {
          merged.add(id);
        }
      }
      task.setAppliedFieldGroups(merged);
    }
    task = taskRepository.save(task);

    // Pre-assign at creation (admin/owner only; silently ignore for regular members)
    boolean isAdminOrOwner = "admin".equals(actor.orgRole()) || "owner".equals(actor.orgRole());
    if (assigneeId != null && isAdminOrOwner) {
      if (!projectMemberRepository.existsByProjectIdAndMemberId(projectId, assigneeId)) {
        throw new ResourceNotFoundException(EntityNoun.MATTER_MEMBER, assigneeId);
      }
      task.claim(assigneeId);
      // TODO: Send assignee notification on pre-assign (deferred — task.created event captures
      // assignee_id in audit details)
      task = taskRepository.save(task);
    }

    log.info("Created task {} in project {}", task.getId(), projectId);

    var auditDetails = new LinkedHashMap<String, Object>();
    auditDetails.put("title", task.getTitle());
    auditDetails.put("project_id", projectId.toString());
    if (task.getAssigneeId() != null) {
      auditDetails.put("assignee_id", task.getAssigneeId().toString());
    }

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.created")
            .entityType("task")
            .entityId(task.getId())
            .details(auditDetails)
            .build());

    // Publish portal task event if project is customer-linked
    portalTaskEventPublisher.publishIfLinked(task, PortalTaskCreatedEvent::new);

    return task;
  }

  @Transactional
  public Task updateTask(
      UUID taskId,
      String title,
      String description,
      String priority,
      String status,
      String type,
      LocalDate dueDate,
      UUID assigneeId,
      ActorContext actor) {
    return updateTask(
        taskId,
        title,
        description,
        priority,
        status,
        type,
        dueDate,
        assigneeId,
        actor,
        null,
        null,
        null,
        null,
        null);
  }

  @Transactional
  public Task updateTask(
      UUID taskId,
      String title,
      String description,
      String priority,
      String status,
      String type,
      LocalDate dueDate,
      UUID assigneeId,
      ActorContext actor,
      Map<String, Object> customFields,
      List<UUID> appliedFieldGroups) {
    return updateTask(
        taskId,
        title,
        description,
        priority,
        status,
        type,
        dueDate,
        assigneeId,
        actor,
        customFields,
        appliedFieldGroups,
        null,
        null,
        null);
  }

  @Transactional
  public Task updateTask(
      UUID taskId,
      String title,
      String description,
      String priority,
      String status,
      String type,
      LocalDate dueDate,
      UUID assigneeId,
      ActorContext actor,
      Map<String, Object> customFields,
      List<UUID> appliedFieldGroups,
      String recurrenceRule,
      LocalDate recurrenceEndDate) {
    return updateTask(
        taskId,
        title,
        description,
        priority,
        status,
        type,
        dueDate,
        assigneeId,
        actor,
        customFields,
        appliedFieldGroups,
        recurrenceRule,
        recurrenceEndDate,
        null);
  }

  @Transactional
  public Task updateTask(
      UUID taskId,
      String title,
      String description,
      String priority,
      String status,
      String type,
      LocalDate dueDate,
      UUID assigneeId,
      ActorContext actor,
      Map<String, Object> customFields,
      List<UUID> appliedFieldGroups,
      String recurrenceRule,
      LocalDate recurrenceEndDate,
      BigDecimal estimatedHours) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));

    var access = projectAccessService.requireViewAccess(task.getProjectId(), actor);
    projectLifecycleGuard.requireNotClosed(task.getProjectId(), CLOSED_MATTER_CHANGE);

    // Lead/admin/owner can update any task; contributors can only update their own assigned tasks
    if (!access.canEdit() && !actor.memberId().equals(task.getAssigneeId())) {
      throw new ForbiddenException(
          "Cannot update task", "You do not have permission to update task " + taskId);
    }

    if (assigneeId != null
        && !projectMemberRepository.existsByProjectIdAndMemberId(task.getProjectId(), assigneeId)) {
      throw new ResourceNotFoundException(EntityNoun.MATTER_MEMBER, assigneeId);
    }

    // Validate recurrence rule format if provided; blank/empty = clear recurrence
    String effectiveRecurrenceRule;
    LocalDate effectiveRecurrenceEndDate;
    if (recurrenceRule != null && recurrenceRule.isBlank()) {
      // Blank string = explicit request to clear recurrence
      effectiveRecurrenceRule = null;
      effectiveRecurrenceEndDate = null;
    } else {
      effectiveRecurrenceRule = recurrenceRule != null ? recurrenceRule : task.getRecurrenceRule();
      effectiveRecurrenceEndDate =
          recurrenceEndDate != null ? recurrenceEndDate : task.getRecurrenceEndDate();
      if (recurrenceRule != null) {
        try {
          RecurrenceRule.parse(recurrenceRule);
        } catch (IllegalArgumentException e) {
          throw new InvalidStateException(
              "Invalid recurrence rule", "Invalid recurrence rule format: " + e.getMessage());
        }
      }
    }

    // Validate and set custom fields
    if (customFields != null) {
      Map<String, Object> validatedFields =
          customFieldValidator.validate(
              EntityType.TASK,
              customFields,
              appliedFieldGroups != null ? appliedFieldGroups : task.getAppliedFieldGroups());
      task.setCustomFields(validatedFields);
    }
    if (appliedFieldGroups != null) {
      task.setAppliedFieldGroups(appliedFieldGroups);
    }

    // Convert string inputs to enums
    TaskPriority taskPriority = parsePriority(priority);
    TaskStatus taskStatus = parseStatus(status);

    // Capture old values before mutation
    String oldTitle = task.getTitle();
    String oldDescription = task.getDescription();
    TaskStatus oldStatus = task.getStatus();
    TaskPriority oldPriority = task.getPriority();
    UUID oldAssigneeId = task.getAssigneeId();
    LocalDate oldDueDate = task.getDueDate();
    String oldType = task.getType();
    BigDecimal oldEstimatedHours = task.getEstimatedHours();

    task.update(
        title,
        description,
        taskPriority,
        taskStatus,
        type,
        dueDate,
        assigneeId,
        actor.memberId(),
        effectiveRecurrenceRule,
        effectiveRecurrenceEndDate,
        estimatedHours);
    task = taskRepository.save(task);

    // Build delta map -- only include changed fields
    var details =
        new AuditDeltaBuilder()
            .track("title", oldTitle, title)
            .track("description", oldDescription, description)
            .trackAsString("status", oldStatus, taskStatus)
            .trackAsString("priority", oldPriority, taskPriority)
            .trackAsString("assignee_id", oldAssigneeId, assigneeId)
            .trackAsString("due_date", oldDueDate, dueDate)
            .trackAsString("type", oldType, type)
            .trackAsString("estimatedHours", oldEstimatedHours, estimatedHours)
            .buildMutable();

    // Always include the current task title so the activity feed can identify the task,
    // even when only non-title fields (assignee, status, priority) changed. When title WAS
    // changed, the delta map {from, to} from track(...) above is preserved (putIfAbsent).
    details.putIfAbsent("title", task.getTitle());
    details.put("project_id", task.getProjectId().toString());

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.updated")
            .entityType("task")
            .entityId(task.getId())
            .details(details)
            .build());

    // Event publication for notification fan-out
    boolean assigneeChanged = !Objects.equals(oldAssigneeId, assigneeId);
    boolean statusChanged = oldStatus != taskStatus;
    String tenantId = RequestScopes.requireTenantId();
    String orgId = RequestScopes.requireOrgId();

    if (assigneeChanged && assigneeId != null) {
      String actorName = resolveActorName(actor.memberId());
      eventPublisher.publishEvent(
          new TaskAssignedEvent(
              "task.assigned",
              "task",
              task.getId(),
              task.getProjectId(),
              actor.memberId(),
              actorName,
              tenantId,
              orgId,
              Instant.now(),
              Map.of("title", task.getTitle()),
              assigneeId,
              task.getTitle()));
    }
    if (statusChanged) {
      String actorName = resolveActorName(actor.memberId());
      var statusChangedDetails =
          buildEnrichedTaskEventDetails(
              task,
              Map.of(
                  "title",
                  task.getTitle(),
                  "old_status",
                  oldStatus.name(),
                  "new_status",
                  taskStatus.name()));
      eventPublisher.publishEvent(
          new TaskStatusChangedEvent(
              "task.status_changed",
              "task",
              task.getId(),
              task.getProjectId(),
              actor.memberId(),
              actorName,
              tenantId,
              orgId,
              Instant.now(),
              statusChangedDetails,
              oldStatus.name(),
              taskStatus.name(),
              task.getAssigneeId(),
              task.getTitle(),
              RequestScopes.AUTOMATION_EXECUTION_ID.isBound()
                  ? RequestScopes.AUTOMATION_EXECUTION_ID.get()
                  : null));
    }

    // Publish portal task event if project is customer-linked
    portalTaskEventPublisher.publishIfLinked(task, PortalTaskUpdatedEvent::new);

    return task;
  }

  @Transactional
  public List<FieldDefinitionResponse> setFieldGroups(
      UUID taskId, List<UUID> appliedFieldGroups, ActorContext actor) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));
    var access = projectAccessService.requireViewAccess(task.getProjectId(), actor);
    projectLifecycleGuard.requireNotClosed(task.getProjectId(), CLOSED_MATTER_CHANGE);

    if (!access.canEdit() && !actor.memberId().equals(task.getAssigneeId())) {
      throw new ForbiddenException(
          "Cannot update task", "You do not have permission to update task " + taskId);
    }

    appliedFieldGroups = fieldGroupResolver.resolveAndValidate(appliedFieldGroups, EntityType.TASK);

    task.setAppliedFieldGroups(appliedFieldGroups);
    taskRepository.save(task);

    return fieldGroupResolver.collectFieldDefinitions(appliedFieldGroups);
  }

  @Transactional
  public void deleteTask(UUID taskId, ActorContext actor) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));

    var access = projectAccessService.requireViewAccess(task.getProjectId(), actor);
    projectLifecycleGuard.requireNotClosed(task.getProjectId(), CLOSED_MATTER_CHANGE);

    // Only lead/admin/owner can delete tasks
    if (!access.canEdit()) {
      throw new ForbiddenException(
          "Cannot delete task", "You do not have permission to delete task " + taskId);
    }

    // Guard: time entries exist
    long timeEntryCount = timeEntryRepository.countByTaskId(taskId);
    if (timeEntryCount > 0) {
      throw new ResourceConflictException(
          "Cannot delete task",
          "Task has %d time entry/entries. Cancel the task instead of deleting it."
              .formatted(timeEntryCount));
    }

    taskRepository.delete(task);
    log.info("Deleted task {} from project {}", taskId, task.getProjectId());

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.deleted")
            .entityType("task")
            .entityId(task.getId())
            .details(Map.of("title", task.getTitle(), "project_id", task.getProjectId().toString()))
            .build());

    // Publish portal task deleted event if project is customer-linked
    var customerLinksForDelete = customerProjectRepository.findByProjectId(task.getProjectId());
    if (!customerLinksForDelete.isEmpty()) {
      String tenantId = RequestScopes.requireTenantId();
      String orgId = RequestScopes.requireOrgId();
      eventPublisher.publishEvent(new PortalTaskDeletedEvent(task.getId(), orgId, tenantId));
    }
  }

  @Transactional
  public Task claimTask(UUID taskId, ActorContext actor) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));

    projectAccessService.requireViewAccess(task.getProjectId(), actor);
    projectLifecycleGuard.requireNotClosed(task.getProjectId(), CLOSED_MATTER_CHANGE);

    // Verify claimant is a project member
    if (!projectMemberRepository.existsByProjectIdAndMemberId(
        task.getProjectId(), actor.memberId())) {
      throw new ResourceNotFoundException("Task", taskId);
    }

    if (task.getAssigneeId() != null) {
      throw new InvalidStateException(
          "Cannot claim task", "Task is already assigned to another member");
    }

    task.claim(actor.memberId());
    task = taskRepository.save(task);
    log.info("Task {} claimed by member {}", taskId, actor.memberId());

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.claimed")
            .entityType("task")
            .entityId(task.getId())
            .details(
                Map.of(
                    "title", task.getTitle(),
                    "assignee_id", actor.memberId().toString(),
                    "project_id", task.getProjectId().toString()))
            .build());

    String actorName = resolveActorName(actor.memberId());
    String tenantId = RequestScopes.requireTenantId();
    String orgId = RequestScopes.requireOrgId();
    eventPublisher.publishEvent(
        new TaskClaimedEvent(
            "task.claimed",
            "task",
            task.getId(),
            task.getProjectId(),
            actor.memberId(),
            actorName,
            tenantId,
            orgId,
            Instant.now(),
            Map.of("title", task.getTitle()),
            null, // previousAssigneeId (always null — claim only works on unassigned tasks)
            task.getTitle()));

    // Publish portal task updated event if project is customer-linked
    portalTaskEventPublisher.publishIfLinked(task, PortalTaskUpdatedEvent::new);

    return task;
  }

  @Transactional
  public Task releaseTask(UUID taskId, ActorContext actor) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));

    if (task.getAssigneeId() == null) {
      throw new InvalidStateException("Cannot release task", "Task is not currently claimed");
    }

    var access = projectAccessService.requireViewAccess(task.getProjectId(), actor);
    projectLifecycleGuard.requireNotClosed(task.getProjectId(), CLOSED_MATTER_CHANGE);

    // Current assignee or lead/admin/owner can release
    boolean isAssignee = actor.memberId().equals(task.getAssigneeId());
    if (!isAssignee && !access.canEdit()) {
      throw new ForbiddenException(
          "Cannot release task", "Only the current assignee or a lead/admin/owner can release");
    }

    // Capture assignee before release clears it
    UUID previousAssigneeId = task.getAssigneeId();

    task.release();
    task = taskRepository.save(task);
    log.info("Task {} released by member {}", taskId, actor.memberId());

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.released")
            .entityType("task")
            .entityId(task.getId())
            .details(
                Map.of(
                    "title", task.getTitle(),
                    "previous_assignee_id", previousAssigneeId.toString(),
                    "project_id", task.getProjectId().toString()))
            .build());

    // Publish portal task updated event if project is customer-linked
    portalTaskEventPublisher.publishIfLinked(task, PortalTaskUpdatedEvent::new);

    return task;
  }

  /** Result of completing a task, optionally including the next recurring instance. */
  public record CompleteTaskResult(Task completedTask, Task nextInstance) {}

  @Transactional
  public CompleteTaskResult completeTask(UUID taskId, ActorContext actor) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));

    projectAccessService.requireViewAccess(task.getProjectId(), actor);
    projectLifecycleGuard.requireNotClosed(task.getProjectId(), CLOSED_MATTER_CHANGE);

    // Only assignee or admin/owner can complete
    boolean isAssignee = actor.memberId().equals(task.getAssigneeId());
    boolean isAdminOrOwner = "admin".equals(actor.orgRole()) || "owner".equals(actor.orgRole());
    if (!isAssignee && !isAdminOrOwner) {
      throw new ForbiddenException(
          "Cannot complete task", "Only the assignee or an admin/owner can complete this task");
    }

    task.complete(actor.memberId());
    task = taskRepository.save(task);
    log.info("Task {} completed by member {}", taskId, actor.memberId());

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.completed")
            .entityType("task")
            .entityId(task.getId())
            .details(
                Map.of(
                    "title", task.getTitle(),
                    "project_id", task.getProjectId().toString(),
                    "completed_by", actor.memberId().toString()))
            .build());

    String actorName = resolveActorName(actor.memberId());
    String tenantId = RequestScopes.requireTenantId();
    String orgId = RequestScopes.requireOrgId();
    var completedEventDetails =
        buildEnrichedTaskEventDetails(task, Map.of("title", task.getTitle()));
    eventPublisher.publishEvent(
        new TaskCompletedEvent(
            "task.completed",
            "task",
            task.getId(),
            task.getProjectId(),
            actor.memberId(),
            actorName,
            tenantId,
            orgId,
            Instant.now(),
            completedEventDetails,
            actor.memberId(),
            task.getTitle()));

    portalTaskEventPublisher.publishIfLinked(task, PortalTaskUpdatedEvent::new);

    // --- Recurrence auto-creation ---
    Task nextInstance = null;
    if (task.isRecurring()) {
      nextInstance =
          createRecurringNextInstance(task, actor.memberId(), actorName, tenantId, orgId);
    }

    return new CompleteTaskResult(task, nextInstance);
  }

  /**
   * Creates the next recurring task instance when a recurring task is completed. Runs in the same
   * transaction. Returns null if recurrence has expired.
   */
  private Task createRecurringNextInstance(
      Task completedTask, UUID memberId, String actorName, String tenantId, String orgId) {
    var rule = RecurrenceRule.parse(completedTask.getRecurrenceRule());
    var today = LocalDate.now(clock);
    LocalDate nextDueDate = rule.calculateNextDueDate(completedTask.getDueDate(), today);

    // Check if recurrence has expired
    if (completedTask.getRecurrenceEndDate() != null
        && nextDueDate.isAfter(completedTask.getRecurrenceEndDate())) {
      log.info(
          "Recurrence expired for task {} — end date {} passed",
          completedTask.getId(),
          completedTask.getRecurrenceEndDate());
      return null;
    }

    // Also check if end date itself has already passed (before calculating next)
    if (completedTask.getRecurrenceEndDate() != null
        && today.isAfter(completedTask.getRecurrenceEndDate())) {
      log.info(
          "Recurrence end date {} already passed for task {}",
          completedTask.getRecurrenceEndDate(),
          completedTask.getId());
      return null;
    }

    // Create next instance
    var nextTask =
        new Task(
            completedTask.getProjectId(),
            completedTask.getTitle(),
            completedTask.getDescription(),
            completedTask.getPriority().name(),
            completedTask.getType(),
            nextDueDate,
            memberId);
    nextTask.setRecurrenceRule(completedTask.getRecurrenceRule());
    nextTask.setRecurrenceEndDate(completedTask.getRecurrenceEndDate());
    nextTask.setParentTaskId(completedTask.getRootTaskId());

    // Copy assignee if present
    if (completedTask.getAssigneeId() != null) {
      nextTask.claim(completedTask.getAssigneeId());
    }

    nextTask = taskRepository.save(nextTask);
    log.info(
        "Created recurring task instance {} from completed task {}, due {}",
        nextTask.getId(),
        completedTask.getId(),
        nextDueDate);

    // Audit event for the new instance
    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.recurrence_created")
            .entityType("task")
            .entityId(nextTask.getId())
            .details(
                Map.of(
                    "title", nextTask.getTitle(),
                    "project_id", nextTask.getProjectId().toString(),
                    "parent_task_id", nextTask.getParentTaskId().toString(),
                    "due_date", nextDueDate.toString(),
                    "source_task_id", completedTask.getId().toString()))
            .build());

    // Publish event for notification fan-out
    eventPublisher.publishEvent(
        new TaskRecurrenceCreatedEvent(
            "task.recurrence_created",
            "task",
            nextTask.getId(),
            nextTask.getProjectId(),
            memberId,
            actorName,
            tenantId,
            orgId,
            Instant.now(),
            Map.of("title", nextTask.getTitle(), "due_date", nextDueDate.toString()),
            nextTask.getAssigneeId(),
            nextTask.getTitle(),
            nextDueDate,
            nextTask.getParentTaskId()));

    // Publish portal event if project is customer-linked
    portalTaskEventPublisher.publishIfLinked(nextTask, PortalTaskCreatedEvent::new);

    return nextTask;
  }

  @Transactional
  public Task cancelTask(UUID taskId, ActorContext actor) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));

    projectAccessService.requireViewAccess(task.getProjectId(), actor);
    projectLifecycleGuard.requireNotClosed(task.getProjectId(), CLOSED_MATTER_CHANGE);

    // Only admin/owner can cancel
    boolean isAdminOrOwner = "admin".equals(actor.orgRole()) || "owner".equals(actor.orgRole());
    if (!isAdminOrOwner) {
      throw new ForbiddenException("Cannot cancel task", "Only an admin or owner can cancel tasks");
    }

    task.cancel(actor.memberId());
    task = taskRepository.save(task);
    log.info("Task {} cancelled by member {}", taskId, actor.memberId());

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.cancelled")
            .entityType("task")
            .entityId(task.getId())
            .details(
                Map.of(
                    "title", task.getTitle(),
                    "project_id", task.getProjectId().toString(),
                    "cancelled_by", actor.memberId().toString()))
            .build());

    String actorName = resolveActorName(actor.memberId());
    String tenantId = RequestScopes.requireTenantId();
    String orgId = RequestScopes.requireOrgId();
    eventPublisher.publishEvent(
        new TaskCancelledEvent(
            "task.cancelled",
            "task",
            task.getId(),
            task.getProjectId(),
            actor.memberId(),
            actorName,
            tenantId,
            orgId,
            Instant.now(),
            Map.of("title", task.getTitle()),
            actor.memberId(),
            task.getAssigneeId(),
            task.getTitle()));

    portalTaskEventPublisher.publishIfLinked(task, PortalTaskUpdatedEvent::new);

    // Recurrence note: no new instance is created on cancel. Recurrence stops silently.
    // The user can reopen the task and complete it normally to resume recurrence.

    return task;
  }

  @Transactional
  public Task reopenTask(UUID taskId, ActorContext actor) {
    var task =
        taskRepository
            .findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));

    projectAccessService.requireViewAccess(task.getProjectId(), actor);
    projectLifecycleGuard.requireNotClosed(task.getProjectId(), CLOSED_MATTER_CHANGE);

    // Admin/owner or original assignee can reopen
    boolean isAdminOrOwner = "admin".equals(actor.orgRole()) || "owner".equals(actor.orgRole());
    boolean isAssignee = actor.memberId().equals(task.getAssigneeId());
    if (!isAdminOrOwner && !isAssignee) {
      throw new ForbiddenException(
          "Cannot reopen task", "Only an admin/owner or the assignee can reopen this task");
    }

    String previousStatus = task.getStatus().name();

    task.reopen();
    task = taskRepository.save(task);
    log.info("Task {} reopened by member {}", taskId, actor.memberId());

    auditService.log(
        AuditEventBuilder.builder()
            .eventType("task.reopened")
            .entityType("task")
            .entityId(task.getId())
            .details(
                Map.of(
                    "title", task.getTitle(),
                    "project_id", task.getProjectId().toString(),
                    "reopened_by", actor.memberId().toString(),
                    "previous_status", previousStatus))
            .build());

    String actorName = resolveActorName(actor.memberId());
    String tenantId = RequestScopes.requireTenantId();
    String orgId = RequestScopes.requireOrgId();
    eventPublisher.publishEvent(
        new TaskReopenedEvent(
            "task.reopened",
            "task",
            task.getId(),
            task.getProjectId(),
            actor.memberId(),
            actorName,
            tenantId,
            orgId,
            Instant.now(),
            Map.of("title", task.getTitle()),
            actor.memberId(),
            task.getTitle(),
            previousStatus));

    portalTaskEventPublisher.publishIfLinked(task, PortalTaskUpdatedEvent::new);

    return task;
  }

  private String resolveActorName(UUID memberId) {
    return memberNameResolver.resolveName(memberId);
  }

  /**
   * Builds an enriched details map for task events, including project_name and customer info when
   * available. This ensures AutomationContext can resolve {{project.name}} and {{customer.name}}.
   */
  private Map<String, Object> buildEnrichedTaskEventDetails(Task task, Map<String, Object> base) {
    var details = new LinkedHashMap<>(base);
    var project = projectRepository.findById(task.getProjectId()).orElse(null);
    if (project != null) {
      details.put("project_name", project.getName());
    }
    var customerLinks = customerProjectRepository.findByProjectId(task.getProjectId());
    if (!customerLinks.isEmpty()) {
      var customerLink = customerLinks.getFirst();
      customerRepository
          .findById(customerLink.getCustomerId())
          .ifPresent(
              customer -> {
                details.put("customer_name", customer.getName());
                details.put("customer_id", customer.getId().toString());
              });
    }
    return details;
  }

  private static List<TaskStatus> parseStatuses(String statuses) {
    return java.util.Arrays.stream(statuses.split(","))
        .map(String::trim)
        .map(TaskService::parseStatus)
        .toList();
  }

  private static TaskStatus parseStatus(String status) {
    try {
      return TaskStatus.valueOf(status);
    } catch (IllegalArgumentException e) {
      throw new InvalidStateException(
          "Invalid task status", "Invalid task status: '" + status + "'");
    }
  }

  private static TaskPriority parsePriority(String priority) {
    try {
      return TaskPriority.valueOf(priority);
    } catch (IllegalArgumentException e) {
      throw new InvalidStateException(
          "Invalid task priority", "Invalid task priority: '" + priority + "'");
    }
  }

  // --- Name Resolution (moved from controller for BE-007) ---

  /**
   * Batch-loads member names for all assignee, createdBy, and completedBy IDs referenced by the
   * given tasks.
   */
  public Map<UUID, String> resolveTaskMemberNames(List<Task> tasks) {
    var ids =
        tasks.stream()
            .flatMap(
                t ->
                    java.util.stream.Stream.of(
                        t.getAssigneeId(), t.getCreatedBy(), t.getCompletedBy()))
            .filter(Objects::nonNull)
            .distinct()
            .toList();

    if (ids.isEmpty()) {
      return Map.of();
    }

    return memberNameResolver.resolveNames(ids);
  }
}
