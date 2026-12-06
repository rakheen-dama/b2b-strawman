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
import io.b2mash.b2b.b2bstrawman.template.VariableFormatter;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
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
 * Phase 95 RG-c (founder ruling 2026-12-05; RG-2 question 4): a Statement of Account for a client
 * with ONE trust account and section 86(4) money invested at the end of the period prints three
 * summary lines — "General trust money" (since v20, RG-d: "Held in the trust banking account (not
 * invested)"), "Invested on your instruction (section 86(4))" and "Total held in trust" — in place
 * of "Trust balance held", so a client with everything invested no longer reads "Trust balance
 * held: R0,00". The total is general plus invested and is the figure the Client Trust Statement
 * prints as "Held in trust". A client with nothing invested at the end of the period (never
 * invested, or the investment returned in the period) keeps "Trust balance held" exactly as before
 * (HB-8, {@link SingleAccountStatementGoldenTest}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SingleAccountInvestedSummaryIntegrationTest {

  private static final String ORG_ID = "org_rgc_single_account_invested";
  private static final String OWNER = "user_rgc_owner";
  private static final String APPROVER = "user_rgc_approver";
  private static final Locale ZA = VariableFormatter.resolveLocale("ZAR");

  private static final String PERIOD_START = "2026-02-01";
  private static final String PERIOD_END = "2026-02-28";

  private static final String GENERAL =
      "<strong>Held in the trust banking account (not invested): </strong>";
  private static final String INVESTED =
      "<strong>Invested on your instruction (section 86(4)): </strong>";
  private static final String TOTAL = "<strong>Total held in trust: </strong>";
  private static final String TRUST_BALANCE_HELD = "<strong>Trust balance held: </strong>";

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
  @Autowired private StatementOfAccountContextBuilder statementContextBuilder;

  private String schema;
  private UUID ownerId;
  private UUID approverId;
  private TrustBooksFixture.Tenant books;

  /** R20 000 in, R5 000 placed, R95 net interest: general R15 000, invested R5 095. */
  private Client solo;

  /** R10 000 in, all of it placed: general R0, invested R10 000 (RG-2's "R0,00" case). */
  private Client allInvested;

  /** R8 000 in, R3 000 placed and returned in the period: nothing invested at its end. */
  private Client returned;

  /** R1 000 in, never invested. */
  private Client plain;

  @BeforeAll
  void setup() throws Exception {
    schema = provisioningService.provisionTenant(ORG_ID, "Solo Attorneys", "legal-za").schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "rgc_owner@test.com", "Rgc Owner", "owner"));
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, APPROVER, "rgc_approver@test.com", "Rgc Approver", "admin"));
    inTenant(
        () -> {
          var settings = orgSettingsService.getOrCreateForCurrentTenant();
          settings.setEnabledModules(List.of("disbursements", "trust_accounting"));
          settings.updateCurrency("ZAR");
          return orgSettingsRepository.save(settings);
        });
    books = fixture.tenant(schema, ORG_ID, ownerId);
    UUID account = account();

    solo = books.newClient("solo");
    books.deposit(account, solo, "20000.00", date("2026-02-10"));
    var soloPlaced = place(account, solo, "5000.00", date("2026-02-15"));
    books.recordInterest(
        soloPlaced.investmentAccount(),
        Expected.cashbookAndInvestment("95.00"),
        soloPlaced.investment(),
        new RecordInvestmentInterestRequest(
            date("2026-02-20"), new BigDecimal("100.00"), null, InterestPresentation.NET, null));

    allInvested = books.newClient("all invested");
    books.deposit(account, allInvested, "10000.00", date("2026-02-10"));
    place(account, allInvested, "10000.00", date("2026-02-11"));

    returned = books.newClient("returned");
    books.deposit(account, returned, "8000.00", date("2026-02-10"));
    var returnedPlaced = place(account, returned, "3000.00", date("2026-02-12"));
    books.withdraw(
        account,
        Expected.cashbookAndClient("3000.00"),
        returnedPlaced.investmentAccount(),
        Expected.cashbookAndInvestment("-3000.00"),
        returnedPlaced.investment(),
        date("2026-02-20"));

    plain = books.newClient("plain");
    books.deposit(account, plain, "1000.00", date("2026-02-10"));
  }

  @AfterAll
  void booksBalanceFirmWide() {
    books.assertFirmBalanced();
  }

  // --- one account, money invested: three lines ------------------------------------------------

  @Test
  void generalAndInvested_printGeneralInvestedAndTotal_inPlaceOfTrustBalanceHeld()
      throws Exception {
    String html = soaHtml(solo);

    assertThat(html)
        .contains(
            "<p>"
                + GENERAL
                + currency("15000.00")
                + "</p><p>"
                + INVESTED
                + currency("5095.00")
                + "</p><p>"
                + TOTAL
                + currency("20095.00")
                + "</p>")
        .containsOnlyOnce(GENERAL)
        .containsOnlyOnce(TOTAL)
        // the invested block above the summary, and the summary line
        .contains("<p><strong>Section 86(4) investment</strong></p>")
        .doesNotContain("Trust balance held")
        .doesNotContain("Total held in trust, all accounts")
        .doesNotContain("Of the total held in trust");
    assertThat(occurrences(html, INVESTED + currency("5095.00"))).isEqualTo(2);
  }

  @Test
  void everythingInvested_printsGeneralZero_andTheInvestedMoneyAsTheTotal() throws Exception {
    String html = soaHtml(allInvested);

    assertThat(html)
        .contains(
            "<p>"
                + GENERAL
                + currency("0")
                + "</p><p>"
                + INVESTED
                + currency("10000.00")
                + "</p><p>"
                + TOTAL
                + currency("10000.00")
                + "</p>")
        .doesNotContain("Trust balance held");
  }

  /** The SoA's total is the figure the Client Trust Statement prints as "Held in trust". */
  @Test
  void theTotal_isWhatTheClientTrustStatementPrints() throws Exception {
    for (var client : List.of(solo, allInvested)) {
      String soaTotal = figureAfter(soaHtml(client), TOTAL);
      String ctsHeld = figureAfter(ctsHtml(client), "<strong>Held in trust:</strong>");
      assertThat(soaTotal).as(client.name()).isEqualTo(ctsHeld);
    }
    assertThat(figureAfter(soaHtml(solo), TOTAL)).isEqualTo(currency("20095.00"));
  }

  @Test
  void theStoredPdf_printsTheThreeLines() throws Exception {
    String text = pdfText("solo", statementOfAccountPdf(solo));

    assertThat(text)
        .contains("Held in the trust banking account (not invested): R15 000,00")
        .contains("Total held in trust: R20 095,00")
        .doesNotContain("Trust balance held");
    assertThat(
            StringUtils.countOccurrencesOf(text, "Invested on your instruction (section 86(4)):"))
        .as("the invested block and the summary")
        .isEqualTo(2);
    assertThat(StringUtils.countOccurrencesOf(text, "R5 095,00")).isPositive();
  }

  @Test
  void theContext_flagsInvestedMoneyAtThePeriodEnd_inTheSummaryOnly() {
    Map<String, Object> summary = summaryOf(solo);
    assertThat(summary).containsEntry("trust_invested_held", true);
    assertThat(summaryOf(allInvested)).containsEntry("trust_invested_held", true);
    assertThat(summaryOf(returned)).containsEntry("trust_invested_held", false);
    assertThat(summaryOf(plain)).containsEntry("trust_invested_held", false);
  }

  // --- nothing invested at the end of the period: unchanged ------------------------------------

  @Test
  void investmentReturnedInThePeriod_keepsTrustBalanceHeld() throws Exception {
    String html = soaHtml(returned);

    assertThat(html)
        .contains("<p><strong>Section 86(4) investment</strong></p>")
        .contains(INVESTED + currency("0"))
        .containsOnlyOnce(TRUST_BALANCE_HELD)
        .contains(TRUST_BALANCE_HELD + currency("8000.00"))
        .doesNotContain(GENERAL)
        .doesNotContain(TOTAL);
  }

  @Test
  void neverInvested_keepsTrustBalanceHeld() throws Exception {
    String html = soaHtml(plain);

    assertThat(html)
        .containsOnlyOnce(TRUST_BALANCE_HELD)
        .contains(TRUST_BALANCE_HELD + currency("1000.00"))
        .doesNotContain("Section 86(4) investment")
        .doesNotContain(GENERAL)
        .doesNotContain(TOTAL);
  }

  // --- documents ---------------------------------------------------------------------------------

  private String soaHtml(Client client) throws Exception {
    return JsonPath.read(generateStatement(client), "$.htmlPreview");
  }

  private String generateStatement(Client client) throws Exception {
    return mockMvc
        .perform(
            post("/api/matters/" + client.matter() + "/statements")
                .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"periodStart":"%s","periodEnd":"%s","templateId":null}"""
                        .formatted(PERIOD_START, PERIOD_END)))
        .andExpect(status().isCreated())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  private byte[] statementOfAccountPdf(Client client) throws Exception {
    UUID id = UUID.fromString(JsonPath.read(generateStatement(client), "$.id"));
    return inTenant(
        () ->
            storageService.download(
                generatedDocumentRepository.findById(id).orElseThrow().getS3Key()));
  }

  private String ctsHtml(Client client) throws Exception {
    UUID template =
        inTenant(
            () ->
                documentTemplateRepository
                    .findPackSeeded("legal-za", "client-trust-statement")
                    .getFirst()
                    .getId());
    String response =
        mockMvc
            .perform(
                post("/api/templates/" + template + "/preview")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"entityId\":\"%s\"}".formatted(client.id())))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return JsonPath.read(response, "$.html");
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> summaryOf(Client client) {
    return inTenant(
        () ->
            (Map<String, Object>)
                statementContextBuilder
                    .build(client.matter(), date(PERIOD_START), date(PERIOD_END))
                    .get("summary"));
  }

  private static String pdfText(String name, byte[] pdf) throws IOException {
    Path file = Path.of("target", "statement-pdf", "rg-c-" + name + ".pdf");
    Files.createDirectories(file.getParent());
    Files.write(file, pdf);
    try (var document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document).replace(' ', ' ').replace(' ', ' ');
    }
  }

  /** The text after {@code label} up to the next tag, trimmed. */
  private static String figureAfter(String html, String label) {
    var matcher = Pattern.compile(Pattern.quote(label) + "\\s*([^<]*)<").matcher(html);
    assertThat(matcher.find()).as("%s in the document", label).isTrue();
    String figure = matcher.group(1).trim();
    assertThat(matcher.find()).as("%s only once", label).isFalse();
    return figure;
  }

  private static int occurrences(String text, String wanted) {
    return StringUtils.countOccurrencesOf(text, wanted);
  }

  private static String currency(String amount) {
    return VariableFormatter.format(new BigDecimal(amount), "currency", ZA);
  }

  // --- fixture -----------------------------------------------------------------------------------

  private record Placed(UUID investmentAccount, UUID investment) {}

  private Placed place(UUID funding, Client client, String principal, LocalDate date) {
    UUID investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var placed = books.requestPlacement(funding, investmentAccount, client, principal, date);
    books.approvePlacement(
        funding,
        Expected.cashbookAndClient("-" + principal),
        investmentAccount,
        Expected.cashbookAndInvestment(principal),
        placed.depositTransactionId(),
        approverId);
    return new Placed(investmentAccount, placed.id());
  }

  private UUID account() {
    var id = new UUID[1];
    books.as(
        ownerId,
        () ->
            id[0] =
                trustAccountService
                    .createTrustAccount(
                        new CreateTrustAccountRequest(
                            "Solo Trust Account",
                            "First National Bank",
                            "250655",
                            "62000069101",
                            "GENERAL",
                            true,
                            false,
                            null,
                            date("2026-01-01"),
                            "RG-c"))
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
