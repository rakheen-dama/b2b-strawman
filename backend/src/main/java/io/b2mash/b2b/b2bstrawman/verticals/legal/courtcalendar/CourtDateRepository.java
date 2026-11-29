package io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar;

import io.b2mash.b2b.b2bstrawman.project.ProjectStatus;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CourtDateRepository extends JpaRepository<CourtDate, UUID> {

  List<CourtDate> findByProjectIdOrderByScheduledDateAsc(UUID projectId);

  List<CourtDate> findByCustomerIdOrderByScheduledDateAsc(UUID customerId);

  @Query(
      """
      SELECT c FROM CourtDate c
      WHERE (CAST(:dateFrom AS date) IS NULL OR c.scheduledDate >= :dateFrom)
        AND (CAST(:dateTo AS date) IS NULL OR c.scheduledDate <= :dateTo)
        AND (:dateType IS NULL OR c.dateType = :dateType)
        AND (:status IS NULL OR c.status = :status)
        AND (:customerId IS NULL OR c.customerId = :customerId)
        AND (:projectId IS NULL OR c.projectId = :projectId)
      ORDER BY c.scheduledDate ASC
      """)
  Page<CourtDate> findByFilters(
      @Param("dateFrom") LocalDate dateFrom,
      @Param("dateTo") LocalDate dateTo,
      @Param("dateType") String dateType,
      @Param("status") String status,
      @Param("customerId") UUID customerId,
      @Param("projectId") UUID projectId,
      Pageable pageable);

  List<CourtDate> findByStatusInAndScheduledDateBetween(
      List<String> statuses, LocalDate from, LocalDate to);

  /**
   * The court dates the daily reminder job reminds about (D-135(b)): status in {@code statuses},
   * scheduled between {@code from} and {@code to} inclusive, on a matter whose status is not in
   * {@code excludedMatterStatuses} (CLOSED and ARCHIVED — a closed matter's hearings are not live).
   */
  @Query(
      """
      SELECT c FROM CourtDate c
      WHERE c.status IN :statuses
        AND c.scheduledDate BETWEEN :from AND :to
        AND EXISTS (
          SELECT 1 FROM Project p
          WHERE p.id = c.projectId AND p.status NOT IN :excludedMatterStatuses)
      """)
  List<CourtDate> findForReminders(
      @Param("statuses") List<String> statuses,
      @Param("from") LocalDate from,
      @Param("to") LocalDate to,
      @Param("excludedMatterStatuses") Collection<ProjectStatus> excludedMatterStatuses);

  /**
   * Counts court dates on a project whose status is in the given set AND whose scheduled date is on
   * or after the given cutoff. Used by matter closure gate {@code NO_OPEN_COURT_DATES} — a matter
   * cannot close while future court dates are scheduled (statuses {@code SCHEDULED, POSTPONED}).
   */
  long countByProjectIdAndStatusInAndScheduledDateGreaterThanEqual(
      UUID projectId, java.util.Collection<String> statuses, LocalDate cutoff);

  /**
   * The court dates {@link #countByProjectIdAndStatusInAndScheduledDateGreaterThanEqual} counts,
   * loaded — an override close cancels exactly the set the {@code NO_OPEN_COURT_DATES} gate counted
   * (founder ruling 2026-11-29).
   */
  List<CourtDate> findByProjectIdAndStatusInAndScheduledDateGreaterThanEqual(
      UUID projectId, java.util.Collection<String> statuses, LocalDate cutoff);

  /** Portal deadline backfill (Phase 89 633B, R6.4): court dates in a status from a date on. */
  List<CourtDate> findByStatusAndScheduledDateGreaterThanEqual(String status, LocalDate from);
}
