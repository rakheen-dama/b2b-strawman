package io.b2mash.b2b.b2bstrawman.project;

import io.b2mash.b2b.b2bstrawman.exception.EntityNoun;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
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
   * ProjectRepository#findStatusForKeyShare}) until the caller's transaction ends, so a concurrent
   * closure or reopen (which locks the row {@code FOR UPDATE} before re-running its gates) either
   * waits for the caller's write or is waited for. KEY SHARE does not block an ordinary status
   * {@code UPDATE} of the matter from another transaction (an automation action run inside the
   * caller), so that cannot hang. Must run inside the caller's transaction, before its writes.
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
