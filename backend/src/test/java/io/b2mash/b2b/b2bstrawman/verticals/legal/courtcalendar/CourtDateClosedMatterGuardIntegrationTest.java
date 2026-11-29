package io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.config.KaziTime;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * D-135(b) (founder, 2026-11-28): a closed matter's court dates cannot be changed — the user
 * reopens the matter first. Every court-date write (create, edit, postpone, cancel, record outcome,
 * edit outcome, reopen) on a CLOSED or ARCHIVED matter is refused with a 400 ProblemDetail and
 * writes nothing; reads still work; an ACTIVE or COMPLETED matter is unaffected, and reopening the
 * matter makes the writes work again.
 *
 * <p>Driven over HTTP so the endpoints, the matter-closure flow and the ProblemDetail are covered.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CourtDateClosedMatterGuardIntegrationTest {
  private static final String ORG_ID = "org_court_closed_matter_guard";
  private static final String OWNER = "user_court_closed_guard_owner";

  /** The ProblemDetail title and detail per locked status: closed → reopen, archived → restore. */
  private static final Map<String, List<String>> REFUSAL =
      Map.of(
          "CLOSED",
          List.of("Matter is closed", "This matter is closed. Reopen it to change court dates."),
          "ARCHIVED",
          List.of(
              "Matter is archived", "This matter is archived. Restore it to change court dates."));

  private static final String OVERRIDE_JUSTIFICATION =
      "Senior partner approved closing with open court dates for this test.";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private CourtDateRepository courtDateRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private String tenantSchema;
  private UUID memberId;
  private UUID customerId;

  @BeforeAll
  void setup() throws Exception {
    tenantSchema =
        provisioningService
            .provisionTenant(ORG_ID, "Court Closed Matter Guard Org", null)
            .schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                OWNER,
                "court_closed_guard@test.com",
                "Court Closed Guard Owner",
                "owner"));
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var settings = orgSettingsService.getOrCreateForCurrentTenant();
                  settings.setEnabledModules(List.of("court_calendar", "matter_closure"));
                  orgSettingsRepository.save(settings);
                  customerId =
                      customerRepository
                          .saveAndFlush(
                              createActiveCustomer(
                                  "Closed Guard Client", "closed_guard_client@test.com", memberId))
                          .getId();
                }));
  }

  /** The court dates one matter needs to try every write once. */
  private record Fixture(
      UUID matterId,
      String toEdit,
      String toPostpone,
      String toCancel,
      String toRecordOutcome,
      String heardToEdit,
      String heardToReopen) {}

  /**
   * The four open court dates are PAST-dated: an override close cancels the open ones dated today
   * or later (founder ruling 2026-11-29, OverrideCloseAutoResolveIntegrationTest), so only past-
   * dated ones — which NO_OPEN_COURT_DATES does not count — stay open on a closed matter.
   */
  private Fixture fixtureOnActiveMatter(String name) throws Exception {
    UUID matterId = createMatter(name);
    LocalDate past = LocalDate.now(KaziTime.ZONE).minusDays(20);
    String heardToEdit = createCourtDate(matterId, "2027-02-05");
    recordOutcome(heardToEdit, "Judgment for the plaintiff");
    String heardToReopen = createCourtDate(matterId, "2027-02-06");
    recordOutcome(heardToReopen, "Matter settled at the door");
    return new Fixture(
        matterId,
        createCourtDate(matterId, past.toString()),
        createCourtDate(matterId, past.plusDays(1).toString()),
        createCourtDate(matterId, past.plusDays(2).toString()),
        createCourtDate(matterId, past.plusDays(3).toString()),
        heardToEdit,
        heardToReopen);
  }

  /** The seven court-date writes, in the order the UI offers them. */
  private Map<String, MockHttpServletRequestBuilder> writes(Fixture f) {
    return Map.of(
        "create",
        post("/api/court-dates")
            .contentType(MediaType.APPLICATION_JSON)
            .content(createJson(f.matterId(), "2027-03-01")),
        "update",
        put("/api/court-dates/" + f.toEdit())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"dateType":"TRIAL","scheduledDate":"2027-03-02","courtName":"Moved Court"}
                """),
        "postpone",
        post("/api/court-dates/" + f.toPostpone() + "/postpone")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"newDate":"2027-04-01","reason":"Judge unavailable"}
                """),
        "cancel",
        post("/api/court-dates/" + f.toCancel() + "/cancel")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"reason":"Settled"}
                """),
        "recordOutcome",
        post("/api/court-dates/" + f.toRecordOutcome() + "/outcome")
            .contentType(MediaType.APPLICATION_JSON)
            .content(outcomeJson("Struck from the roll")),
        "editOutcome",
        put("/api/court-dates/" + f.heardToEdit() + "/outcome")
            .contentType(MediaType.APPLICATION_JSON)
            .content(outcomeJson("Judgment for the defendant")),
        "reopen",
        post("/api/court-dates/" + f.heardToReopen() + "/reopen"));
  }

  // ── CLOSED and ARCHIVED: every write is refused and writes nothing ──

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void everyCourtDateWrite_onAClosedOrArchivedMatter_isRefused_andChangesNothing(String lock)
      throws Exception {
    var f = fixtureOnActiveMatter("Locked " + lock + " v. Guard");
    lockMatter(f.matterId(), lock);
    long courtDatesBefore = countCourtDates(f.matterId());

    for (var write : writes(f).entrySet()) {
      mockMvc
          .perform(write.getValue().with(owner()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.status").value(400))
          .andExpect(jsonPath("$.title").value(REFUSAL.get(lock).get(0)))
          .andExpect(jsonPath("$.detail").value(REFUSAL.get(lock).get(1)));
    }

    // Nothing was written: no new or replacement court date, every row as it was.
    assertThat(countCourtDates(f.matterId())).isEqualTo(courtDatesBefore);
    expectCourtDate(f.toEdit(), "SCHEDULED", "Guard Court");
    expectCourtDate(f.toPostpone(), "SCHEDULED", "Guard Court");
    expectCourtDate(f.toCancel(), "SCHEDULED", "Guard Court");
    expectCourtDate(f.toRecordOutcome(), "SCHEDULED", "Guard Court");
    mockMvc
        .perform(get("/api/court-dates/" + f.heardToEdit()).with(owner()))
        .andExpect(jsonPath("$.status").value("HEARD"))
        .andExpect(jsonPath("$.outcome").value("Judgment for the plaintiff"));
    mockMvc
        .perform(get("/api/court-dates/" + f.heardToReopen()).with(owner()))
        .andExpect(jsonPath("$.status").value("HEARD"))
        .andExpect(jsonPath("$.outcome").value("Matter settled at the door"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void reads_onAClosedOrArchivedMatter_stillWork(String lock) throws Exception {
    var f = fixtureOnActiveMatter("Readable " + lock + " v. Guard");
    lockMatter(f.matterId(), lock);

    mockMvc
        .perform(get("/api/court-dates").param("matterId", f.matterId().toString()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(6));
    mockMvc
        .perform(get("/api/court-dates/" + f.toEdit()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"));
    mockMvc.perform(get("/api/court-dates/upcoming").with(owner())).andExpect(status().isOk());
  }

  // ── ACTIVE / COMPLETED: unaffected ──

  @Test
  void everyCourtDateWrite_onACompletedMatter_stillWorks() throws Exception {
    var f = fixtureOnActiveMatter("Completed v. Guard");
    mockMvc
        .perform(
            patch("/api/matters/" + f.matterId() + "/complete")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"acknowledgeUnbilledTime\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));

    expectEveryWriteSucceeds(f);
  }

  @Test
  void everyCourtDateWrite_worksAgain_afterTheClosedMatterIsReopened() throws Exception {
    var f = fixtureOnActiveMatter("Reopened v. Guard");
    lockMatter(f.matterId(), "CLOSED");
    mockMvc
        .perform(
            post("/api/court-dates/" + f.toCancel() + "/cancel")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Settled\"}"))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(
            post("/api/matters/" + f.matterId() + "/closure/reopen")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"notes\":\"Client instructed us again on the matter.\"}"))
        .andExpect(status().isOk());

    expectEveryWriteSucceeds(f);
  }

  @Test
  void everyCourtDateWrite_worksAgain_afterTheArchivedMatterIsRestored() throws Exception {
    var f = fixtureOnActiveMatter("Restored v. Guard");
    lockMatter(f.matterId(), "ARCHIVED");
    mockMvc
        .perform(patch("/api/matters/" + f.matterId() + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));

    expectEveryWriteSucceeds(f);
  }

  private void expectEveryWriteSucceeds(Fixture f) throws Exception {
    long before = countCourtDates(f.matterId());
    var writes = writes(f);
    mockMvc.perform(writes.get("create").with(owner())).andExpect(status().isCreated());
    mockMvc
        .perform(writes.get("update").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.courtName").value("Moved Court"));
    mockMvc
        .perform(writes.get("postpone").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.scheduledDate").value("2027-04-01"));
    mockMvc
        .perform(writes.get("cancel").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    mockMvc
        .perform(writes.get("recordOutcome").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HEARD"));
    mockMvc
        .perform(writes.get("editOutcome").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.outcome").value("Judgment for the defendant"));
    mockMvc
        .perform(writes.get("reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"));
    // The create and the postpone's replacement.
    assertThat(countCourtDates(f.matterId())).isEqualTo(before + 2);
  }

  // ── helpers ──

  private void lockMatter(UUID matterId, String lock) throws Exception {
    if ("CLOSED".equals(lock)) {
      mockMvc
          .perform(
              post("/api/matters/" + matterId + "/closure/close")
                  .with(owner())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      """
                      {"reason":"CONCLUDED","notes":"Work done.","generateClosureLetter":false,
                       "override":true,"overrideJustification":"%s"}
                      """
                          .formatted(OVERRIDE_JUSTIFICATION)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("CLOSED"));
    } else {
      mockMvc
          .perform(patch("/api/matters/" + matterId + "/archive").with(owner()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("ARCHIVED"));
    }
  }

  private UUID createMatter(String name) {
    UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = new Project(name, "Closed-matter guard", memberId);
                  project.setCustomerId(customerId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                }));
    return id[0];
  }

  private String createCourtDate(UUID matterId, String date) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/court-dates")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(createJson(matterId, date)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private void recordOutcome(String id, String outcome) throws Exception {
    mockMvc
        .perform(
            post("/api/court-dates/" + id + "/outcome")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(outcome)))
        .andExpect(status().isOk());
  }

  private void expectCourtDate(String id, String status, String courtName) throws Exception {
    mockMvc
        .perform(get("/api/court-dates/" + id).with(owner()))
        .andExpect(jsonPath("$.status").value(status))
        .andExpect(jsonPath("$.courtName").value(courtName))
        .andExpect(jsonPath("$.outcome").doesNotExist());
  }

  private long countCourtDates(UUID matterId) {
    Long[] count = new Long[1];
    inTenant(
        () ->
            count[0] =
                transactionTemplate.execute(
                    tx ->
                        courtDateRepository.findAll().stream()
                            .filter(cd -> matterId.equals(cd.getProjectId()))
                            .count()));
    return count[0];
  }

  private static String createJson(UUID matterId, String date) {
    return """
        {"matterId":"%s","dateType":"HEARING","scheduledDate":"%s","courtName":"Guard Court"}
        """
        .formatted(matterId, date);
  }

  private static String outcomeJson(String outcome) {
    return "{\"outcome\":\"%s\"}".formatted(outcome);
  }

  private RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema).run(action);
  }
}
