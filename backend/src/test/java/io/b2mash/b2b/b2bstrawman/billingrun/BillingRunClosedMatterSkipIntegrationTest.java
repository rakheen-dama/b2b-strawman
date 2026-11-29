package io.b2mash.b2b.b2bstrawman.billingrun;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

    String openEntry = logTime(openMatter);
    String closedEntry = logTime(closedMatter);
    String archivedEntry = logTime(archivedMatter);
    String onlyEntry = logTime(onlyMatter);

    TestMatterLockHelper.lock(mockMvc, owner(), closedMatter, "CLOSED");
    TestMatterLockHelper.lock(mockMvc, owner(), archivedMatter, "ARCHIVED");
    TestMatterLockHelper.lock(mockMvc, owner(), onlyMatter, "CLOSED");

    String runId = createRunWithPreview();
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
    assertThat(closedOnlyItem.get("status")).isEqualTo("EXCLUDED");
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

  // ── helpers ──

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

  private String logTime(UUID matterId) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/tasks/" + taskOf(matterId) + "/time-entries")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"date\":\"2026-03-10\",\"durationMinutes\":60,\"billable\":true}"))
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

  private String createRunWithPreview() throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/billing-runs")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"March run","periodFrom":"2026-03-01","periodTo":"2026-03-31",
                         "currency":"ZAR","includeExpenses":false}
                        """))
            .andExpect(status().isCreated())
            .andReturn();
    String runId = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    mockMvc
        .perform(
            post("/api/billing-runs/" + runId + "/preview")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk());
    return runId;
  }

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }
}
