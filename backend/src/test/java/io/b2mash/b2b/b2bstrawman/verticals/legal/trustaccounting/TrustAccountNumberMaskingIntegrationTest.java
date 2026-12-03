package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustInvestmentAccountHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustMatterHelper;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phase 95 follow-up 7 (XC-2, D-43, F-683B-2): no trust account response and no investment response
 * carries a full account number — every member, owner included, gets {@code accountNumberLast4} and
 * the masked label. The full trust account number is read only through {@code GET
 * /api/trust-accounts/{id}/account-number}, which needs MANAGE_TRUST (the Settings edit dialog).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustAccountNumberMaskingIntegrationTest {

  private static final String ORG_ID = "org_trust_number_masking";
  private static final String BANKING_NUMBER = "62000071234";
  private static final String INVESTMENT_ACCOUNT_NUMBER = "62000075678";
  private static final String PLACEMENT_NUMBER = "FD-9012348765";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;

  private String tenantSchema;
  private String bankingId;
  private String investmentAccountId;
  private String investmentId;
  private String createdBody;
  private String placedBody;

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, "user_mask_owner");
  }

  private JwtRequestPostProcessor admin() {
    return TestJwtFactory.adminJwt(ORG_ID, "user_mask_admin");
  }

  private JwtRequestPostProcessor member() {
    return TestJwtFactory.memberJwt(ORG_ID, "user_mask_member");
  }

  @BeforeAll
  void setup() throws Exception {
    tenantSchema =
        provisioningService.provisionTenant(ORG_ID, "Trust Number Masking Org", null).schemaName();
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, "user_mask_owner", "mask_owner@test.com", "Mask Owner", "owner");
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, "user_mask_admin", "mask_admin@test.com", "Mask Admin", "admin");
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, "user_mask_member", "mask_member@test.com", "Mask Member", "member");
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> {
                      var settings = orgSettingsService.getOrCreateForCurrentTenant();
                      settings.setEnabledModules(List.of("trust_accounting"));
                      orgSettingsRepository.save(settings);
                    }));

    var created =
        mockMvc
            .perform(
                post("/api/trust-accounts")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "accountName": "Masking Trust",
                          "bankName": "Standard Bank",
                          "branchCode": "051001",
                          "accountNumber": "%s",
                          "accountType": "GENERAL",
                          "openedDate": "2026-01-15"
                        }
                        """
                            .formatted(BANKING_NUMBER)))
            .andExpect(status().isCreated())
            .andReturn();
    bankingId = TestEntityHelper.extractId(created);
    createdBody = created.getResponse().getContentAsString();

    investmentAccountId =
        TestTrustInvestmentAccountHelper.openInvestmentAccount(
                mockMvc,
                owner(),
                "Masking s86(4) Investments",
                INVESTMENT_ACCOUNT_NUMBER,
                InvestmentBasis.CLIENT_INSTRUCTION)
            .toString();

    var clientId =
        TestEntityHelper.createCustomer(mockMvc, owner(), "Masking Client", "mask_client@test.com");
    var matterId =
        TestTrustMatterHelper.openClientMatter(
            tenantSchema,
            transactionTemplate,
            projectRepository,
            customerRepository,
            UUID.fromString(clientId),
            "Masking matter");
    mockMvc
        .perform(
            post("/api/trust-accounts/" + bankingId + "/transactions/deposit")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "clientId": "%s",
                      "matterId": "%s",
                      "amount": 50000.00,
                      "reference": "DEP-MASK-001",
                      "description": "Masking deposit",
                      "transactionDate": "2026-01-15"
                    }
                    """
                        .formatted(clientId, matterId)))
        .andExpect(status().isCreated());
    var placed =
        mockMvc
            .perform(
                post("/api/trust-accounts/" + bankingId + "/investments")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "investmentAccountId": "%s",
                          "clientId": "%s",
                          "matterId": "%s",
                          "institution": "ABSA Bank",
                          "accountNumber": "%s",
                          "principal": 20000.00,
                          "interestRate": 0.0650,
                          "depositDate": "2026-02-01",
                          "maturityDate": "2026-08-01",
                          "investmentBasis": "CLIENT_INSTRUCTION"
                        }
                        """
                            .formatted(investmentAccountId, clientId, matterId, PLACEMENT_NUMBER)))
            .andExpect(status().isCreated())
            .andReturn();
    investmentId = TestEntityHelper.extractId(placed);
    placedBody = placed.getResponse().getContentAsString();
  }

  // --- Trust accounts: list and single read carry the last four only, for every role ---

  @Test
  void memberListOfAccounts_carriesNoFullNumber() throws Exception {
    var body =
        read(get("/api/trust-accounts?includeClosed=true").with(member()))
            .andExpect(jsonPath("$[*].accountNumber").isEmpty())
            .andExpect(
                jsonPath("$[?(@.id == '" + bankingId + "')].accountNumberLast4").value("1234"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertNoFullNumber(body, "member list");
  }

  @Test
  void memberSingleAccount_carriesNoFullNumber() throws Exception {
    for (var id : List.of(bankingId, investmentAccountId)) {
      var body =
          read(get("/api/trust-accounts/" + id).with(member()))
              .andExpect(jsonPath("$.accountNumber").doesNotExist())
              .andExpect(jsonPath("$.accountNumberLast4").isNotEmpty())
              .andReturn()
              .getResponse()
              .getContentAsString();
      assertNoFullNumber(body, "member single account " + id);
    }
  }

  @Test
  void ownerListAndSingleAccount_areMaskedToo() throws Exception {
    assertNoFullNumber(body(get("/api/trust-accounts").with(owner())), "owner list");
    assertNoFullNumber(body(get("/api/trust-accounts/" + bankingId).with(owner())), "owner get");
  }

  @Test
  void createAndPlaceResponses_carryNoFullNumber() {
    assertNoFullNumber(createdBody, "create response");
    assertNoFullNumber(placedBody, "place response");
  }

  @Test
  void updateResponse_carriesNoFullNumber() throws Exception {
    var body =
        mockMvc
            .perform(
                put("/api/trust-accounts/" + bankingId)
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"notes\": \"Masking update\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountNumber").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertNoFullNumber(body, "update response");
  }

  // --- The full number: only for MANAGE_TRUST, only through the edit dialog's endpoint ---

  @Test
  void memberIsRefusedTheFullNumber() throws Exception {
    mockMvc
        .perform(get("/api/trust-accounts/" + bankingId + "/account-number").with(member()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"))
        .andExpect(jsonPath("$.accountNumber").doesNotExist());
  }

  @Test
  void ownerAndAdminReadTheFullNumberForTheEditDialog() throws Exception {
    for (var jwt : List.of(owner(), admin())) {
      mockMvc
          .perform(get("/api/trust-accounts/" + bankingId + "/account-number").with(jwt))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.id").value(bankingId))
          .andExpect(jsonPath("$.accountNumber").value(BANKING_NUMBER));
    }
  }

  @Test
  void unknownAccount_fullNumberIs404() throws Exception {
    var unknown = UUID.randomUUID();
    mockMvc
        .perform(get("/api/trust-accounts/" + unknown + "/account-number").with(owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("TrustAccount not found"))
        .andExpect(jsonPath("$.detail").value("No trustaccount found with id " + unknown));
  }

  // --- Investments: the placement's number is masked on every read ---

  @Test
  void memberInvestmentReads_carryNoFullPlacementNumber() throws Exception {
    var listed =
        read(get("/api/trust-accounts/" + bankingId + "/investments").with(member()))
            .andExpect(jsonPath("$.content[0].accountNumber").doesNotExist())
            .andExpect(jsonPath("$.content[0].accountNumberLast4").value("8765"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertNoFullNumber(listed, "member account investments");
    assertNoFullNumber(
        body(get("/api/trust-investments").with(member())), "member all investments");
    assertNoFullNumber(
        body(get("/api/trust-investments/" + investmentId).with(member())),
        "member one investment");
    assertNoFullNumber(
        body(
            get("/api/trust-accounts/" + bankingId + "/investments/maturing?daysAhead=365")
                .with(member())),
        "member maturing investments");
  }

  @Test
  void ownerInvestmentReads_areMaskedToo() throws Exception {
    assertNoFullNumber(
        body(get("/api/trust-investments/" + investmentId).with(owner())), "owner one investment");
  }

  private ResultActions read(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc.perform(request).andExpect(status().isOk());
  }

  private String body(MockHttpServletRequestBuilder request) throws Exception {
    return read(request).andReturn().getResponse().getContentAsString();
  }

  private static void assertNoFullNumber(String body, String where) {
    assertThat(body)
        .as(where)
        .doesNotContain(BANKING_NUMBER)
        .doesNotContain(INVESTMENT_ACCOUNT_NUMBER)
        .doesNotContain(PLACEMENT_NUMBER)
        .doesNotContain("\"accountNumber\"");
  }
}
