package io.b2mash.b2b.b2bstrawman.timeentry;

import static io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper.expectRefused;
import static io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper.refusalTitle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.util.LinkedHashMap;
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
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Founder ruling 2026-11-29: closing a matter locks new work until it is reopened. Every time
 * recording write (create, batch create, update, delete, billable toggle, rate re-snapshot) on a
 * CLOSED or ARCHIVED matter is refused with a 400 ProblemDetail and changes nothing. A batch that
 * touches a locked matter is refused as a whole and names the matter; the firm-wide re-snapshot
 * skips locked matters. ACTIVE and COMPLETED matters are unaffected; reopening unlocks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TimeEntryClosedMatterGuardIntegrationTest {
  private static final String ORG_ID = "org_time_closed_matter_guard";
  private static final String OWNER = "user_time_closed_guard_owner";
  private static final String LOG = "log time on it";
  private static final String CHANGE = "change its time recordings";
  private static final String DATE = "2026-04-01";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;

  private String clientId;
  private String ownerMemberId;

  @BeforeAll
  void setup() throws Exception {
    String schema =
        provisioningService
            .provisionTenant(ORG_ID, "Time Closed Matter Guard Org", null)
            .schemaName();
    ownerMemberId =
        TestMemberHelper.syncMember(
            mockMvc,
            ORG_ID,
            OWNER,
            "time_closed_guard@test.com",
            "Time Closed Guard Owner",
            "owner");
    TestMatterLockHelper.enableModules(
        schema, transactionTemplate, orgSettingsService, orgSettingsRepository, "matter_closure");
    clientId =
        TestMatterLockHelper.createActiveClient(
            mockMvc, owner(), "Time Guard Client", "time_guard_client@test.com");
  }

  private record Fixture(
      UUID matterId,
      String matterName,
      String taskId,
      String toUpdate,
      String toDelete,
      String toToggle) {}

  private Fixture fixtureOnActiveMatter(String name) throws Exception {
    return fixtureOn(TestMatterLockHelper.createMatter(mockMvc, owner(), name, clientId), name);
  }

  private Fixture fixtureOn(UUID matterId, String name) throws Exception {
    String taskId = TestEntityHelper.createTask(mockMvc, owner(), matterId.toString(), "Work");
    return new Fixture(
        matterId,
        name,
        taskId,
        logTime(taskId, 60, DATE),
        logTime(taskId, 30, DATE),
        logTime(taskId, 45, DATE));
  }

  private Map<String, MockHttpServletRequestBuilder> writes(Fixture f) {
    var writes = new LinkedHashMap<String, MockHttpServletRequestBuilder>();
    writes.put("create", createRequest(f.taskId(), 15, DATE));
    writes.put(
        "update",
        put("/api/time-entries/" + f.toUpdate())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"durationMinutes\":90}"));
    writes.put("delete", delete("/api/time-entries/" + f.toDelete()));
    writes.put(
        "toggleBillable",
        patch("/api/matters/" + f.matterId() + "/time-entries/" + f.toToggle() + "/billable")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"billable\":false}"));
    writes.put(
        "reSnapshot",
        post("/api/admin/time-entries/re-snapshot")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"matterId\":\"%s\"}".formatted(f.matterId())));
    return writes;
  }

  // ── CLOSED and ARCHIVED: every write refused, nothing changed ──

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void everyTimeWrite_onAClosedOrArchivedMatter_isRefused_andChangesNothing(String lock)
      throws Exception {
    var f = fixtureOnActiveMatter("Locked " + lock + " time");
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);

    for (var write : writes(f).entrySet()) {
      String change = "create".equals(write.getKey()) ? LOG : CHANGE;
      expectRefused(mockMvc.perform(write.getValue().with(owner())), lock, change);
    }

    var entries = entriesOf(f.taskId());
    assertThat(entries).hasSize(3);
    assertThat(durationOf(entries, f.toUpdate())).isEqualTo(60);
    assertThat(durationOf(entries, f.toDelete())).isEqualTo(30);
    assertThat(billableOf(entries, f.toToggle())).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void batch_touchingALockedMatter_isRefusedAsAWhole_namingTheMatter(String lock) throws Exception {
    var open = fixtureOnActiveMatter("Open batch " + lock);
    var locked = fixtureOnActiveMatter("Locked batch " + lock);
    TestMatterLockHelper.lock(mockMvc, owner(), locked.matterId(), lock);
    String verb = "CLOSED".equals(lock) ? "is closed. Reopen" : "is archived. Restore";

    mockMvc
        .perform(
            batchRequest(Map.of(open.taskId(), 20, locked.taskId(), 25)).with(owner())) // mixed
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value(refusalTitle(lock)))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "Matter \"%s\" %s it to log time on it.".formatted(locked.matterName(), verb)));

    // Refused as a whole: nothing created on either matter.
    assertThat(entriesOf(open.taskId())).hasSize(3);
    assertThat(entriesOf(locked.taskId())).hasSize(3);
  }

  @Test
  void firmWideReSnapshot_skipsALockedMatter_andStillUpdatesTheOthers() throws Exception {
    String snapDate = "2026-05-04";
    UUID openMatter = TestMatterLockHelper.createMatter(mockMvc, owner(), "Resnap open", clientId);
    UUID closedMatter =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Resnap closed", clientId);
    String openTask = TestEntityHelper.createTask(mockMvc, owner(), openMatter.toString(), "T");
    String closedTask = TestEntityHelper.createTask(mockMvc, owner(), closedMatter.toString(), "T");
    String openEntry = logTime(openTask, 60, snapDate);
    String closedEntry = logTime(closedTask, 60, snapDate);
    TestMatterLockHelper.lock(mockMvc, owner(), closedMatter, "CLOSED");

    // A firm rate for the owner appears after the time was logged; a re-snapshot would apply it.
    mockMvc
        .perform(
            post("/api/billing-rates")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"memberId":"%s","currency":"ZAR","hourlyRate":1500,"effectiveFrom":"2026-01-01"}
                    """
                        .formatted(ownerMemberId)))
        .andExpect(status().isCreated());

    mockMvc
        .perform(
            post("/api/admin/time-entries/re-snapshot")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"memberId":"%s","fromDate":"%s","toDate":"%s"}
                    """
                        .formatted(ownerMemberId, snapDate, snapDate)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.entriesProcessed").value(2))
        .andExpect(jsonPath("$.entriesUpdated").value(1))
        .andExpect(jsonPath("$.entriesSkipped").value(1));

    assertThat(rateOf(entriesOf(openTask), openEntry)).isEqualTo(1500.0);
    assertThat(rateOf(entriesOf(closedTask), closedEntry)).isNull();
  }

  // ── ACTIVE / COMPLETED / reopened: unaffected ──

  @Test
  void everyTimeWrite_onAnActiveMatter_works() throws Exception {
    expectEveryWriteSucceeds(fixtureOnActiveMatter("Active time"));
  }

  @Test
  void everyTimeWrite_onACompletedMatter_works() throws Exception {
    // A matter completes only with no open tasks, so the work is added once it is COMPLETED.
    UUID matterId = TestMatterLockHelper.createMatter(mockMvc, owner(), "Completed time", clientId);
    TestMatterLockHelper.complete(mockMvc, owner(), matterId);
    expectEveryWriteSucceeds(fixtureOn(matterId, "Completed time"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void everyTimeWrite_worksAgain_afterTheMatterIsReopened(String lock) throws Exception {
    var f = fixtureOnActiveMatter("Reopened " + lock + " time");
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);
    expectRefused(mockMvc.perform(writes(f).get("create").with(owner())), lock, LOG);
    TestMatterLockHelper.unlock(mockMvc, owner(), f.matterId(), lock);
    expectEveryWriteSucceeds(f);
  }

  private void expectEveryWriteSucceeds(Fixture f) throws Exception {
    var writes = writes(f);
    mockMvc.perform(writes.get("create").with(owner())).andExpect(status().isCreated());
    mockMvc
        .perform(batchRequest(Map.of(f.taskId(), 10)).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCreated").value(1))
        .andExpect(jsonPath("$.totalErrors").value(0));
    mockMvc
        .perform(writes.get("update").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.durationMinutes").value(90));
    mockMvc.perform(writes.get("delete").with(owner())).andExpect(status().isNoContent());
    mockMvc
        .perform(writes.get("toggleBillable").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.billable").value(false));
    mockMvc.perform(writes.get("reSnapshot").with(owner())).andExpect(status().isOk());
    // 3 seeded − 1 deleted + 1 create + 1 batch.
    assertThat(entriesOf(f.taskId())).hasSize(4);
  }

  // ── helpers ──

  private MockHttpServletRequestBuilder createRequest(String taskId, int minutes, String date) {
    return post("/api/tasks/" + taskId + "/time-entries")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"date\":\"%s\",\"durationMinutes\":%d,\"billable\":true}".formatted(date, minutes));
  }

  private MockHttpServletRequestBuilder batchRequest(Map<String, Integer> minutesByTask) {
    var items =
        minutesByTask.entrySet().stream()
            .map(
                e ->
                    "{\"taskId\":\"%s\",\"date\":\"%s\",\"durationMinutes\":%d,\"billable\":true}"
                        .formatted(e.getKey(), DATE, e.getValue()))
            .toList();
    return post("/api/time-entries/batch")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"entries\":[" + String.join(",", items) + "]}");
  }

  private String logTime(String taskId, int minutes, String date) throws Exception {
    var result =
        mockMvc
            .perform(createRequest(taskId, minutes, date).with(owner()))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private List<Map<String, Object>> entriesOf(String taskId) throws Exception {
    var result =
        mockMvc
            .perform(get("/api/tasks/" + taskId + "/time-entries").with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$");
  }

  private static Map<String, Object> entry(List<Map<String, Object>> entries, String id) {
    return entries.stream().filter(e -> id.equals(e.get("id"))).findFirst().orElseThrow();
  }

  private static int durationOf(List<Map<String, Object>> entries, String id) {
    return ((Number) entry(entries, id).get("durationMinutes")).intValue();
  }

  private static boolean billableOf(List<Map<String, Object>> entries, String id) {
    return (Boolean) entry(entries, id).get("billable");
  }

  private static Double rateOf(List<Map<String, Object>> entries, String id) {
    Object rate = entry(entries, id).get("billingRateSnapshot");
    return rate == null ? null : ((Number) rate).doubleValue();
  }

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }
}
