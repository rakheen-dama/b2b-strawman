package io.b2mash.b2b.b2bstrawman.customerbackend.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.config.KaziTime;
import io.b2mash.b2b.b2bstrawman.customerbackend.dto.PortalDeadlineResponse;
import io.b2mash.b2b.b2bstrawman.customerbackend.model.PortalDeadlineView;
import io.b2mash.b2b.b2bstrawman.customerbackend.repository.PortalDeadlineViewRepository;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * The portal home card is labelled "Next 14 days" and sends {@code within=14d}, which the backend
 * used to ignore (it counted the 60-day default). {@code within=<N>d} now sets the upper bound to
 * SA today + N, inclusive; the lower bound and the D-127 lookback for OVERDUE / COMPLETED /
 * CANCELLED are unchanged; {@code within} with {@code to} is a 400.
 *
 * <p>Rows are seeded straight into the portal read model under a random customer id, relative to
 * day D = the Clock bean's "today" (SA time); the service is built with a fixed clock (the {@code
 * PortalDeadlineStatusFilterLookbackIntegrationTest} pattern).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PortalDeadlineWithinWindowIntegrationTest {

  private static final String ORG_ID = "org_portal_deadline_within_window";

  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private PortalDeadlineViewRepository deadlineRepo;
  @Autowired private VerticalModuleGuard moduleGuard;
  @Autowired private Clock clock;

  private final UUID customerId = UUID.randomUUID();
  private String tenantSchema;
  private LocalDate d;

  private final UUID completedPast = UUID.randomUUID(); // D-5, COMPLETED
  private final UUID overdue = UUID.randomUUID(); // D-3, unresolved
  private final UUID dueToday = UUID.randomUUID(); // D
  private final UUID plus10 = UUID.randomUUID(); // D+10
  private final UUID completedPlus12 = UUID.randomUUID(); // D+12, COMPLETED (heard early)
  private final UUID plus14 = UUID.randomUUID(); // D+14, the last day of a 14-day window
  private final UUID plus15 = UUID.randomUUID(); // D+15, the first day outside it
  private final UUID plus40 = UUID.randomUUID(); // D+40, inside the 60-day default only

  @BeforeAll
  void setup() {
    tenantSchema =
        provisioningService
            .provisionTenant(ORG_ID, "Deadline Within Window Firm", "legal-za")
            .schemaName();
    d = LocalDate.now(clock);
    seed(completedPast, d.minusDays(5), "COMPLETED");
    seed(overdue, d.minusDays(3), "UPCOMING");
    seed(dueToday, d, "DUE_SOON");
    seed(plus10, d.plusDays(10), "UPCOMING");
    seed(completedPlus12, d.plusDays(12), "COMPLETED");
    seed(plus14, d.plusDays(14), "UPCOMING");
    seed(plus15, d.plusDays(15), "UPCOMING");
    seed(plus40, d.plusDays(40), "UPCOMING");
  }

  @Test
  void withinSetsTheUpperBoundToTodayPlusNInclusive() {
    SoftAssertions soft = new SoftAssertions();
    soft.assertThat(ids(list(at(d, 12, 0), null, null, "14d", null)))
        .as("[W1] within=14d: D..D+14, D+15 and D+40 out, overdue out (lower bound stays today)")
        .containsExactly(dueToday, plus10, completedPlus12, plus14);
    soft.assertThat(ids(list(at(d, 12, 0), null, null, "1d", null)))
        .as("[W2] within=1d: D..D+1")
        .containsExactly(dueToday);
    soft.assertThat(ids(list(at(d, 12, 0), null, null, "365d", null)))
        .as("[W3] within=365d: D..D+365")
        .containsExactly(dueToday, plus10, completedPlus12, plus14, plus15, plus40);
    soft.assertThat(ids(list(at(d, 12, 0), null, null, null, null)))
        .as("[W4] no within: the 60-day default is unchanged")
        .containsExactly(dueToday, plus10, completedPlus12, plus14, plus15, plus40);
    soft.assertThat(ids(list(at(d, 12, 0), null, null, "  ", null)))
        .as("[W5] a blank within counts as not sent")
        .containsExactly(dueToday, plus10, completedPlus12, plus14, plus15, plus40);
    soft.assertAll();
  }

  @Test
  void withinUsesTheSaCalendarDay() {
    // 23:30 SAST on D is still D in SA (21:30 UTC); 00:30 SAST on D+1 is D+1 in SA but still D in
    // UTC (22:30 UTC). The window follows the SA day both times.
    SoftAssertions soft = new SoftAssertions();
    soft.assertThat(ids(list(at(d, 23, 30), null, null, "14d", null)))
        .as("[S1] late on D (SA): the window ends at D+14")
        .containsExactly(dueToday, plus10, completedPlus12, plus14);
    soft.assertThat(ids(list(at(d.plusDays(1), 0, 30), null, null, "14d", null)))
        .as("[S2] just after midnight on D+1 (SA): D+1..D+15")
        .containsExactly(plus10, completedPlus12, plus14, plus15);
    soft.assertAll();
  }

  @Test
  void withinKeepsTheLookbackAndAnExplicitFrom() {
    SoftAssertions soft = new SoftAssertions();
    soft.assertThat(ids(list(at(d, 12, 0), null, null, "14d", "OVERDUE")))
        .as("[L1] OVERDUE + within=14d: no lower bound (D-127)")
        .containsExactly(overdue);
    soft.assertThat(ids(list(at(d, 12, 0), null, null, "14d", "COMPLETED")))
        .as("[L2] COMPLETED + within=14d: past completed and up to D+14")
        .containsExactly(completedPast, completedPlus12);
    soft.assertThat(ids(list(at(d, 12, 0), d.plusDays(11), null, "14d", null)))
        .as("[L3] explicit from=D+11 with within=14d: D+11..D+14")
        .containsExactly(completedPlus12, plus14);
    soft.assertAll();
  }

  @Test
  void badWithinOrWithinWithToIsABadRequest() {
    Clock noon = at(d, 12, 0);
    for (String bad : List.of("0d", "366d", "14", "14D", "-1d", "1.5d", "d", "1000d", "14days")) {
      assertThatThrownBy(() -> list(noon, null, null, bad, null))
          .as(bad)
          .isInstanceOf(InvalidStateException.class)
          .hasMessageContaining("within must be a whole number of days from 1d to 365d");
    }
    assertThatThrownBy(() -> list(noon, null, d.plusDays(30), "14d", null))
        .isInstanceOf(InvalidStateException.class)
        .hasMessageContaining("Send either within or to, not both");
    // An explicit from after the within upper bound is the existing range 400.
    assertThatThrownBy(() -> list(noon, d.plusDays(20), null, "14d", null))
        .isInstanceOf(InvalidStateException.class)
        .hasMessageContaining("from must be on or before to");
  }

  // ── helpers ──

  private void seed(UUID id, LocalDate dueDate, String storedStatus) {
    deadlineRepo.upsert(
        new PortalDeadlineView(
            id,
            "COURT_DATE",
            customerId,
            UUID.randomUUID(),
            "COURT_DATE",
            "Hearing " + dueDate,
            dueDate,
            storedStatus,
            null,
            null));
  }

  /** A clock fixed at {@code hour:minute} SA time on {@code day}. */
  private static Clock at(LocalDate day, int hour, int minute) {
    return Clock.fixed(
        day.atTime(LocalTime.of(hour, minute)).atZone(KaziTime.ZONE).toInstant(), KaziTime.ZONE);
  }

  private List<PortalDeadlineResponse> list(
      Clock fixed, LocalDate from, LocalDate to, String within, String status) {
    var service = new PortalDeadlineService(deadlineRepo, moduleGuard, fixed);
    return inCustomer(() -> service.listForContact(from, to, within, status));
  }

  private static List<UUID> ids(List<PortalDeadlineResponse> rows) {
    return rows.stream().map(PortalDeadlineResponse::id).toList();
  }

  /** Portal-contact scope: tenant + org for the module gate, customer for the row scoping. */
  private <T> T inCustomer(Callable<T> action) {
    try {
      return ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
          .where(RequestScopes.ORG_ID, ORG_ID)
          .where(RequestScopes.CUSTOMER_ID, customerId)
          .call(action::call);
    } catch (RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }
}
