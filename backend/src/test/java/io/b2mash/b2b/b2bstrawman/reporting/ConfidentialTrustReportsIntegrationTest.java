package io.b2mash.b2b.b2bstrawman.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEvent;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRepository;
import io.b2mash.b2b.b2bstrawman.member.MemberRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.orgrole.OrgRoleRepository;
import io.b2mash.b2b.b2bstrawman.orgrole.OrgRoleService;
import io.b2mash.b2b.b2bstrawman.orgrole.dto.OrgRoleDtos.CreateOrgRoleRequest;
import io.b2mash.b2b.b2bstrawman.orgrole.dto.OrgRoleDtos.OrgRoleResponse;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FU-95-7b (G95-1 residual risk, POPIA s19): the Section 35 auditor export and the investment
 * register print the full trust and s86(4) investment account numbers (founder ruling: the auditor
 * needs them). So generating either needs MANAGE_TRUST as well as VIEW_TRUST (and
 * FINANCIAL_VISIBILITY); each generation leaves one audit row flagged {@code
 * containsFullAccountNumbers}; and every output carries the confidential notice — the PDF on every
 * page, the CSV as its first line, the on-screen run as {@code confidential: true}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ConfidentialTrustReportsIntegrationTest {

  private static final String ORG_ID = "org_confidential_trust_rpts";
  private static final String OWNER = "user_ctr_owner";
  private static final String VIEWER = "user_ctr_view_trust";
  private static final String MANAGER = "user_ctr_manage_trust";
  private static final String SECTION_35 = "section-35-data-pack";
  private static final String REGISTER = "investment-register";
  private static final String FLAG = "containsFullAccountNumbers";
  private static final String NOTICE =
      "CONFIDENTIAL — contains full trust bank and investment account numbers. Share only with the"
          + " firm's trust auditor.";
  private static final String SLUGS = "$.categories[*].reports[*].slug";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private OrgRoleService orgRoleService;
  @Autowired private OrgRoleRepository orgRoleRepository;
  @Autowired private MemberRepository memberRepository;
  @Autowired private TrustInvestmentRepository trustInvestmentRepository;
  @Autowired private AuditEventRepository auditEventRepository;
  @Autowired private ReportDefinitionRepository reportDefinitionRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private String schema;
  private UUID ownerId;
  private UUID managerId;
  private UUID approverId;
  private UUID fundingAccount;
  private String investmentAccountNumber;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService
            .provisionTenant(ORG_ID, "Confidential Trust Reports Attorneys", "legal-za")
            .schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "ctr_owner@test.com", "CTR Owner", "owner"));
    var viewerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, VIEWER, "ctr_view@test.com", "CTR Viewer", "member"));
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                "user_ctr_approver",
                "ctr_approver@test.com",
                "CTR Approver",
                "admin"));
    managerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, MANAGER, "ctr_manage@test.com", "CTR Manager", "member"));
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, ownerId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .run(
            () -> {
              assign(
                  viewerId,
                  orgRoleService.createRole(
                      new CreateOrgRoleRequest(
                          "Trust viewer",
                          "financials + view trust",
                          Set.of("FINANCIAL_VISIBILITY", "VIEW_TRUST"))));
              assign(
                  managerId,
                  orgRoleService.createRole(
                      new CreateOrgRoleRequest(
                          "Trust manager",
                          "financials + view and manage trust",
                          Set.of("FINANCIAL_VISIBILITY", "VIEW_TRUST", "MANAGE_TRUST"))));
            });

    fixture.enableTrustModule(schema);
    var books = fixture.tenant(schema, ORG_ID, ownerId);
    fundingAccount = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var investor = books.newClient("confidential investor");
    // A placed and approved section 86(4) investment: on the register and (placed before the year
    // end) on the Section 35 pack's part (4). 648F: approved by a member other than its maker.
    books.deposit(fundingAccount, investor, "5000.00");
    var placed = books.requestPlacement(fundingAccount, investmentAccount, investor, "1500.00");
    books.approvePlacement(
        fundingAccount,
        Expected.cashbookAndClient("-1500.00"),
        investmentAccount,
        Expected.cashbookAndInvestment("1500.00"),
        placed.depositTransactionId(),
        approverId);
    investmentAccountNumber =
        books.read(
            () -> trustInvestmentRepository.findById(placed.id()).orElseThrow().getAccountNumber());
  }

  private void assign(UUID memberId, OrgRoleResponse role) {
    var member = memberRepository.findById(memberId).orElseThrow();
    member.setOrgRoleEntity(orgRoleRepository.findById(role.id()).orElseThrow());
    memberRepository.save(member);
  }

  // --- the gate: VIEW_TRUST without MANAGE_TRUST is refused everywhere -----------------------

  @Test
  void viewTrustWithoutManageTrust_isRefused_executePdfCsvPreviewAndDefinition() throws Exception {
    var jwt = TestJwtFactory.customRoleJwt(ORG_ID, VIEWER);
    for (var slug : List.of(SECTION_35, REGISTER)) {
      var params = params(slug);
      assertRefused(
          post("/api/report-definitions/" + slug + "/execute")
              .with(jwt)
              .contentType(MediaType.APPLICATION_JSON)
              .content(executeBody(params)));
      for (var path : List.of("/export/pdf", "/export/csv", "/preview")) {
        assertRefused(withParams(get("/api/report-definitions/" + slug + path), params).with(jwt));
      }
      assertRefused(get("/api/report-definitions/" + slug).with(jwt));
    }
  }

  @Test
  void viewTrustWithoutManageTrust_listOmitsBothReports_butKeepsOtherTrustReports()
      throws Exception {
    mockMvc
        .perform(get("/api/report-definitions").with(TestJwtFactory.customRoleJwt(ORG_ID, VIEWER)))
        .andExpect(status().isOk())
        .andExpect(jsonPath(SLUGS, not(hasItem(SECTION_35))))
        .andExpect(jsonPath(SLUGS, not(hasItem(REGISTER))))
        .andExpect(jsonPath(SLUGS, hasItem("trust-position")));
    mockMvc
        .perform(get("/api/report-definitions").with(TestJwtFactory.customRoleJwt(ORG_ID, MANAGER)))
        .andExpect(status().isOk())
        .andExpect(jsonPath(SLUGS, hasItem(SECTION_35)))
        .andExpect(jsonPath(SLUGS, hasItem(REGISTER)));
  }

  /** The other trust reports keep their gate: VIEW_TRUST alone still runs them. */
  @Test
  void viewTrustWithoutManageTrust_stillRunsOtherTrustReports() throws Exception {
    mockMvc
        .perform(
            post("/api/report-definitions/trust-position/execute")
                .with(TestJwtFactory.customRoleJwt(ORG_ID, VIEWER))
                .contentType(MediaType.APPLICATION_JSON)
                .content(executeBody(Map.of("asOfDate", "2026-03-31"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confidential").value(false));
  }

  // --- allowed callers: full numbers, the notice, one flagged audit row each ------------------

  @Test
  void custom_role_withManageTrust_runsBothReports() throws Exception {
    for (var slug : List.of(SECTION_35, REGISTER)) {
      mockMvc
          .perform(
              post("/api/report-definitions/" + slug + "/execute")
                  .with(TestJwtFactory.customRoleJwt(ORG_ID, MANAGER))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(executeBody(params(slug))))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.confidential").value(true));
    }
  }

  @Test
  void owner_execute_isConfidential_showsTheFullNumber_andLeavesOneFlaggedRow() throws Exception {
    for (var slug : List.of(SECTION_35, REGISTER)) {
      var before = rowIds("REPORT_GENERATED", slug);
      var body =
          mockMvc
              .perform(
                  post("/api/report-definitions/" + slug + "/execute")
                      .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER))
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(executeBody(params(slug))))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.confidential").value(true))
              .andReturn()
              .getResponse()
              .getContentAsString(StandardCharsets.UTF_8);
      assertThat(body).as(slug).contains(investmentAccountNumber);
      assertOneFlaggedRow("REPORT_GENERATED", slug, before, "preview");
    }
  }

  @Test
  void owner_pdf_carriesTheNoticeOnEveryPage_andTheFullNumber_andLeavesOneFlaggedRow()
      throws Exception {
    for (var slug : List.of(SECTION_35, REGISTER)) {
      var before = rowIds("REPORT_EXPORTED", slug);
      byte[] pdf =
          mockMvc
              .perform(
                  withParams(get("/api/report-definitions/" + slug + "/export/pdf"), params(slug))
                      .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER)))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsByteArray();
      var pages = pageTexts(pdf);
      assertThat(pages).as("%s pages", slug).isNotEmpty();
      for (int i = 0; i < pages.size(); i++) {
        assertThat(oneLine(pages.get(i))).as("%s page %d", slug, i + 1).contains(NOTICE);
      }
      // A narrow table cell wraps the number over two lines: compare without whitespace
      assertThat(String.join("", pages).replaceAll("\\s+", ""))
          .as(slug)
          .contains(investmentAccountNumber);
      assertOneFlaggedRow("REPORT_EXPORTED", slug, before, "pdf");
    }
  }

  @Test
  void owner_csv_opensWithTheNotice_carriesTheFullNumber_andLeavesOneFlaggedRow() throws Exception {
    for (var slug : List.of(SECTION_35, REGISTER)) {
      var before = rowIds("REPORT_EXPORTED", slug);
      var csv =
          mockMvc
              .perform(
                  withParams(get("/api/report-definitions/" + slug + "/export/csv"), params(slug))
                      .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER)))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString(StandardCharsets.UTF_8);
      assertThat(csv.lines().findFirst()).as(slug).contains("# " + NOTICE);
      assertThat(csv).as(slug).contains(investmentAccountNumber);
      assertOneFlaggedRow("REPORT_EXPORTED", slug, before, "csv");
    }
  }

  /** The HTML preview endpoint prints the numbers too: banner and one flagged row. */
  @Test
  void owner_htmlPreview_carriesTheNotice_andLeavesOneFlaggedRow() throws Exception {
    for (var slug : List.of(SECTION_35, REGISTER)) {
      var before = rowIds("REPORT_GENERATED", slug);
      var html =
          mockMvc
              .perform(
                  withParams(get("/api/report-definitions/" + slug + "/preview"), params(slug))
                      .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER)))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString(StandardCharsets.UTF_8);
      assertThat(html).as(slug).contains(NOTICE).contains(investmentAccountNumber);
      assertOneFlaggedRow("REPORT_GENERATED", slug, before, "html-preview");
    }
  }

  /** Only these two reports are marked: another trust report's CSV and audit row are unchanged. */
  @Test
  void otherReports_areNotMarked() throws Exception {
    var before = rowIds("REPORT_EXPORTED", "trust-position");
    var csv =
        mockMvc
            .perform(
                get("/api/report-definitions/trust-position/export/csv")
                    .param("asOfDate", "2026-03-31")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    assertThat(csv).doesNotContain("CONFIDENTIAL");
    assertThat(csv.lines().findFirst()).hasValueSatisfying(l -> assertThat(l).startsWith("# "));
    var added = newRows("REPORT_EXPORTED", "trust-position", before);
    assertThat(added).hasSize(1);
    assertThat(added.getFirst().getDetails()).doesNotContainKey(FLAG);
  }

  // --- helpers -------------------------------------------------------------------------------

  private Map<String, Object> params(String slug) {
    return SECTION_35.equals(slug)
        ? Map.of("trust_account_id", fundingAccount.toString(), "financial_year_end", "2026-03-31")
        : Map.of("trust_account_id", fundingAccount.toString());
  }

  private static String executeBody(Map<String, Object> params) {
    var parameters =
        params.entrySet().stream()
            .map(e -> "\"" + e.getKey() + "\":\"" + e.getValue() + "\"")
            .collect(Collectors.joining(","));
    return "{\"parameters\":{" + parameters + "},\"page\":0,\"size\":50}";
  }

  private static MockHttpServletRequestBuilder withParams(
      MockHttpServletRequestBuilder request, Map<String, Object> params) {
    params.forEach((k, v) -> request.param(k, String.valueOf(v)));
    return request;
  }

  private void assertRefused(MockHttpServletRequestBuilder request) throws Exception {
    mockMvc
        .perform(request)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Insufficient permissions"))
        .andExpect(jsonPath("$.detail").value(containsString("MANAGE_TRUST")));
  }

  private static List<String> pageTexts(byte[] pdf) {
    try (var doc = Loader.loadPDF(pdf)) {
      var pages = new ArrayList<String>();
      var stripper = new PDFTextStripper();
      for (int page = 1; page <= doc.getNumberOfPages(); page++) {
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        pages.add(stripper.getText(doc));
      }
      return pages;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** PDF text wraps a long line: compare on one line, single-spaced. */
  private static String oneLine(String text) {
    return text.replaceAll("\\s+", " ");
  }

  private void assertOneFlaggedRow(String eventType, String slug, Set<UUID> before, String format) {
    var added = newRows(eventType, slug, before);
    assertThat(added).as("%s rows added for %s", eventType, slug).hasSize(1);
    var row = added.getFirst();
    assertThat(row.getActorId()).isEqualTo(ownerId);
    assertThat(row.getDetails())
        .containsEntry("slug", slug)
        .containsEntry("format", format)
        .containsEntry(FLAG, true);
    assertThat(String.valueOf(row.getDetails())).doesNotContain(investmentAccountNumber);
  }

  private Set<UUID> rowIds(String eventType, String slug) {
    return rows(eventType, slug).stream().map(AuditEvent::getId).collect(Collectors.toSet());
  }

  private List<AuditEvent> newRows(String eventType, String slug, Set<UUID> before) {
    return rows(eventType, slug).stream().filter(e -> !before.contains(e.getId())).toList();
  }

  private List<AuditEvent> rows(String eventType, String slug) {
    var definition =
        inTenant(() -> reportDefinitionRepository.findBySlug(slug).orElseThrow().getId());
    return inTenant(
        () ->
            auditEventRepository
                .findByFilter(
                    "REPORT", definition, null, eventType, null, null, PageRequest.of(0, 500))
                .getContent()
                .stream()
                .filter(e -> e.getEventType().equals(eventType))
                .toList());
  }

  private <T> T inTenant(Supplier<T> body) {
    return ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .call(() -> transactionTemplate.execute(tx -> body.get()));
  }
}
