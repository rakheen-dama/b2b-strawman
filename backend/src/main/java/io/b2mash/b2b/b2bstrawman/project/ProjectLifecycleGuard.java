package io.b2mash.b2b.b2bstrawman.project;

import io.b2mash.b2b.b2bstrawman.exception.EntityNoun;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import java.util.Collection;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Centralized guard for project lifecycle checks. Services that create child entities (tasks, time
 * entries, documents) call this guard instead of implementing ad-hoc archive checks.
 */
@Component
public class ProjectLifecycleGuard {

  private final ProjectRepository projectRepository;

  public ProjectLifecycleGuard(ProjectRepository projectRepository) {
    this.projectRepository = projectRepository;
  }

  /**
   * Requires the project to not be read-only (archived). Throws {@link InvalidStateException} if
   * the project is archived.
   */
  public void requireNotReadOnly(UUID projectId) {
    var project =
        projectRepository
            .findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException(EntityNoun.MATTER, projectId));
    if (project.isReadOnly()) {
      throw new InvalidStateException(
          "Matter is archived", "Matter is archived. No modifications allowed.");
    }
  }

  /**
   * Requires the project to be neither CLOSED nor ARCHIVED (D-135(b)): ACTIVE and COMPLETED pass.
   * Otherwise throws {@link InvalidStateException}: "Matter is closed" / "This matter is closed.
   * Reopen it to {@code change}." or "Matter is archived" / "This matter is archived. Restore it to
   * {@code change}."
   *
   * <p>Reads the status with the row locked {@code FOR KEY SHARE} ({@link
   * ProjectRepository#findStatusForKeyShare}) until the caller's transaction ends:
   *
   * <ul>
   *   <li><b>CLOSED is serialised.</b> Matter closure and reopen lock the row {@code FOR UPDATE}
   *       ({@link ProjectRepository#lockForUpdate}) before re-running their gates, so a concurrent
   *       closure either waits for the caller's write (and its gates see it) or is waited for (and
   *       the caller sees CLOSED).
   *   <li><b>ARCHIVED is best-effort.</b> Archive and restore are plain {@code UPDATE}s ({@code FOR
   *       NO KEY UPDATE}), which do not conflict with KEY SHARE, so a write can commit on a matter
   *       archived concurrently. Accepted (orchestrator decision, PR #1911): archive has no gates,
   *       so the race allows nothing archive does not already allow. Do not make {@code
   *       archiveProject} take {@code FOR UPDATE}: automation's {@code UpdateStatusActionExecutor}
   *       archives inside a guarded transaction (its own REQUIRES_NEW, other connection) and would
   *       wait on its own caller again.
   *   <li>The same non-conflict is why an automation action that updates the matter row from inside
   *       the caller's transaction cannot hang.
   * </ul>
   *
   * The native query flushes the persistence context first (Hibernate flushes before a native
   * query), so pending inserts of the caller's own rows are written — and their foreign keys take
   * their own {@code FOR KEY SHARE} on the matter — at this point. Must run inside the caller's
   * transaction, before its writes.
   *
   * @param change what the caller is about to do, e.g. {@code "change court dates"}
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void requireNotClosed(UUID projectId, String change) {
    var status =
        projectRepository
            .findStatusForKeyShare(projectId)
            .map(ProjectStatus::valueOf)
            .orElseThrow(() -> new ResourceNotFoundException(EntityNoun.MATTER, projectId));
    switch (status) {
      case CLOSED ->
          throw new InvalidStateException(
              "Matter is closed", "This matter is closed. Reopen it to " + change + ".");
      case ARCHIVED ->
          throw new InvalidStateException(
              "Matter is archived", "This matter is archived. Restore it to " + change + ".");
      default -> {}
    }
  }

  /**
   * {@link #requireNotClosed} for a write that spans several matters (a fee note drawing on more
   * than one matter, a batch of time recordings): reads each matter's status {@code FOR KEY SHARE}
   * in id order and refuses on the first CLOSED or ARCHIVED one, naming it — "Matter "X" is closed.
   * Reopen it to {@code change}." Ids with no matter are skipped (the caller reports those itself).
   * Key-share locks never block each other, so the order only keeps the closure waits predictable.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void requireNoneClosed(Collection<UUID> projectIds, String change) {
    for (UUID projectId : new TreeSet<>(projectIds)) {
      var status = projectRepository.findStatusForKeyShare(projectId).map(ProjectStatus::valueOf);
      if (status.isEmpty() || !locksWork(status.get())) {
        continue;
      }
      String name = projectRepository.findById(projectId).map(Project::getName).orElse("");
      if (status.get() == ProjectStatus.CLOSED) {
        throw new InvalidStateException(
            "Matter is closed",
            "Matter \"%s\" is closed. Reopen it to %s.".formatted(name, change));
      }
      throw new InvalidStateException(
          "Matter is archived",
          "Matter \"%s\" is archived. Restore it to %s.".formatted(name, change));
    }
  }

  /**
   * The non-throwing form for operations that skip locked matters instead of refusing (billing-run
   * generation and preview, the firm-wide rate re-snapshot): {@code true} when the matter is CLOSED
   * or ARCHIVED, {@code false} when it is open or does not exist. Reads the status {@code FOR KEY
   * SHARE} like {@link #requireNotClosed}, so an open matter cannot close under the caller before
   * it commits.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean isClosed(UUID projectId) {
    return projectRepository
        .findStatusForKeyShare(projectId)
        .map(ProjectStatus::valueOf)
        .map(ProjectLifecycleGuard::locksWork)
        .orElse(false);
  }

  /** CLOSED and ARCHIVED lock new work and billing (founder ruling 2026-11-29). */
  private static boolean locksWork(ProjectStatus status) {
    return status == ProjectStatus.CLOSED || status == ProjectStatus.ARCHIVED;
  }

  /**
   * Requires the project to be in ACTIVE status. Throws {@link InvalidStateException} if the
   * project is not active.
   */
  public void requireActive(UUID projectId) {
    var project =
        projectRepository
            .findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException(EntityNoun.MATTER, projectId));
    if (project.getStatus() != ProjectStatus.ACTIVE) {
      throw new InvalidStateException(
          "Matter is not active",
          "Matter must be in ACTIVE status. Current status: " + project.getStatus());
    }
  }
}
