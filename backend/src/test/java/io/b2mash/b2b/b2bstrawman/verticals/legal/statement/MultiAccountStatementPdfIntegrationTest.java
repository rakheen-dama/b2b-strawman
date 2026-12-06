package io.b2mash.b2b.b2bstrawman.verticals.legal.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.integration.storage.StorageService;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.template.DocumentTemplateRepository;
import io.b2mash.b2b.b2bstrawman.template.GeneratedDocumentRepository;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.CreateTrustAccountRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.InterestPresentation;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.RecordInvestmentInterestRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Phase 95 slice 681B (OBS F-1, F-2): the PDF of a statement with several accounts prints every
 * figure whole. The PDFs are the ones the product stores (Statement of Account) and sends (Client
 * Trust Statement); large amounts, and account names that are long, one long word, and one unbroken
 * run of letters. The documents are kept in {@code target/statement-pdf} to look at.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MultiAccountStatementPdfIntegrationTest {

  private static final String ORG_ID = "org_681b_multi_account_pdf";
  private static final String OWNER = "user_681b_pdf_owner";
  private static final String APPROVER = "user_681b_pdf_approver";

  /** A4 with the 20 mm margins of {@code document-default.css}, in points. */
  private static final float LEFT_EDGE = 20f / 25.4f * 72f;

  private static final float RIGHT_EDGE = 190f / 25.4f * 72f;
  private static final float ROUNDING = 0.05f;

  private static final String ORDINARY = "Mathebula and Partners Conveyancing Trust Account";
  private static final String COMPOUND = "Regspraktisynstrustrekening";
  private static final String UNBROKEN = "ABCDEFGHIJKLMNOPQRST".repeat(3);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private DocumentTemplateRepository documentTemplateRepository;
  @Autowired private GeneratedDocumentRepository generatedDocumentRepository;
  @Autowired private StorageService storageService;

  private String schema;
  private UUID ownerId;
  private UUID approverId;
  private TrustBooksFixture.Tenant books;
  private Client client;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService.provisionTenant(ORG_ID, "Layout Attorneys", "legal-za").schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "pdf_owner@test.com", "Pdf Owner", "owner"));
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, APPROVER, "pdf_approver@test.com", "Pdf Approver", "admin"));
    inTenant(
        () -> {
          var settings = orgSettingsService.getOrCreateForCurrentTenant();
          settings.setEnabledModules(List.of("disbursements", "trust_accounting"));
          settings.updateCurrency("ZAR");
          return orgSettingsRepository.save(settings);
        });
    books = fixture.tenant(schema, ORG_ID, ownerId);

    UUID ordinary = account(ORDINARY, "62000061111", true);
    UUID compound = account(COMPOUND, "62000062222", false);
    UUID unbroken = account(UNBROKEN, "62000063333", false);

    client = books.newClient("large amounts");
    for (UUID account : List.of(ordinary, compound, unbroken)) {
      books.deposit(account, client, "98765432.10", date("2025-09-28"));
      // the running balance of each account: R111 111 111,00
      books.deposit(account, client, "12345678.90", date("2025-09-29"));
    }
    UUID payment = books.requestPayment(unbroken, client, "12345678.90", date("2025-09-30"));
    books.approve(unbroken, payment, approverId, Expected.cashbookAndClient("-12345678.90"));

    UUID investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var placed =
        books.requestPlacement(
            ordinary, investmentAccount, client, "98765432.10", date("2025-09-29"));
    books.approvePlacement(
        ordinary,
        Expected.cashbookAndClient("-98765432.10"),
        investmentAccount,
        Expected.cashbookAndInvestment("98765432.10"),
        placed.depositTransactionId(),
        approverId);
    books.recordInterest(
        investmentAccount,
        Expected.cashbookAndInvestment("11728394.10"),
        placed.id(),
        new RecordInvestmentInterestRequest(
            date("2025-09-30"),
            new BigDecimal("12345678.00"),
            null,
            InterestPresentation.NET,
            null));
  }

  @AfterAll
  void booksBalanceFirmWide() {
    books.assertFirmBalanced();
  }

  @Test
  void clientTrustStatement_everyFigureWholeAndInsideThePage() throws Exception {
    var page = read("client-trust-statement", clientTrustStatementPdf());

    assertEverythingInsideThePage(page);
    assertThat(page.count("R111 111 111,00"))
        .as("the general and total columns of one account, two running balances of the others")
        .isEqualTo(2 + 3);
    assertThat(page.count("R98 765 432,10"))
        .as(
            "three deposits with their balances, the placement, the general and total columns of"
                + " the paid account with its last balance, the placed capital")
        .isEqualTo(6 + 1 + 3 + 1);
    assertThat(page.count("R12 345 678,90"))
        .as("three deposits, the payment, the balance after the placement and the general column")
        .isEqualTo(3 + 1 + 1 + 1);
    assertTotals(page);
    // the trust accounts table, the movements (3 + 2 + 3 rows), the interest
    assertThat(page.countWithoutSpaces(ORDINARY + "·••••1111")).isEqualTo(1 + 3 + 1);
    assertThat(page.countWithoutSpaces(COMPOUND + "·••••2222")).isEqualTo(1 + 2);
    assertThat(page.countWithoutSpaces(UNBROKEN + "·••••3333")).isEqualTo(1 + 3);
    assertThat(page.countWithoutSpaces("AccountDateTypeReferenceDescriptionAmountBalance"))
        .isEqualTo(1);
    assertThat(page.count("28 September"))
        .as("a date never breaks inside day and month")
        .isEqualTo(3);
    assertThat(page.count("29 September")).isEqualTo(4);
  }

  @Test
  void statementOfAccount_everyFigureWholeAndInsideThePage() throws Exception {
    var page = read("statement-of-account", statementOfAccountPdf());

    assertEverythingInsideThePage(page);
    assertThat(page.count("R111 111 111,00"))
        .as("the general and total columns of one account")
        .isEqualTo(2);
    assertThat(page.count("R98 765 432,10"))
        .as("three deposits, the placement, the paid account's two columns, the placed capital")
        .isEqualTo(3 + 1 + 2 + 1);
    assertThat(page.count("R12 345 678,90"))
        .as("three deposits, the payment, the general column")
        .isEqualTo(3 + 1 + 1);
    assertTotals(page);
    // D-166 (follow-up 4): the summary names the general part of the total (332 716 048,20 less
    // the invested 110 493 826,20); the old label is for one account only. RG-d's longer label
    // (RG-2 §3) wraps on the page: the figure, whole, starts the next line
    assertThat(page.text().replaceAll("\\s+", " "))
        .contains(
            "Of the total held in trust, held in the trust banking accounts (not invested):"
                + " R222 222 222,00")
        .doesNotContain("Trust balance held");
    // the trust accounts table, deposits (2 + 2 + 2), payments (1 + 0 + 1), the interest
    assertThat(page.countWithoutSpaces(ORDINARY + "·••••1111")).isEqualTo(1 + 2 + 1 + 1);
    assertThat(page.countWithoutSpaces(COMPOUND + "·••••2222")).isEqualTo(1 + 2);
    assertThat(page.countWithoutSpaces(UNBROKEN + "·••••3333")).isEqualTo(1 + 2 + 1);
    assertThat(page.countWithoutSpaces("AccountDateTypeReferenceDescriptionAmount")).isEqualTo(2);
    assertThat(page.count("28 September"))
        .as("a date never breaks inside day and month")
        .isEqualTo(3);
    assertThat(page.count("29 September")).isEqualTo(4);
  }

  /** Invested 98 765 432,10 + 11 728 394,10; held there 122 839 505,10; 332 716 048,20 in all. */
  private static void assertTotals(Page page) {
    assertThat(page.count("R110 493 826,20")).isPositive();
    assertThat(page.count("R122 839 505,10")).isPositive();
    assertThat(page.text()).contains("Total held in trust, all accounts: R332 716 048,20");
    // the interest row: gross, the Fund's share, net
    assertThat(page.count("R12 345 678,00")).isEqualTo(2);
    assertThat(page.count("R617 283,90")).isEqualTo(2);
    assertThat(page.count("R11 728 394,10")).isEqualTo(2);
  }

  private static void assertEverythingInsideThePage(Page page) {
    assertThat(page.glyphs())
        .filteredOn(
            glyph -> glyph.left() < LEFT_EDGE - ROUNDING || glyph.right() > RIGHT_EDGE + ROUNDING)
        .as("glyphs outside %.2f to %.2f pt", LEFT_EDGE, RIGHT_EDGE)
        .isEmpty();
    var ordered =
        page.glyphs().stream()
            .sorted(
                Comparator.comparingInt(Glyph::page)
                    .thenComparing(Glyph::baseline)
                    .thenComparing(Glyph::left))
            .toList();
    for (int i = 1; i < ordered.size(); i++) {
      var left = ordered.get(i - 1);
      var right = ordered.get(i);
      if (left.page() == right.page() && left.baseline() == right.baseline()) {
        // half a point: kerning of one word
        assertThat(right.left())
            .as("%s over %s", right, left)
            .isGreaterThanOrEqualTo(left.right() - 0.5f);
      }
    }
  }

  // --- the two PDFs, as the product makes them --------------------------------------------------

  private byte[] clientTrustStatementPdf() throws Exception {
    UUID template =
        inTenant(
            () ->
                documentTemplateRepository
                    .findPackSeeded("legal-za", "client-trust-statement")
                    .getFirst()
                    .getId());
    return mockMvc
        .perform(
            post("/api/templates/" + template + "/generate")
                .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"entityId":"%s","saveToDocuments":false,"acknowledgeWarnings":true}"""
                        .formatted(client.id())))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsByteArray();
  }

  private byte[] statementOfAccountPdf() throws Exception {
    String response =
        mockMvc
            .perform(
                post("/api/matters/" + client.matter() + "/statements")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"periodStart":"2025-09-01","periodEnd":"2025-09-30","templateId":null}"""))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    UUID id = UUID.fromString(JsonPath.read(response, "$.id"));
    return inTenant(
        () ->
            storageService.download(
                generatedDocumentRepository.findById(id).orElseThrow().getS3Key()));
  }

  // --- reading a PDF ----------------------------------------------------------------------------

  private record Glyph(int page, float baseline, float left, float right, String text) {}

  /** {@code text}: in the order the cells are painted, one line of a cell a line. */
  private record Page(String text, List<Glyph> glyphs) {

    /** Occurrences on one line: a figure broken over two lines is not counted. */
    int count(String figure) {
      return StringUtils.countOccurrencesOf(text, figure);
    }

    int countWithoutSpaces(String wanted) {
      return StringUtils.countOccurrencesOf(
          text.replaceAll("\\s+", ""), wanted.replaceAll("\\s+", ""));
    }
  }

  private static Page read(String name, byte[] pdf) throws IOException {
    Path file = Path.of("target", "statement-pdf", name + ".pdf");
    Files.createDirectories(file.getParent());
    Files.write(file, pdf);
    var glyphs = new ArrayList<Glyph>();
    var stripper =
        new PDFTextStripper() {
          @Override
          protected void writeString(String text, List<TextPosition> positions) throws IOException {
            for (var position : positions) {
              if (!position.getUnicode().isBlank()) {
                glyphs.add(
                    new Glyph(
                        getCurrentPageNo(),
                        position.getYDirAdj(),
                        position.getXDirAdj(),
                        position.getXDirAdj() + position.getWidthDirAdj(),
                        position.getUnicode()));
              }
            }
            super.writeString(text, positions);
          }
        };
    try (var document = Loader.loadPDF(pdf)) {
      String text = stripper.getText(document).replace(' ', ' ');
      return new Page(text, List.copyOf(glyphs));
    }
  }

  // --- fixture ----------------------------------------------------------------------------------

  private UUID account(String name, String number, boolean primary) {
    var id = new UUID[1];
    books.as(
        ownerId,
        () ->
            id[0] =
                trustAccountService
                    .createTrustAccount(
                        new CreateTrustAccountRequest(
                            name,
                            "First National Bank",
                            "250655",
                            number,
                            "GENERAL",
                            primary,
                            false,
                            null,
                            date("2025-09-01"),
                            "681B"))
                    .id());
    return id[0];
  }

  private static LocalDate date(String iso) {
    return LocalDate.parse(iso);
  }

  private <T> T inTenant(Supplier<T> body) {
    return ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, ownerId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .where(RequestScopes.CAPABILITIES, Set.of("VIEW_TRUST", "VIEW_LEGAL"))
        .call(() -> transactionTemplate.execute(tx -> body.get()));
  }
}
