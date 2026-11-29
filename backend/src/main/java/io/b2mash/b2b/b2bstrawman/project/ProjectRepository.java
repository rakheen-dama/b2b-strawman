package io.b2mash.b2b.b2bstrawman.project;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

  /**
   * The matter row {@code FOR SHARE} (D-135(b)): a write that is refused on a closed matter reads
   * the status under this lock, so a concurrent close (which takes {@link #findByIdForUpdate})
   * waits for it or is waited for — never both acting on a stale status. Must be the transaction's
   * FIRST load of the matter: a query does not refresh an entity already in the persistence
   * context.
   */
  @Lock(LockModeType.PESSIMISTIC_READ)
  @Query("select p from Project p where p.id = :id")
  Optional<Project> findByIdForShare(@Param("id") UUID id);

  /**
   * The matter row {@code FOR UPDATE}: matter closure and reopen read the status (and closure
   * re-runs its gates) and then change it, so they hold the row against a concurrent {@link
   * #findByIdForShare} reader. Must be the transaction's first load of the matter.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from Project p where p.id = :id")
  Optional<Project> findByIdForUpdate(@Param("id") UUID id);

  @Query(
      """
      SELECT new io.b2mash.b2b.b2bstrawman.project.MatterWithRole(
          p, pm.projectRole
      )
      FROM Project p JOIN ProjectMember pm ON p.id = pm.projectId
      WHERE pm.memberId = :memberId
      ORDER BY p.createdAt DESC
      """)
  List<MatterWithRole> findProjectsForMember(@Param("memberId") UUID memberId);

  @Query(
      """
      SELECT new io.b2mash.b2b.b2bstrawman.project.MatterWithRole(
          p, pm.projectRole
      )
      FROM Project p LEFT JOIN ProjectMember pm
        ON p.id = pm.projectId AND pm.memberId = :memberId
      ORDER BY p.createdAt DESC
      """)
  List<MatterWithRole> findAllProjectsWithRole(@Param("memberId") UUID memberId);

  /** Lists all projects for an org-level user (admin/owner), optionally filtered by status. */
  @Query(
      """
      SELECT new io.b2mash.b2b.b2bstrawman.project.MatterWithRole(
          p, pm.projectRole
      )
      FROM Project p LEFT JOIN ProjectMember pm
        ON p.id = pm.projectId AND pm.memberId = :memberId
      WHERE :status IS NULL OR p.status = :status
      ORDER BY p.createdAt DESC
      """)
  List<MatterWithRole> findAllProjectsWithRoleAndStatus(
      @Param("memberId") UUID memberId, @Param("status") ProjectStatus status);

  /**
   * Finds all projects in the current tenant schema with the given status. Used by the scheduled
   * automation fan-out (OBS-505) to enumerate active matters for project-scoped scheduled rules.
   */
  List<Project> findByStatus(ProjectStatus status);

  /** Finds all projects linked to a specific customer. */
  @Query("SELECT p FROM Project p WHERE p.customerId = :customerId ORDER BY p.createdAt DESC")
  List<Project> findByCustomerId(@Param("customerId") UUID customerId);

  // --- Take-on dedup (Phase 93 656A, §17.3.6) ---

  /** Native projection of the fields the matters take-on dedup compares. */
  interface MatterDedupCandidate {
    UUID getId();

    UUID getCustomerId();

    String getName();

    String getReferenceNumber();
  }

  /** Every matter the matters take-on dry run could match: loaded once per validation (X2). */
  @Query(
      nativeQuery = true,
      value =
          "SELECT id, customer_id AS \"customerId\", name, reference_number AS \"referenceNumber\""
              + " FROM projects")
  List<MatterDedupCandidate> findTakeOnDedupCandidates();

  /**
   * A matter with this reference number — the matters take-on commit re-check, compared trimmed and
   * case-insensitively exactly as the dry run does.
   */
  @Query(
      nativeQuery = true,
      value =
          "SELECT id FROM projects WHERE lower(btrim(reference_number)) = lower(btrim(:ref))"
              + " ORDER BY created_at LIMIT 1")
  Optional<UUID> findIdByReferenceNumber(@Param("ref") String referenceNumber);

  /**
   * A matter of this client with this name — the matters take-on commit re-check, compared trimmed
   * and case-insensitively exactly as the dry run does (D-127).
   */
  @Query(
      nativeQuery = true,
      value =
          "SELECT id FROM projects WHERE customer_id = :customerId"
              + " AND lower(btrim(name)) = lower(btrim(:name)) ORDER BY created_at LIMIT 1")
  Optional<UUID> findIdByCustomerIdAndName(
      @Param("customerId") UUID customerId, @Param("name") String name);

  /** Counts projects linked to a specific customer. */
  @Query("SELECT COUNT(p) FROM Project p WHERE p.customerId = :customerId")
  long countByCustomerId(@Param("customerId") UUID customerId);

  /** Finds active projects with a due date before the given date (overdue). */
  @Query(
      """
      SELECT p FROM Project p
      WHERE p.status = :status
        AND p.dueDate < :dueDate
      ORDER BY p.dueDate ASC
      """)
  List<Project> findByStatusAndDueDateBefore(
      @Param("status") ProjectStatus status, @Param("dueDate") LocalDate dueDate);

  /** Counts projects with ACTIVE status in the current tenant schema. */
  @Query("SELECT COUNT(p) FROM Project p WHERE p.status = :status")
  long countActiveProjects(@Param("status") ProjectStatus status);

  /**
   * JPQL-based batch find by IDs. JPQL queries run against the current tenant schema (search_path
   * isolation), unlike JpaRepository.findAllById which uses EntityManager.find directly.
   */

  /** JPQL-based batch find by IDs — respects tenant schema isolation (unlike findAllById). */
  @Query("SELECT p FROM Project p WHERE p.id IN :ids")
  List<Project> findByIdIn(@Param("ids") Collection<UUID> ids);

  /** Batch-loads projects for multiple customers in a single query. */
  @Query("SELECT p FROM Project p WHERE p.customerId IN :customerIds ORDER BY p.createdAt DESC")
  List<Project> findByCustomerIdIn(@Param("customerIds") Collection<UUID> customerIds);

  /**
   * Fuzzy and substring name search for conflict checking. Matches projects where the search term
   * appears as a substring (case-insensitive) OR has pg_trgm similarity above the threshold. This
   * dual approach catches both exact substring matches (e.g., "Mokoena" in "vs Mokoena") and fuzzy
   * matches (e.g., "Mokwena" vs "Mokoena").
   */
  @Query(
      value =
          "SELECT * FROM projects"
              + " WHERE lower(name) LIKE '%' || lower(:name) || '%'"
              + " OR public.similarity(lower(name), lower(:name)) > :threshold"
              + " ORDER BY public.similarity(lower(name), lower(:name)) DESC"
              + " LIMIT :maxResults",
      nativeQuery = true)
  List<Project> findBySimilarName(
      @Param("name") String name,
      @Param("threshold") double threshold,
      @Param("maxResults") int maxResults);

  /**
   * One Diary (Phase 87, §12.3.2): ACTIVE matters due in [from, to], optionally narrowed to one
   * matter and/or to the matters a member belongs to (null memberId = owner/admin, no restriction).
   */
  @Query(
      """
      SELECT p FROM Project p
      WHERE p.dueDate BETWEEN :from AND :to
        AND p.status = 'ACTIVE'
        AND (:projectId IS NULL OR p.id = :projectId)
        AND (:memberId IS NULL OR p.id IN (
              SELECT pm.projectId FROM ProjectMember pm WHERE pm.memberId = :memberId))
      """)
  List<Project> findActiveDueBetweenForDiary(
      @Param("from") LocalDate from,
      @Param("to") LocalDate to,
      @Param("projectId") UUID projectId,
      @Param("memberId") UUID memberId);
}
