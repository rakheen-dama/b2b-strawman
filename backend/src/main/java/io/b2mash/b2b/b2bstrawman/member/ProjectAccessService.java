package io.b2mash.b2b.b2bstrawman.member;

import io.b2mash.b2b.b2bstrawman.exception.EntityNoun;
import io.b2mash.b2b.b2bstrawman.exception.ForbiddenException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.multitenancy.ActorContext;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.security.Roles;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectAccessService {

  private final ProjectMemberRepository projectMemberRepository;
  private final ProjectRepository projectRepository;

  public ProjectAccessService(
      ProjectMemberRepository projectMemberRepository, ProjectRepository projectRepository) {
    this.projectMemberRepository = projectMemberRepository;
    this.projectRepository = projectRepository;
  }

  @Transactional(readOnly = true)
  public ProjectAccess checkAccess(UUID projectId, ActorContext actor) {
    if (Roles.ORG_OWNER.equals(actor.orgRole())) {
      if (!projectExistsInTenant(projectId)) {
        return ProjectAccess.DENIED;
      }
      var projectRole = lookupProjectRole(projectId, actor.memberId());
      return new ProjectAccess(true, true, true, true, projectRole);
    }

    if (Roles.ORG_ADMIN.equals(actor.orgRole())) {
      if (!projectExistsInTenant(projectId)) {
        return ProjectAccess.DENIED;
      }
      var projectRole = lookupProjectRole(projectId, actor.memberId());
      return new ProjectAccess(true, true, true, false, projectRole);
    }

    // org:member — access depends on project membership
    return projectMemberRepository
        .findByProjectIdAndMemberId(projectId, actor.memberId())
        .map(
            pm -> {
              boolean isLead = Roles.PROJECT_LEAD.equals(pm.getProjectRole());
              return new ProjectAccess(true, isLead, isLead, false, pm.getProjectRole());
            })
        .orElse(ProjectAccess.DENIED);
  }

  /**
   * Checks access and throws ResourceNotFoundException if the caller cannot view the project. This
   * provides security-by-obscurity: unauthorized users see "not found" rather than "forbidden".
   *
   * <p>A refusal does not mark the caller's transaction rollback-only: it is a read-only check, and
   * a caller that handles the refusal (an AI skill recording a FAILED execution, G89-F56/F58) must
   * see it, not an {@code UnexpectedRollbackException} on commit. A caller that lets it propagate
   * still rolls back as usual.
   */
  @Transactional(readOnly = true, noRollbackFor = ResourceNotFoundException.class)
  public ProjectAccess requireViewAccess(UUID projectId, ActorContext actor) {
    var access = checkAccess(projectId, actor);
    if (!access.canView()) {
      throw new ResourceNotFoundException(EntityNoun.MATTER, projectId);
    }
    return access;
  }

  /**
   * Checks access and throws ForbiddenException if the caller cannot edit the project. Non-members
   * get 404 (not 403) via requireViewAccess.
   */
  @Transactional(readOnly = true)
  public ProjectAccess requireEditAccess(UUID projectId, ActorContext actor) {
    var access = requireViewAccess(projectId, actor);
    if (!access.canEdit()) {
      throw new ForbiddenException(
          "Cannot edit matter", "You do not have permission to edit matter " + projectId);
    }
    return access;
  }

  /**
   * Verifies the project exists in the current tenant schema using a JPQL query scoped via
   * search_path. An existence query, not a load: an access check must not put the matter into the
   * persistence context, because {@code ProjectLifecycleGuard.requireNotClosed} reads it {@code FOR
   * SHARE} afterwards and must be the transaction's first load of it to see its current status.
   */
  private boolean projectExistsInTenant(UUID projectId) {
    return projectRepository.existsById(projectId);
  }

  private String lookupProjectRole(UUID projectId, UUID memberId) {
    return projectMemberRepository
        .findByProjectIdAndMemberId(projectId, memberId)
        .map(ProjectMember::getProjectRole)
        .orElse(null);
  }
}
