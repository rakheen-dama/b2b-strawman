package io.b2mash.b2b.b2bstrawman.task;

import static io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper.expectRefused;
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
 * Founder ruling 2026-11-29: closing a matter locks new work until it is reopened. Every task write
 * (create, update, claim, release, complete, cancel, reopen, field groups, delete, and the
 * checklist items' add / update / toggle / reorder / delete) on a CLOSED or ARCHIVED matter is
 * refused with a 400 ProblemDetail and changes nothing; an ACTIVE or COMPLETED matter is
 * unaffected, and reopening (or restoring) the matter makes the writes work again.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TaskClosedMatterGuardIntegrationTest {
  private static final String ORG_ID = "org_task_closed_matter_guard";
  private static final String OWNER = "user_task_closed_guard_owner";
  private static final String CHANGE = "add or change tasks";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;

  private String clientId;

  @BeforeAll
  void setup() throws Exception {
    String schema =
        provisioningService
            .provisionTenant(ORG_ID, "Task Closed Matter Guard Org", null)
            .schemaName();
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, OWNER, "task_closed_guard@test.com", "Task Closed Guard Owner", "owner");
    TestMatterLockHelper.enableModules(
        schema, transactionTemplate, orgSettingsService, orgSettingsRepository, "matter_closure");
    clientId =
        TestMatterLockHelper.createActiveClient(
            mockMvc, owner(), "Task Guard Client", "task_guard_client@test.com");
  }

  /** One task per write, each in the state that write needs. */
  private record Fixture(
      UUID matterId,
      String toUpdate,
      String toClaim,
      String toRelease,
      String toComplete,
      String toCancel,
      String toReopen,
      String toSetFieldGroups,
      String toDelete,
      String checklistTask,
      String itemA,
      String itemB) {}

  private Fixture fixtureOnActiveMatter(String name) throws Exception {
    return fixtureOn(createMatter(name));
  }

  private Fixture fixtureOn(UUID matterId) throws Exception {
    String toRelease = createTask(matterId, "Release me");
    claim(toRelease);
    String toComplete = createTask(matterId, "Complete me");
    claim(toComplete);
    String toReopen = createTask(matterId, "Reopen me");
    claim(toReopen);
    mockMvc
        .perform(patch("/api/tasks/" + toReopen + "/complete").with(owner()))
        .andExpect(status().isOk());
    String checklistTask = createTask(matterId, "Checklist");
    return new Fixture(
        matterId,
        createTask(matterId, "Update me"),
        createTask(matterId, "Claim me"),
        toRelease,
        toComplete,
        createTask(matterId, "Cancel me"),
        toReopen,
        createTask(matterId, "Field groups"),
        createTask(matterId, "Delete me"),
        checklistTask,
        addItem(checklistTask, "Item A", 0),
        addItem(checklistTask, "Item B", 1));
  }

  private Map<String, MockHttpServletRequestBuilder> writes(Fixture f) {
    var writes = new LinkedHashMap<String, MockHttpServletRequestBuilder>();
    writes.put(
        "create",
        post("/api/matters/" + f.matterId() + "/tasks")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"New work\",\"priority\":\"MEDIUM\"}"));
    writes.put(
        "update",
        put("/api/tasks/" + f.toUpdate())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"Renamed\",\"priority\":\"HIGH\",\"status\":\"OPEN\"}"));
    writes.put("claim", post("/api/tasks/" + f.toClaim() + "/claim"));
    writes.put("release", post("/api/tasks/" + f.toRelease() + "/release"));
    writes.put("complete", patch("/api/tasks/" + f.toComplete() + "/complete"));
    writes.put("cancel", patch("/api/tasks/" + f.toCancel() + "/cancel"));
    writes.put("reopen", patch("/api/tasks/" + f.toReopen() + "/reopen"));
    writes.put(
        "fieldGroups",
        put("/api/tasks/" + f.toSetFieldGroups() + "/field-groups")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"appliedFieldGroups\":[]}"));
    String items = "/api/tasks/" + f.checklistTask() + "/items";
    writes.put(
        "itemAdd",
        post(items)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"Item C\",\"sortOrder\":2}"));
    writes.put(
        "itemUpdate",
        put(items + "/" + f.itemA())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"Item A (renamed)\",\"sortOrder\":0}"));
    writes.put("itemToggle", put(items + "/" + f.itemA() + "/toggle"));
    writes.put(
        "itemReorder",
        put(items + "/reorder")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"orderedIds\":[\"%s\",\"%s\"]}".formatted(f.itemB(), f.itemA())));
    writes.put("itemDelete", delete(items + "/" + f.itemB()));
    writes.put("deleteTask", delete("/api/tasks/" + f.toDelete()));
    return writes;
  }

  // ── CLOSED and ARCHIVED: every write refused, nothing changed ──

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void everyTaskWrite_onAClosedOrArchivedMatter_isRefused_andChangesNothing(String lock)
      throws Exception {
    var f = fixtureOnActiveMatter("Locked " + lock + " tasks");
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);
    int tasksBefore = countTasks(f.matterId());

    for (var write : writes(f).entrySet()) {
      expectRefused(mockMvc.perform(write.getValue().with(owner())), lock, CHANGE);
    }

    assertThat(countTasks(f.matterId())).isEqualTo(tasksBefore);
    expectTask(f.toUpdate(), "OPEN", "Update me", false);
    expectTask(f.toClaim(), "OPEN", "Claim me", false);
    expectTask(f.toRelease(), "IN_PROGRESS", "Release me", true);
    expectTask(f.toComplete(), "IN_PROGRESS", "Complete me", true);
    expectTask(f.toCancel(), "OPEN", "Cancel me", false);
    expectTask(f.toReopen(), "DONE", "Reopen me", true);
    expectTask(f.toDelete(), "OPEN", "Delete me", false);
    List<Map<String, Object>> items = itemsOf(f.checklistTask());
    assertThat(items).extracting(i -> i.get("title")).containsExactly("Item A", "Item B");
    assertThat(items).extracting(i -> i.get("completed")).containsExactly(false, false);
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void taskReads_onAClosedOrArchivedMatter_stillWork(String lock) throws Exception {
    var f = fixtureOnActiveMatter("Readable " + lock + " tasks");
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);

    mockMvc
        .perform(get("/api/matters/" + f.matterId() + "/tasks").with(owner()))
        .andExpect(status().isOk());
    mockMvc.perform(get("/api/tasks/" + f.toUpdate()).with(owner())).andExpect(status().isOk());
  }

  // ── ACTIVE / COMPLETED / reopened: unaffected ──

  @Test
  void everyTaskWrite_onAnActiveMatter_works() throws Exception {
    expectEveryWriteSucceeds(fixtureOnActiveMatter("Active tasks"));
  }

  @Test
  void everyTaskWrite_onACompletedMatter_works() throws Exception {
    // A matter completes only with no open tasks, so the tasks are added once it is COMPLETED.
    UUID matterId = createMatter("Completed tasks");
    TestMatterLockHelper.complete(mockMvc, owner(), matterId);
    expectEveryWriteSucceeds(fixtureOn(matterId));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void everyTaskWrite_worksAgain_afterTheMatterIsReopened(String lock) throws Exception {
    var f = fixtureOnActiveMatter("Reopened " + lock + " tasks");
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);
    expectRefused(
        mockMvc.perform(writes(f).get("cancel").with(owner())), lock, CHANGE); // still locked
    TestMatterLockHelper.unlock(mockMvc, owner(), f.matterId(), lock);
    expectEveryWriteSucceeds(f);
  }

  private void expectEveryWriteSucceeds(Fixture f) throws Exception {
    int before = countTasks(f.matterId());
    var writes = writes(f);
    mockMvc.perform(writes.get("create").with(owner())).andExpect(status().isCreated());
    mockMvc
        .perform(writes.get("update").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Renamed"));
    mockMvc
        .perform(writes.get("claim").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    mockMvc
        .perform(writes.get("release").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"));
    mockMvc.perform(writes.get("complete").with(owner())).andExpect(status().isOk());
    mockMvc
        .perform(writes.get("cancel").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    mockMvc
        .perform(writes.get("reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"));
    mockMvc.perform(writes.get("fieldGroups").with(owner())).andExpect(status().isOk());
    mockMvc.perform(writes.get("itemReorder").with(owner())).andExpect(status().isOk());
    mockMvc.perform(writes.get("itemAdd").with(owner())).andExpect(status().isCreated());
    mockMvc
        .perform(writes.get("itemUpdate").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Item A (renamed)"));
    mockMvc
        .perform(writes.get("itemToggle").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.completed").value(true));
    mockMvc.perform(writes.get("itemDelete").with(owner())).andExpect(status().isNoContent());
    mockMvc.perform(writes.get("deleteTask").with(owner())).andExpect(status().isNoContent());
    // One task created, one deleted.
    assertThat(countTasks(f.matterId())).isEqualTo(before);
    assertThat(itemsOf(f.checklistTask()))
        .extracting(i -> i.get("title"))
        .containsExactlyInAnyOrder("Item A (renamed)", "Item C");
  }

  private String addItem(String taskId, String title, int sortOrder) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/tasks/" + taskId + "/items")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"%s\",\"sortOrder\":%d}".formatted(title, sortOrder)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private List<Map<String, Object>> itemsOf(String taskId) throws Exception {
    var result =
        mockMvc
            .perform(get("/api/tasks/" + taskId + "/items").with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$");
  }

  // ── helpers ──

  private void expectTask(String taskId, String status, String title, boolean assigned)
      throws Exception {
    var result =
        mockMvc
            .perform(get("/api/tasks/" + taskId).with(owner()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value(status))
            .andExpect(jsonPath("$.title").value(title))
            .andReturn();
    Object assignee = JsonPath.read(result.getResponse().getContentAsString(), "$.assigneeId");
    assertThat(assignee != null).as("task %s assigned", title).isEqualTo(assigned);
  }

  private int countTasks(UUID matterId) throws Exception {
    // Every status, so a refused create (or a refused cancel's side effects) would show.
    var result =
        mockMvc
            .perform(
                get("/api/matters/" + matterId + "/tasks")
                    .param("status", "OPEN,IN_PROGRESS,DONE,CANCELLED")
                    .with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    List<?> tasks = JsonPath.read(result.getResponse().getContentAsString(), "$");
    return tasks.size();
  }

  private UUID createMatter(String name) throws Exception {
    return TestMatterLockHelper.createMatter(mockMvc, owner(), name, clientId);
  }

  private String createTask(UUID matterId, String title) throws Exception {
    return TestEntityHelper.createTask(mockMvc, owner(), matterId.toString(), title);
  }

  private void claim(String taskId) throws Exception {
    mockMvc
        .perform(post("/api/tasks/" + taskId + "/claim").with(owner()))
        .andExpect(status().isOk());
  }

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }
}
