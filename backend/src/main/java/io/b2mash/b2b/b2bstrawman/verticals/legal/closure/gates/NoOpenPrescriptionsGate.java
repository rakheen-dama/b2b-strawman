package io.b2mash.b2b.b2bstrawman.verticals.legal.closure.gates;

import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.ClosureGate;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.GateResult;
import io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar.PrescriptionTrackerRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar.PrescriptionTrackerService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Gate 6 — no prescription trackers on the matter may remain in RUNNING or WARNED status (Phase 67
 * §67.3.4 gate 6). An override close resolves exactly this set ({@link
 * PrescriptionTrackerService#resolveOpenTrackersOnOverrideClose}, founder ruling 2026-11-29).
 *
 * <p>Pass/fail and the count are by stored status, unchanged. A failing result's detail also
 * carries {@code expiredCount}: how many of them are past their last day to serve ({@link
 * PrescriptionTrackerService#hasPrescribed}, same clock), which an override close marks EXPIRED
 * instead of STOPPED — the close dialog reads it, so it and the close agree on "today".
 */
@Component
public class NoOpenPrescriptionsGate implements ClosureGate {

  static final String CODE = "NO_OPEN_PRESCRIPTIONS";

  private final PrescriptionTrackerRepository prescriptionTrackerRepository;
  private final Clock clock;

  public NoOpenPrescriptionsGate(
      PrescriptionTrackerRepository prescriptionTrackerRepository, Clock clock) {
    this.prescriptionTrackerRepository = prescriptionTrackerRepository;
    this.clock = clock;
  }

  @Override
  public String code() {
    return CODE;
  }

  @Override
  public int order() {
    return 6;
  }

  @Override
  public GateResult evaluate(Project project) {
    long count =
        prescriptionTrackerRepository.countByProjectIdAndStatusIn(
            project.getId(), PrescriptionTrackerService.OPEN_STATUSES);
    if (count == 0) {
      return new GateResult(true, CODE, "No prescription timers still running.", Map.of());
    }
    long expiredCount =
        prescriptionTrackerRepository.countByProjectIdAndStatusInAndPrescriptionDateBefore(
            project.getId(), PrescriptionTrackerService.OPEN_STATUSES, LocalDate.now(clock));
    return new GateResult(
        false,
        CODE,
        "%d prescription timers still running.".formatted(count),
        Map.of("count", count, "expiredCount", expiredCount));
  }
}
