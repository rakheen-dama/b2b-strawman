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

public interface PrescriptionTrackerRepository extends JpaRepository<PrescriptionTracker, UUID> {

  List<PrescriptionTracker> findByProjectIdOrderByPrescriptionDateAsc(UUID projectId);

  List<PrescriptionTracker> findByStatusInAndPrescriptionDateBetween(
      List<String> statuses, LocalDate from, LocalDate to);

  List<PrescriptionTracker> findByStatusInAndPrescriptionDateLessThanEqual(
      List<String> statuses, LocalDate to);

  /**
   * The prescription-warning job's trackers: status in {@code statuses}, prescription date on or
   * before {@code to}, on a matter whose status is not in {@code excludedMatterStatuses} (CLOSED
   * and ARCHIVED — a closed matter's work is locked, founder ruling 2026-11-29; mirrors {@link
   * CourtDateRepository#findForReminders}).
   */
  @Query(
      """
      SELECT p FROM PrescriptionTracker p
      WHERE p.status IN :statuses
        AND p.prescriptionDate <= :to
        AND EXISTS (
          SELECT 1 FROM Project m
          WHERE m.id = p.projectId AND m.status NOT IN :excludedMatterStatuses)
      """)
  List<PrescriptionTracker> findForWarnings(
      @Param("statuses") List<String> statuses,
      @Param("to") LocalDate to,
      @Param("excludedMatterStatuses") Collection<ProjectStatus> excludedMatterStatuses);

  /**
   * Counts prescription trackers on a project whose status is in the given set. Used by matter
   * closure gate {@code NO_OPEN_PRESCRIPTIONS} (statuses {@code RUNNING, WARNED}).
   */
  long countByProjectIdAndStatusIn(UUID projectId, java.util.Collection<String> statuses);

  /**
   * The trackers {@link #countByProjectIdAndStatusIn} counts, loaded — an override close stops
   * exactly the set the {@code NO_OPEN_PRESCRIPTIONS} gate counted (founder ruling 2026-11-29).
   */
  List<PrescriptionTracker> findByProjectIdAndStatusIn(
      UUID projectId, java.util.Collection<String> statuses);

  /**
   * Of the trackers {@link #countByProjectIdAndStatusIn} counts, those whose last day to serve is
   * before {@code today} — they have prescribed, and an override close sets them EXPIRED, not
   * STOPPED ({@code PrescriptionTrackerService.hasPrescribed}, founder ruling 2026-11-29).
   */
  long countByProjectIdAndStatusInAndPrescriptionDateBefore(
      UUID projectId, java.util.Collection<String> statuses, LocalDate today);

  /**
   * Portal deadline backfill (Phase 89 633B): trackers not in the given (dead) statuses whose
   * prescription date is on or after {@code from}.
   */
  List<PrescriptionTracker> findByStatusNotInAndPrescriptionDateGreaterThanEqual(
      java.util.Collection<String> statuses, LocalDate from);

  @Query(
      """
      SELECT p FROM PrescriptionTracker p
      WHERE (:status IS NULL OR p.status = :status)
        AND (:customerId IS NULL OR p.customerId = :customerId)
        AND (:projectId IS NULL OR p.projectId = :projectId)
      ORDER BY p.prescriptionDate ASC
      """)
  Page<PrescriptionTracker> findByFilters(
      @Param("status") String status,
      @Param("customerId") UUID customerId,
      @Param("projectId") UUID projectId,
      Pageable pageable);
}
