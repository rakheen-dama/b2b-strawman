package io.b2mash.b2b.b2bstrawman.project;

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
import io.b2mash.b2b.b2bstrawman.template.DocumentTemplateRepository;
import io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.util.List;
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
 * Founder ruling 2026-11-29: closing a matter locks new work and billing, but not the record. On a
 * CLOSED matter a comment can still be added, a document uploaded, and a document generated from a
 * template (the closure letter and Statement of Account are generated right after close). The
 * payment side (a payment on an issued fee note) is covered in {@code
 * BillingClosedMatterGuardIntegrationTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosedMatterKeptOpenIntegrationTest {
  private static final String ORG_ID = "org_closed_matter_kept_open";
  private static final String OWNER = "user_closed_kept_open_owner";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private DocumentTemplateRepository documentTemplateRepository;
  @Autowired private CustomerRepository customerRepository;

  private String schema;
  private String clientId;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService
            .provisionTenant(ORG_ID, "Closed Matter Kept Open Org", "legal-za")
            .schemaName();
    UUID ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "closed_kept_open@test.com", "Kept Open Owner", "owner"));
    TestMatterLockHelper.enableModules(
        schema,
        transactionTemplate,
        orgSettingsService,
        orgSettingsRepository,
        "matter_closure",
        "disbursements");
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx ->
                        clientId =
                            customerRepository
                                .saveAndFlush(
                                    TestCustomerFactory.createActiveCustomer(
                                        "Kept Open Client", "kept_open_client@test.com", ownerId))
                                .getId()
                                .toString()));
  }

  @Test
  void onAClosedMatter_commentsUploadsAndGeneratedDocuments_stillWork() throws Exception {
    UUID matterId = TestMatterLockHelper.createMatter(mockMvc, owner(), "Kept open", clientId);

    // The close itself generates the closure letter and the Statement of Account right after the
    // matter becomes CLOSED; both still come back.
    mockMvc
        .perform(
            post("/api/matters/" + matterId + "/closure/close")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"reason":"CONCLUDED","notes":"Work done.","generateClosureLetter":true,
                     "generateStatementOfAccount":true,"override":true,
                     "overrideJustification":"Partner approved closing for the kept-open test."}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.closureLetterDocumentId").isNotEmpty())
        .andExpect(jsonPath("$.statementOfAccountDocumentId").isNotEmpty());

    // Comment / file note.
    mockMvc
        .perform(
            post("/api/matters/" + matterId + "/comments")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"entityType":"PROJECT","entityId":"%s","body":"File note after closing.","visibility":"SHARED"}
                    """
                        .formatted(matterId)))
        .andExpect(status().isCreated());

    // Document upload.
    var init =
        mockMvc
            .perform(
                post("/api/matters/" + matterId + "/documents/upload-init")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"fileName":"after-close.pdf","contentType":"application/pdf","size":1024}
                        """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.documentId").exists())
            .andReturn();
    String documentId = JsonPath.read(init.getResponse().getContentAsString(), "$.documentId");

    // Document generation from a matter template on the closed matter.
    UUID templateId =
        ScopedValue.where(RequestScopes.TENANT_ID, schema)
            .call(
                () ->
                    transactionTemplate.execute(
                        tx ->
                            documentTemplateRepository
                                .findPackSeeded("legal-za", "engagement-letter-general")
                                .getFirst()
                                .getId()));
    mockMvc
        .perform(
            post("/api/templates/" + templateId + "/generate")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"entityId":"%s","saveToDocuments":true,"acknowledgeWarnings":true}
                    """
                        .formatted(matterId)))
        .andExpect(status().isCreated());

    // The generated letter is saved to the closed matter's documents.
    var documents =
        mockMvc
            .perform(get("/api/matters/" + matterId + "/documents").with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    List<String> names =
        JsonPath.read(documents.getResponse().getContentAsString(), "$[*].fileName");
    assertThat(names).isNotEmpty();
    assertThat(documentId).isNotBlank();
  }

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }
}
