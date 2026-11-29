package io.b2mash.b2b.b2bstrawman.billingrun;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Founder ruling 2026-11-29: a billing run excludes CLOSED and ARCHIVED matters from generation
 * rather than failing. A client with an open and a closed matter gets a fee note for the open
 * matter only (the closed matter's time stays unbilled); a client whose only work is on a closed
 * matter is skipped (item EXCLUDED, with the reason), and the run completes with no failures.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BillingRunClosedMatterSkipIntegrationTest {
  private static final String ORG_ID = "org_billing_run_closed_skip";
  private static final String OWNER = "user_billing_run_closed_owner";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private CustomerRepository customerRepository;

  private static final String MARCH = "2026-03-10";

  private String schema;
  private UUID ownerId;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService
            .provisionTenant(ORG_ID, "Billing Run Closed Skip Org", null)
            .schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                OWNER,
                "billing_run_closed@test.com",
                "Billing Run Closed Owner",
                "owner"));
    TestMatterLockHelper.enableModules(
        schema,
        transactionTemplate,
        orgSettingsService,
        orgSettingsRepository,
        "matter_closure",
        "bulk_billing");
    mockMvc
        .perform(
            post("/api/billing-rates")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"memberId":"%s","currency":"ZAR","hourlyRate":1000,"effectiveFrom":"2026-01-01"}
                    """
                        .formatted(ownerId)))
        .andExpect(status().isCreated());
  }

  @Test
  void generate_skipsClosedAndArchivedMatters_andStillBillsTheOthers() throws Exception {
    String mixedClient = createClient("Mixed Matters Client", "mixed_matters@test.com");
    String closedOnlyClient = createClient("Closed Only Client", "closed_only@test.com");

    UUID openMatter = TestMatterLockHelper.createMatter(mockMvc, owner(), "Open one", mixedClient);
    UUID closedMatter =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Closed one", mixedClient);
    UUID archivedMatter =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Archived one", mixedClient);
    UUID onlyMatter =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Closed only", closedOnlyClient);

    String openEntry = logTime(openMatter, MARCH);
    String closedEntry = logTime(closedMatter, MARCH);
    String archivedEntry = logTime(archivedMatter, MARCH);
    String onlyEntry = logTime(onlyMatter, MARCH);

    TestMatterLockHelper.lock(mockMvc, owner(), closedMatter, "CLOSED");
    TestMatterLockHelper.lock(mockMvc, owner(), archivedMatter, "ARCHIVED");
    TestMatterLockHelper.lock(mockMvc, owner(), onlyMatter, "CLOSED");

    String runId = createRun("March run", "2026-03-01", "2026-03-31");
    List<Map<String, Object>> preview = previewItems(runId);

    // The preview already leaves the locked matters out, with the reason generation uses.
    var mixedPreview = itemFor(preview, mixedClient);
    var closedOnlyPreview = itemFor(preview, closedOnlyClient);
    assertThat(mixedPreview.get("status")).isEqualTo("PENDING");
    assertThat(((Number) mixedPreview.get("unbilledTimeCount")).intValue()).isEqualTo(1);
    assertThat((String) mixedPreview.get("failureReason"))
        .isEqualTo(
            "Left out: work on closed or archived matters is not billed (Archived one, Closed one).");
    assertThat(closedOnlyPreview.get("status")).isEqualTo("EXCLUDED");
    assertThat(((Number) closedOnlyPreview.get("unbilledTimeCount")).intValue()).isZero();
    assertThat((String) closedOnlyPreview.get("failureReason"))
        .isEqualTo(
            "Skipped: every selected entry is on a closed or archived matter (Closed only).");
    assertThat(selectedTimeEntries(runId, (String) mixedPreview.get("id")))
        .containsExactly(openEntry);
    // The frontend offers no Include for the locked-only client (and still does for the others).
    assertThat(closedOnlyPreview.get("lockedMattersOnly")).isEqualTo(true);
    assertThat(mixedPreview.get("lockedMattersOnly")).isEqualTo(false);

    // The client with only locked work cannot be re-included (it would bill nothing).
    mockMvc
        .perform(
            put("/api/billing-runs/" + runId + "/items/" + closedOnlyPreview.get("id") + "/include")
                .with(owner()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Nothing to bill"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "Skipped: every selected entry is on a closed or archived matter (Closed only)."
                        + " Reopen the matter to bill it."));

    mockMvc
        .perform(post("/api/billing-runs/" + runId + "/generate").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.totalInvoices").value(1))
        .andExpect(jsonPath("$.totalFailed").value(0));

    List<Map<String, Object>> items =
        JsonPath.read(
            mockMvc
                .perform(get("/api/billing-runs/" + runId + "/items").with(owner()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$");
    var mixedItem = itemFor(items, mixedClient);
    var closedOnlyItem = itemFor(items, closedOnlyClient);

    assertThat(mixedItem.get("status")).isEqualTo("GENERATED");
    assertThat((String) mixedItem.get("failureReason"))
        .isEqualTo(
            "Left out: work on closed or archived matters is not billed (Archived one, Closed one).");
    assertThat(closedOnlyItem.get("status")).isEqualTo("EXCLUDED");
    assertThat(closedOnlyItem.get("invoiceId")).isNull();
    assertThat((String) closedOnlyItem.get("failureReason"))
        .isEqualTo(
            "Skipped: every selected entry is on a closed or archived matter (Closed only).");

    // The fee note bills the open matter's time only.
    String feeNoteId = (String) mixedItem.get("invoiceId");
    List<String> billedEntries =
        JsonPath.read(
            mockMvc
                .perform(get("/api/invoices/" + feeNoteId).with(owner()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$.lines[*].timeEntryId");
    assertThat(billedEntries).containsExactly(openEntry);

    // The locked matters' time is still unbilled.
    assertThat(invoiceIdOf(closedMatter, closedEntry)).isNull();
    assertThat(invoiceIdOf(archivedMatter, archivedEntry)).isNull();
    assertThat(invoiceIdOf(onlyMatter, onlyEntry)).isNull();
  }

  /**
   * Never an empty draft: a client included again whose entries are all deselected is skipped at
   * generation (EXCLUDED, with the reason) instead of getting a fee note with no lines.
   */
  @Test
  void includeThenGenerate_withNothingSelected_skipsTheClient_andMakesNoDraft() throws Exception {
    String may = "2026-05-12";
    String client = createClient("Nothing Selected Client", "nothing_selected@test.com");
    UUID matter = TestMatterLockHelper.createMatter(mockMvc, owner(), "Deselected", client);
    String entry = logTime(matter, may);

    String runId = createRun("May run", "2026-05-01", "2026-05-31");
    var item = itemFor(previewItems(runId), client);
    String itemId = (String) item.get("id");
    assertThat(item.get("status")).isEqualTo("PENDING");
    assertThat(item.get("lockedMattersOnly")).isEqualTo(false);

    mockMvc
        .perform(put("/api/billing-runs/" + runId + "/items/" + itemId + "/exclude").with(owner()))
        .andExpect(status().isOk());
    mockMvc
        .perform(put("/api/billing-runs/" + runId + "/items/" + itemId + "/include").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING"));
    mockMvc
        .perform(
            put("/api/billing-runs/" + runId + "/items/" + itemId + "/selections")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"selections\":[{\"entryType\":\"TIME_ENTRY\",\"entryId\":\"%s\",\"included\":false}]}"
                        .formatted(entry)))
        .andExpect(status().isOk());

    mockMvc
        .perform(post("/api/billing-runs/" + runId + "/generate").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalInvoices").value(0))
        .andExpect(jsonPath("$.totalFailed").value(0));

    var generated =
        itemFor(
            JsonPath.read(
                mockMvc
                    .perform(get("/api/billing-runs/" + runId + "/items").with(owner()))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString(),
                "$"),
            client);
    assertThat(generated.get("status")).isEqualTo("EXCLUDED");
    assertThat(generated.get("invoiceId")).isNull();
    assertThat((String) generated.get("failureReason"))
        .isEqualTo("Skipped: no entries are selected to bill.");
    assertThat(invoiceIdOf(matter, entry)).isNull();
  }

  /**
   * A matter closed between preview and generation: generation itself leaves it out (the backstop),
   * notes the item billed without it, and skips a client with nothing else.
   */
  @Test
  void generate_leavesOutAMatterClosedAfterThePreview() throws Exception {
    String april = "2026-04-10";
    String partlyClient = createClient("Partly Closed Client", "partly_closed@test.com");
    String wholeClient = createClient("Wholly Closed Client", "wholly_closed@test.com");
    UUID stillOpen =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Still open", partlyClient);
    UUID closesLater =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Closes later", partlyClient);
    UUID onlyOne = TestMatterLockHelper.createMatter(mockMvc, owner(), "Only one", wholeClient);
    String openEntry = logTime(stillOpen, april);
    String laterEntry = logTime(closesLater, april);
    String onlyEntry = logTime(onlyOne, april);

    String runId = createRun("April run", "2026-04-01", "2026-04-30");
    List<Map<String, Object>> preview = previewItems(runId);
    assertThat(itemFor(preview, partlyClient).get("failureReason")).isNull();
    assertThat(itemFor(preview, wholeClient).get("status")).isEqualTo("PENDING");

    TestMatterLockHelper.lock(mockMvc, owner(), closesLater, "CLOSED");
    TestMatterLockHelper.lock(mockMvc, owner(), onlyOne, "CLOSED");

    mockMvc
        .perform(post("/api/billing-runs/" + runId + "/generate").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.totalInvoices").value(1))
        .andExpect(jsonPath("$.totalFailed").value(0));

    List<Map<String, Object>> items =
        JsonPath.read(
            mockMvc
                .perform(get("/api/billing-runs/" + runId + "/items").with(owner()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$");
    var partly = itemFor(items, partlyClient);
    var whole = itemFor(items, wholeClient);
    assertThat(partly.get("status")).isEqualTo("GENERATED");
    assertThat((String) partly.get("failureReason"))
        .isEqualTo("Left out: work on closed or archived matters is not billed (Closes later).");
    assertThat(whole.get("status")).isEqualTo("EXCLUDED");
    assertThat((String) whole.get("failureReason"))
        .isEqualTo("Skipped: every selected entry is on a closed or archived matter (Only one).");

    List<String> billed =
        JsonPath.read(
            mockMvc
                .perform(get("/api/invoices/" + partly.get("invoiceId")).with(owner()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$.lines[*].timeEntryId");
    assertThat(billed).containsExactly(openEntry);
    assertThat(invoiceIdOf(closesLater, laterEntry)).isNull();
    assertThat(invoiceIdOf(onlyOne, onlyEntry)).isNull();
  }

  // ── helpers ──

  private List<Map<String, Object>> previewItems(String runId) throws Exception {
    return JsonPath.read(
        mockMvc
            .perform(
                post("/api/billing-runs/" + runId + "/preview")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(),
        "$.items");
  }

  private List<String> selectedTimeEntries(String runId, String itemId) throws Exception {
    return JsonPath.read(
        mockMvc
            .perform(
                get("/api/billing-runs/" + runId + "/items/" + itemId + "/unbilled-time")
                    .with(owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(),
        "$[*].id");
  }

  private static Map<String, Object> itemFor(List<Map<String, Object>> items, String clientId) {
    return items.stream()
        .filter(i -> clientId.equals(i.get("clientId")))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no billing run item for client " + clientId));
  }

  private String createClient(String name, String email) {
    String[] id = new String[1];
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx ->
                        id[0] =
                            customerRepository
                                .saveAndFlush(
                                    TestCustomerFactory.createActiveCustomerWithPrerequisiteFields(
                                        name, email, ownerId))
                                .getId()
                                .toString()));
    return id[0];
  }

  private String taskOf(UUID matterId) throws Exception {
    return TestEntityHelper.createTask(mockMvc, owner(), matterId.toString(), "Work");
  }

  private String logTime(UUID matterId, String date) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/tasks/" + taskOf(matterId) + "/time-entries")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"date\":\"%s\",\"durationMinutes\":60,\"billable\":true}"
                            .formatted(date)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private Object invoiceIdOf(UUID matterId, String entryId) throws Exception {
    // The entry's task is the only task on its matter.
    List<String> taskIds =
        JsonPath.read(
            mockMvc
                .perform(get("/api/matters/" + matterId + "/tasks").with(owner()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$[*].id");
    List<Map<String, Object>> entries =
        JsonPath.read(
            mockMvc
                .perform(get("/api/tasks/" + taskIds.getFirst() + "/time-entries").with(owner()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            "$");
    return entries.stream()
        .filter(e -> entryId.equals(e.get("id")))
        .findFirst()
        .orElseThrow()
        .get("invoiceId");
  }

  private String createRun(String name, String from, String to) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/billing-runs")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"%s","periodFrom":"%s","periodTo":"%s",
                         "currency":"ZAR","includeExpenses":false}
                        """
                            .formatted(name, from, to)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }
}
