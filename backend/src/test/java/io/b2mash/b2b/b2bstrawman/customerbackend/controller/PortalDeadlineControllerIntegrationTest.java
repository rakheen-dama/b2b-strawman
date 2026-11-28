package io.b2mash.b2b.b2bstrawman.customerbackend.controller;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.customerbackend.controller.PortalDeadlineControllerIntegrationTest.ModuleGuardTestConfig;
import io.b2mash.b2b.b2bstrawman.customerbackend.model.PortalDeadlineView;
import io.b2mash.b2b.b2bstrawman.customerbackend.repository.PortalDeadlineViewRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.OrgSchemaMappingRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.portal.PortalContact;
import io.b2mash.b2b.b2bstrawman.portal.PortalContactService;
import io.b2mash.b2b.b2bstrawman.portal.PortalJwtService;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Integration tests for {@link PortalDeadlineController} (Epic 497A). Covers the scenarios
 * specified in task 497.7 plus review-driven additions:
 *
 * <ol>
 *   <li>Default range (no {@code from}/{@code to}) returns the next-60-day deadlines.
 *   <li>{@code status=OVERDUE} filter narrows the response to overdue rows only.
 *   <li>Tenant without the {@code deadlines} module → 404 on the list endpoint with a
 *       deadline-specific ProblemDetail (ADR-254: portal hides disabled modules).
 *   <li>Detail endpoint resolves a row by {@code (sourceEntity, id)}.
 *   <li>Detail endpoint also returns 404 when the {@code deadlines} module is disabled.
 *   <li>Detail endpoint enforces per-customer scoping — a portal contact scoped to customer A
 *       cannot read customer B's deadline by guessing {@code (sourceEntity, id)} (ADR-253).
 *   <li>{@code within=<N>d} narrows the upper bound to today+N; a bad value, or {@code within}
 *       together with {@code to}, is a 400 ProblemDetail.
 * </ol>
 *
 * <p>The {@link VerticalModuleGuard} mock is declared once in a {@link TestConfiguration} rather
 * than via {@code @MockitoBean} on the test class — per backend/CLAUDE.md, sharing a single mock
 * definition across tests avoids context-cache churn.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ModuleGuardTestConfig.class})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PortalDeadlineControllerIntegrationTest {

  private static final String DEADLINES_MODULE = "deadlines";

  private static final String ORG_LEGAL = "org_portal_deadline_ctrl_legal";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private PortalContactService portalContactService;
  @Autowired private PortalJwtService portalJwtService;
  @Autowired private OrgSchemaMappingRepository orgSchemaMappingRepository;
  @Autowired private PortalDeadlineViewRepository deadlineRepo;
  @Autowired private VerticalModuleGuard moduleGuard;

  private UUID legalCustomerId;
  private String legalPortalToken;

  // Second customer in the same tenant used to exercise cross-customer isolation on the detail
  // endpoint. The portal schema is shared across customers and is keyed on customer_id; a missing
  // scope check would let customer A pull customer B's deadline by guessing a UUID.
  private UUID otherCustomerId;
  private UUID otherCustomerDeadlineId;

  // Seeded deadline ids — stable across tests so the detail endpoint scenario can look up a
  // known-good row. All rows belong to legalCustomerId so default-range covers them.
  private UUID upcomingId;
  private UUID dueSoonId;
  private UUID overdueId;
  // A far-future row (90 days out) to prove the default 60-day window excludes it.
  private UUID farFutureId;

  /**
   * Extracts the {@link VerticalModuleGuard} mock into a shared {@code @TestConfiguration}.
   * Multiple portal-controller integration tests need the same mock; declaring it once here avoids
   * a distinct Spring context cache key per test and keeps this test within the CLAUDE.md rule on
   * {@code @MockitoBean} overuse.
   */
  @TestConfiguration
  static class ModuleGuardTestConfig {
    @Bean
    @Primary
    VerticalModuleGuard moduleGuard() {
      return Mockito.mock(VerticalModuleGuard.class);
    }
  }

  @BeforeAll
  void setup() throws Exception {
    provisioningService.provisionTenant(ORG_LEGAL, "Portal Deadline Ctrl — Legal", "legal-za");
    UUID legalMemberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_LEGAL,
                "user_deadline_ctrl_legal_owner",
                "deadline-ctrl-legal-owner@test.com",
                "Lee Owner",
                "owner"));
    String legalSchema =
        orgSchemaMappingRepository.findByClerkOrgId(ORG_LEGAL).orElseThrow().getSchemaName();

    ScopedValue.where(RequestScopes.TENANT_ID, legalSchema)
        .where(RequestScopes.ORG_ID, ORG_LEGAL)
        .where(RequestScopes.MEMBER_ID, legalMemberId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .run(
            () -> {
              var customer =
                  customerRepository.save(
                      TestCustomerFactory.createActiveCustomer(
                          "Legal Deadline Customer", "legal-deadline@test.com", legalMemberId));
              legalCustomerId = customer.getId();
              portalContactService.createContact(
                  ORG_LEGAL,
                  legalCustomerId,
                  "legal-deadline-contact@test.com",
                  "Legal Portal Contact",
                  PortalContact.ContactRole.PRIMARY);

              var otherCustomer =
                  customerRepository.save(
                      TestCustomerFactory.createActiveCustomer(
                          "Other Deadline Customer", "other-deadline@test.com", legalMemberId));
              otherCustomerId = otherCustomer.getId();
            });

    legalPortalToken = portalJwtService.issueToken(legalCustomerId, ORG_LEGAL);

    // Seed 4 deadline rows directly via the repo — controller tests must not drive the event
    // path (that's the sync-service test's job). Use relative dates anchored on today so the
    // default 60-day window matches regardless of when CI runs.
    LocalDate today = LocalDate.now();
    upcomingId = UUID.randomUUID();
    deadlineRepo.upsert(
        new PortalDeadlineView(
            upcomingId,
            "FILING_SCHEDULE",
            legalCustomerId,
            null,
            "FILING",
            "VAT 201 filing",
            today.plusDays(30),
            "UPCOMING",
            "Quarterly VAT return",
            Instant.now()));
    dueSoonId = UUID.randomUUID();
    deadlineRepo.upsert(
        new PortalDeadlineView(
            dueSoonId,
            "COURT_DATE",
            legalCustomerId,
            null,
            "COURT_DATE",
            "Motion hearing",
            today.plusDays(5),
            "DUE_SOON",
            "First motion hearing",
            Instant.now()));
    overdueId = UUID.randomUUID();
    deadlineRepo.upsert(
        new PortalDeadlineView(
            overdueId,
            "PRESCRIPTION_TRACKER",
            legalCustomerId,
            null,
            "PRESCRIPTION",
            "Prescription deadline",
            today.minusDays(3),
            "OVERDUE",
            "Claim prescribes",
            Instant.now()));
    farFutureId = UUID.randomUUID();
    deadlineRepo.upsert(
        new PortalDeadlineView(
            farFutureId,
            "CUSTOM_FIELD_DATE",
            legalCustomerId,
            null,
            "CUSTOM_DATE",
            "Annual review",
            today.plusDays(90),
            "UPCOMING",
            "Annual retainer review",
            Instant.now()));

    // Seed a deadline owned by the OTHER customer so the cross-customer isolation test has
    // something to try to read with the legal portal token.
    otherCustomerDeadlineId = UUID.randomUUID();
    deadlineRepo.upsert(
        new PortalDeadlineView(
            otherCustomerDeadlineId,
            "FILING_SCHEDULE",
            otherCustomerId,
            null,
            "FILING",
            "Other customer filing",
            today.plusDays(20),
            "UPCOMING",
            "Confidential deadline",
            Instant.now()));

    // Default: deadlines module enabled. Individual tests flip off/on as needed.
    when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);
    when(moduleGuard.getEnabledModules()).thenReturn(Set.of(DEADLINES_MODULE));
  }

  // ==========================================================================
  // Scenario 1 — default range returns the next-60-day deadlines
  // ==========================================================================

  @Test
  void list_defaultRangeReturnsNextSixtyDayDeadlines() throws Exception {
    when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);

    // today..today+60d covers upcoming (today+30), dueSoon (today+5). It EXCLUDES overdue
    // (today-3, before today) and farFuture (today+90, past the 60-day window). Ordered by
    // due_date ASC, so dueSoon is first.
    mockMvc
        .perform(get("/portal/deadlines").header("Authorization", "Bearer " + legalPortalToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].id").value(dueSoonId.toString()))
        .andExpect(jsonPath("$[0].status").value("DUE_SOON"))
        .andExpect(jsonPath("$[1].id").value(upcomingId.toString()))
        .andExpect(jsonPath("$[1].status").value("UPCOMING"))
        .andExpect(jsonPath("$[?(@.id == '" + overdueId + "')]").isEmpty())
        .andExpect(jsonPath("$[?(@.id == '" + farFutureId + "')]").isEmpty());
  }

  // ==========================================================================
  // Scenario 2 — status=OVERDUE filter narrows to overdue only
  // ==========================================================================

  @Test
  void list_statusOverdueFilterNarrowsToOverdueOnly() throws Exception {
    when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);

    // Widen the date range to include overdue (today-3). Without an explicit `from` that dips
    // into the past the default today..today+60d window would exclude it — so supply from.
    mockMvc
        .perform(
            get("/portal/deadlines")
                .param("from", LocalDate.now().minusDays(30).toString())
                .param("status", "OVERDUE")
                .header("Authorization", "Bearer " + legalPortalToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].id").value(overdueId.toString()))
        .andExpect(jsonPath("$[0].status").value("OVERDUE"))
        .andExpect(jsonPath("$[0].sourceEntity").value("PRESCRIPTION_TRACKER"));
  }

  // ==========================================================================
  // Scenario 3 — module disabled tenant → 404 + deadline-specific ProblemDetail
  // ==========================================================================

  @Test
  void list_returns404WhenDeadlinesModuleIsDisabled() throws Exception {
    when(moduleGuard.isModuleEnabled(anyString())).thenReturn(false);

    try {
      mockMvc
          .perform(get("/portal/deadlines").header("Authorization", "Bearer " + legalPortalToken))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.status").value(404))
          .andExpect(jsonPath("$.title").value("Deadlines not available"))
          .andExpect(
              jsonPath("$.detail")
                  .value("Deadline visibility is not available for this organization"));
    } finally {
      // Restore default for subsequent PER_CLASS tests.
      when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);
    }
  }

  // ==========================================================================
  // Scenario 4 — detail endpoint resolves (sourceEntity, id)
  // ==========================================================================

  @Test
  void get_detailEndpointResolvesBySourceEntityAndId() throws Exception {
    when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);

    mockMvc
        .perform(
            get("/portal/deadlines/{sourceEntity}/{id}", "FILING_SCHEDULE", upcomingId)
                .header("Authorization", "Bearer " + legalPortalToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(upcomingId.toString()))
        .andExpect(jsonPath("$.sourceEntity").value("FILING_SCHEDULE"))
        .andExpect(jsonPath("$.deadlineType").value("FILING"))
        .andExpect(jsonPath("$.label").value("VAT 201 filing"))
        .andExpect(jsonPath("$.status").value("UPCOMING"));
  }

  // ==========================================================================
  // Scenario 5 — detail endpoint also 404s when module disabled
  // ==========================================================================

  @Test
  void get_detailEndpointReturns404WhenDeadlinesModuleIsDisabled() throws Exception {
    when(moduleGuard.isModuleEnabled(anyString())).thenReturn(false);

    try {
      mockMvc
          .perform(
              get("/portal/deadlines/{sourceEntity}/{id}", "FILING_SCHEDULE", upcomingId)
                  .header("Authorization", "Bearer " + legalPortalToken))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.status").value(404))
          .andExpect(jsonPath("$.title").value("Deadlines not available"))
          .andExpect(
              jsonPath("$.detail")
                  .value("Deadline visibility is not available for this organization"));
    } finally {
      when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);
    }
  }

  // ==========================================================================
  // Scenario 6 — cross-customer isolation on the detail endpoint (ADR-253)
  // ==========================================================================

  @Test
  void get_detailEndpointCannotReadAnotherCustomersDeadline() throws Exception {
    when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);

    // Direct hit on the OTHER customer's deadline using the legal customer's portal token must
    // 404, not 200 — the portal schema is keyed on customer_id and a portal contact scoped to
    // legalCustomerId must never surface another customer's row.
    mockMvc
        .perform(
            get("/portal/deadlines/{sourceEntity}/{id}", "FILING_SCHEDULE", otherCustomerDeadlineId)
                .header("Authorization", "Bearer " + legalPortalToken))
        .andExpect(status().isNotFound());
  }

  // ==========================================================================
  // Scenario 7 — within=<N>d sets the upper bound to SA today + N (portal home card)
  // ==========================================================================

  @Test
  void list_within14dLimitsTheWindowToTheNextFourteenDays() throws Exception {
    when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);

    // The home card sends within=14d: dueSoon (today+5) is in, upcoming (today+30) is out — the
    // 60-day default used to count it. The lower bound stays today, so overdue stays out.
    mockMvc
        .perform(
            get("/portal/deadlines")
                .param("within", "14d")
                .header("Authorization", "Bearer " + legalPortalToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].id").value(dueSoonId.toString()));
  }

  @Test
  void list_withinRejectsAValueThatIsNotOneTo365Days() throws Exception {
    when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);

    for (String bad : new String[] {"14", "0d", "366d", "-1d", "abc", "14days", "1.5d", "d"}) {
      mockMvc
          .perform(
              get("/portal/deadlines")
                  .param("within", bad)
                  .header("Authorization", "Bearer " + legalPortalToken))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.status").value(400))
          .andExpect(jsonPath("$.title").value("Invalid window"))
          .andExpect(
              jsonPath("$.detail").value("within must be a whole number of days from 1d to 365d"));
    }
  }

  @Test
  void list_withinAndToTogetherIsABadRequest() throws Exception {
    when(moduleGuard.isModuleEnabled(DEADLINES_MODULE)).thenReturn(true);

    mockMvc
        .perform(
            get("/portal/deadlines")
                .param("within", "14d")
                .param("to", LocalDate.now().plusDays(30).toString())
                .header("Authorization", "Bearer " + legalPortalToken))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Invalid window"))
        .andExpect(jsonPath("$.detail").value("Send either within or to, not both"));
  }
}
