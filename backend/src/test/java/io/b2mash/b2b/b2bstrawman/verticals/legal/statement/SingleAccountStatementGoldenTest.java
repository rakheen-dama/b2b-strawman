package io.b2mash.b2b.b2bstrawman.verticals.legal.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.template.DocumentTemplateRepository;
import io.b2mash.b2b.b2bstrawman.template.PdfRenderingService;
import io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustMatterHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.verticals.legal.statement.dto.GenerateStatementRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.CreateTrustAccountRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.InterestPresentation;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.PlaceInvestmentRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.RecordInvestmentInterestRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.ReverseInterestRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.WithdrawInvestmentRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustStatementContext;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordDepositRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordPaymentRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.ReverseRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Phase 95 slice 681B, P-13 / HB-8: the Statement of Account and the Client Trust Statement of a
 * client with ONE trust account to print are byte-identical before and after the multi-account
 * layout. The snapshots under {@code src/test/resources/golden/statements/single-account/} were
 * generated on unchanged code (main @ d17bffdd6), in this slice's first commit; after that commit
 * neither they nor this test are edited in this phase.
 *
 * <p>Three firms with the same names and postings share the same snapshots: one banking account;
 * two, the client using only the primary; two, the client using only the one that is not primary.
 * Their ids are random and the clock is real, so equal bytes across them also prove that every
 * volatile place is normalised here ({@link #normalise}), in the test and not in the product. Every
 * posting has a fixed date in the past, so the "as at today" figures never move.
 *
 * <p>Only paths the slice leaves alone are driven: the two HTTP previews, the PDF preview service,
 * {@code build} and {@code buildFor}.
 *
 * <p>RG-c (founder ruling 2026-12-05, legal-za pack v19) relaxes HB-8 for one case only: a client
 * holding section 86(4) money invested at the end of the period. Its Statement of Account summary
 * prints general, invested and total lines in place of "Trust balance held". Here that is the March
 * statement of the investor, compared with {@code soa-march-invested.html}; that snapshot is main's
 * {@code soa-march.html} (left as it was) with exactly that one paragraph replaced, which {@link
 * #soaMarchInvested_isTheHb8SnapshotWithOnlyTheSummaryTrustLinesReplaced} proves. Every other
 * snapshot, including April's (the investment returned in the month, nothing invested at its end),
 * still holds byte for byte.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SingleAccountStatementGoldenTest {

  private static final String UPDATE_FLAG = "golden.statements.update";
  private static final Path SNAPSHOTS =
      Path.of("src/test/resources/golden/statements/single-account");
  private static final Path ACTUALS = Path.of("target/golden/statements");

  private static final Set<String> NO_VIEW_TRUST =
      Set.of("VIEW_LEGAL", "GENERATE_STATEMENT_OF_ACCOUNT");

  private static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);
  private static final LocalDate JAN_31 = LocalDate.of(2026, 1, 31);
  private static final LocalDate FEB_1 = LocalDate.of(2026, 2, 1);
  private static final LocalDate FEB_28 = LocalDate.of(2026, 2, 28);
  private static final LocalDate MARCH_31 = LocalDate.of(2026, 3, 31);
  private static final LocalDate APRIL_1 = LocalDate.of(2026, 4, 1);
  private static final LocalDate APRIL_30 = LocalDate.of(2026, 4, 30);

  /** The firms' shapes; everything the client sees is the same in all three. */
  private enum Shape {
    ONE,
    TWO,
    NONPRIMARY
  }

  /** A client and its one matter. */
  private record Party(UUID client, UUID matter) {}

  private record Firm(
      String orgId,
      String schema,
      String owner,
      UUID ownerId,
      UUID approverId,
      Party investor,
      Party plain,
      Party nothing) {}

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private DocumentTemplateRepository documentTemplateRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private TrustTransactionService transactionService;
  @Autowired private TrustInvestmentService investmentService;
  @Autowired private StatementService statementService;
  @Autowired private StatementOfAccountContextBuilder statementContextBuilder;
  @Autowired private ClientTrustStatementContext clientTrustStatementContext;
  @Autowired private PdfRenderingService pdfRenderingService;
  @Autowired private ObjectMapper objectMapper;

  private final Map<Shape, Firm> firms = new EnumMap<>(Shape.class);

  @BeforeAll
  void setup() throws Exception {
    for (var shape : Shape.values()) {
      firms.put(shape, firm(shape));
    }
  }

  // --- Statement of Account ---------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Shape.class)
  void soaMarch_depositsReversalPaymentsAndInvestment(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(
        shape, SOA_MARCH_INVESTED, soa(soaHtml(firm, firm.investor(), FEB_1, MARCH_31), 1));
  }

  /** RG-c: the March statement with R30 095,00 invested at 31 March (see the class comment). */
  private static final String SOA_MARCH_INVESTED = "soa-march-invested.html";

  /** The one paragraph of main's March snapshot that RG-c replaces. */
  private static final String MARCH_TRUST_BALANCE_HELD =
      "<p><strong>Trust balance held: </strong>R18&nbsp;749,50</p>";

  /** General R18 749,50 + invested R30 095,00 = R48 844,50 held in trust. */
  private static final String MARCH_INVESTED_SUMMARY =
      "<p><strong>Held in the trust banking account (not invested): </strong>R18&nbsp;749,50</p>"
          + "<p><strong>Invested on your instruction (section 86(4)): </strong>R30&nbsp;095,00</p>"
          + "<p><strong>Total held in trust: </strong>R48&nbsp;844,50</p>";

  /**
   * RG-c: the invested March snapshot is main's HB-8 snapshot with only the summary's trust line
   * replaced by the three lines; nothing else on the document moves.
   */
  @Test
  void soaMarchInvested_isTheHb8SnapshotWithOnlyTheSummaryTrustLinesReplaced() throws IOException {
    String hb8 = Files.readString(SNAPSHOTS.resolve("soa-march.html"), StandardCharsets.UTF_8);
    assertThat(hb8).containsOnlyOnce(MARCH_TRUST_BALANCE_HELD);
    assertThat(Files.readString(SNAPSHOTS.resolve(SOA_MARCH_INVESTED), StandardCharsets.UTF_8))
        .isEqualTo(hb8.replace(MARCH_TRUST_BALANCE_HELD, MARCH_INVESTED_SUMMARY));
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void soaApril_openingBalancesAndInvestmentReturned(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(
        shape, "soa-april.html", soa(soaHtml(firm, firm.investor(), APRIL_1, APRIL_30), 1));
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void soaBeforeFirstUse_theOnlyAccountWithNothingOnIt(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(
        shape, "soa-before-first-use.html", soa(soaHtml(firm, firm.investor(), JAN_1, JAN_31), 0));
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void soaPlain_noInvestment(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(shape, "soa-plain.html", soa(soaHtml(firm, firm.plain(), FEB_1, FEB_28), 0));
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void soaNoActivity_zeroBlock(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(
        shape, "soa-no-activity.html", soa(soaHtml(firm, firm.nothing(), FEB_1, FEB_28), 0));
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void soaWithheld_moduleOffAndNoViewTrust(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(
        shape,
        "soa-withheld.html",
        soa(moduleOff(firm, () -> soaHtml(firm, firm.investor(), FEB_1, MARCH_31)), 0));
    String noViewTrust =
        inTenant(
            firm,
            "owner",
            NO_VIEW_TRUST,
            () ->
                statementService
                    .generate(
                        firm.investor().matter(),
                        new GenerateStatementRequest(FEB_1, MARCH_31, null, false, false),
                        firm.ownerId())
                    .htmlPreview());
    assertGolden(shape, "soa-withheld.html", soa(noViewTrust, 0));
  }

  // --- Client Trust Statement -------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Shape.class)
  void ctsInvestor_allHistory(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(shape, "cts-investor.html", cts(ctsHtml(firm, firm.investor()), 2));
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void ctsPlain_noInvestment(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(shape, "cts-plain.html", cts(ctsHtml(firm, firm.plain()), 0));
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void ctsNoActivity(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(shape, "cts-no-activity.html", cts(ctsHtml(firm, firm.nothing()), 0));
  }

  @ParameterizedTest
  @EnumSource(Shape.class)
  void ctsWithheld_moduleOffAndNoViewTrust(Shape shape) throws Exception {
    var firm = firms.get(shape);
    assertGolden(
        shape, "cts-withheld.html", cts(moduleOff(firm, () -> ctsHtml(firm, firm.investor())), 0));
    UUID template = ctsTemplate(firm);
    String noViewTrust =
        inTenant(
            firm,
            "member",
            NO_VIEW_TRUST,
            () ->
                pdfRenderingService.previewHtml(
                    template, firm.investor().client(), firm.ownerId()));
    assertGolden(shape, "cts-withheld.html", cts(noViewTrust, 0));
  }

  // --- the context both documents are printed from ----------------------------------------

  /** Keys, their order, the values' scale: what a firm-edited template may read (R-6). */
  @ParameterizedTest
  @EnumSource(Shape.class)
  void trustContext_keysAndValues(Shape shape) throws Exception {
    var firm = firms.get(shape);
    Map<String, Object> both = new LinkedHashMap<>();
    both.put(
        "soa",
        owner(
            firm,
            () ->
                statementContextBuilder
                    .build(firm.investor().matter(), FEB_1, MARCH_31)
                    .get("trust")));
    both.put(
        "cts",
        owner(
            firm,
            () -> clientTrustStatementContext.buildFor(firm.investor().client()).orElseThrow()));
    String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(both);
    json = json.replace("\r\n", "\n");
    json = replaced(json, "(\"id\" : )\"[0-9a-f-]{36}\"", "$1\"{id}\"", TRUST_CONTEXT_IDS);
    json = replaced(json, "(\"statement_date\" : )\"[0-9-]{10}\"", "$1\"{date}\"", 1);
    json = investmentReferences(json, 3);
    assertGolden(shape, "trust-context.json", json);
  }

  /** The rows with an id in {@code trust-context.json}: 5 on the SoA (the CTS lines have none). */
  private static final int TRUST_CONTEXT_IDS = 5;

  // --- normalisation: each place anchored to its own label, and counted -------------------

  private static String soa(String html, int investmentReferences) {
    String out = css(html);
    out = replaced(out, "SOA-[0-9a-f]{8}-\\d{8}", "SOA-{matter}-{date}", 1);
    out = replaced(out, "(<strong>Generated: </strong>)[^<]*", "$1{date}", 1);
    out = replaced(out, "(<strong>Opened: </strong>)[^<]*", "$1{date}", 1);
    return investmentReferences(out, investmentReferences);
  }

  private static String cts(String html, int investmentReferences) {
    String out = css(html);
    out = replaced(out, "(<strong>Statement Date:</strong> )[^<]*", "$1{date}", 1);
    return investmentReferences(out, investmentReferences);
  }

  /** The style sheet is another test's subject. */
  private static String css(String html) {
    return replaced(html, "(?s)<style>.*?</style>", "<style>{css}</style>", 1);
  }

  /** Kazi's own placement and withdrawal references carry eight characters of the id. */
  private static String investmentReferences(String text, int expected) {
    return replaced(text, "INV-(WD-)?[0-9A-F]{8}", "INV-$1{investment}", expected);
  }

  private static String replaced(String text, String regex, String replacement, int expected) {
    var pattern = Pattern.compile(regex);
    assertThat(pattern.matcher(text).results().count())
        .as("places matching %s", regex)
        .isEqualTo(expected);
    return pattern.matcher(text).replaceAll(replacement);
  }

  // --- snapshots ----------------------------------------------------------------------------

  private static void assertGolden(Shape shape, String name, String actual) throws IOException {
    Files.createDirectories(ACTUALS);
    Files.writeString(ACTUALS.resolve(name), actual, StandardCharsets.UTF_8);
    Path snapshot = SNAPSHOTS.resolve(name);

    if (Boolean.getBoolean(UPDATE_FLAG)) {
      assertThat(System.getenv("CI")).as("snapshots are never written on CI").isNull();
      if (shape == Shape.ONE) {
        Files.createDirectories(SNAPSHOTS);
        Files.writeString(snapshot, actual, StandardCharsets.UTF_8);
      }
      fail(
          "snapshots written from -D"
              + UPDATE_FLAG
              + "=true; P-13: only on main's code. Re-run without the flag");
    }

    assertThat(snapshot).as("a missing snapshot is never created by a normal run").exists();
    assertThat(actual)
        .as("%s, firm %s (HB-8: one included account prints exactly as before)", name, shape)
        .isEqualTo(Files.readString(snapshot, StandardCharsets.UTF_8));
  }

  // --- fixture --------------------------------------------------------------------------------

  private Firm firm(Shape shape) throws Exception {
    String suffix = shape.name().toLowerCase();
    String orgId = "org_681b_golden_" + suffix;
    String owner = "user_681b_golden_owner_" + suffix;
    String schema =
        provisioningService.provisionTenant(orgId, "Golden Attorneys", "legal-za").schemaName();
    UUID ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, orgId, owner, "golden_owner_" + suffix + "@test.com", "Golden", "owner"));
    UUID approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                orgId,
                "user_681b_golden_approver_" + suffix,
                "golden_approver_" + suffix + "@test.com",
                "Golden Approver",
                "admin"));
    setModules(schema, List.of("disbursements", "trust_accounting"));

    var firm =
        new Firm(
            orgId,
            schema,
            owner,
            ownerId,
            approverId,
            party(schema, ownerId, "Golden Investor", "golden_investor@test.com"),
            party(schema, ownerId, "Golden Plain", "golden_plain@test.com"),
            party(schema, ownerId, "Golden Nothing", "golden_nothing@test.com"));

    UUID other = null;
    if (shape == Shape.NONPRIMARY) {
      other = account(firm, "Other Trust Account", "62000068102", true);
    }
    UUID golden = account(firm, "Golden Trust Account", "62000068101", shape != Shape.NONPRIMARY);
    if (shape == Shape.TWO) {
      other = account(firm, "Other Trust Account", "62000068102", false);
    }
    if (other != null) {
      var someoneElse = party(schema, ownerId, "Golden Other", "golden_other@test.com");
      deposit(firm, other, someoneElse, "1000.00", "GLD-DEP-8", LocalDate.of(2026, 2, 9));
    }
    UUID investments =
        as(
            firm,
            ownerId,
            () ->
                trustAccountService
                    .createTrustAccount(
                        new CreateTrustAccountRequest(
                            "Golden Section 86(4) Investments",
                            "Investec",
                            "580105",
                            "62000068109",
                            "INVESTMENT",
                            false,
                            false,
                            null,
                            JAN_1,
                            "681B golden",
                            InvestmentBasis.CLIENT_INSTRUCTION))
                    .id());

    postInvestorHistory(firm, golden, investments);
    deposit(firm, golden, firm.plain(), "1000.00", "GLD-DEP-9", LocalDate.of(2026, 2, 11));
    return firm;
  }

  private void postInvestorHistory(Firm firm, UUID golden, UUID investments) {
    var investor = firm.investor();
    deposit(firm, golden, investor, "50000.00", "GLD-DEP-1", LocalDate.of(2026, 2, 10));
    UUID sheriff =
        payment(firm, golden, investor, "400.00", "GLD-PAY-1", "Payment to sheriff", "2026-02-12");
    as(
        firm,
        firm.ownerId(),
        () ->
            transactionService.reverseTransaction(
                sheriff, new ReverseRequest("internal reason", LocalDate.of(2026, 2, 20))));
    payment(firm, golden, investor, "1250.50", "GLD-PAY-2", "Counsel's fees", "2026-03-02");

    var placed =
        as(
            firm,
            firm.ownerId(),
            () ->
                investmentService.placeInvestment(
                    golden,
                    new PlaceInvestmentRequest(
                        investments,
                        investor.client(),
                        investor.matter(),
                        "Investec",
                        "GLD-INV-1",
                        new BigDecimal("30000.00"),
                        new BigDecimal("0.0500"),
                        LocalDate.of(2026, 3, 5),
                        null,
                        null,
                        InvestmentBasis.CLIENT_INSTRUCTION)));
    as(
        firm,
        firm.approverId(),
        () ->
            transactionService.approveTransaction(
                placed.depositTransactionId(), firm.approverId()));
    interest(firm, placed.id(), LocalDate.of(2026, 3, 10), "100.00");
    UUID reversed = interest(firm, placed.id(), LocalDate.of(2026, 3, 15), "50.00");
    as(
        firm,
        firm.ownerId(),
        () ->
            investmentService.reverseInterest(
                reversed, new ReverseInterestRequest("internal reason")));
    interest(firm, placed.id(), LocalDate.of(2026, 4, 10), "200.00");
    as(
        firm,
        firm.ownerId(),
        () ->
            investmentService.withdrawInvestment(
                placed.id(), new WithdrawInvestmentRequest(LocalDate.of(2026, 4, 20))));
  }

  private Party party(String schema, UUID createdBy, String name, String email) {
    UUID client =
        ScopedValue.where(RequestScopes.TENANT_ID, schema)
            .call(
                () ->
                    transactionTemplate.execute(
                        tx ->
                            customerRepository
                                .save(
                                    TestCustomerFactory.createActiveCustomer(
                                        name, email, createdBy))
                                .getId()));
    UUID matter =
        TestTrustMatterHelper.openClientMatter(
            schema, transactionTemplate, projectRepository, client, "Golden matter", createdBy);
    return new Party(client, matter);
  }

  private UUID account(Firm firm, String name, String number, boolean primary) {
    return as(
        firm,
        firm.ownerId(),
        () ->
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
                        JAN_1,
                        "681B golden"))
                .id());
  }

  private void deposit(
      Firm firm, UUID account, Party party, String amount, String reference, LocalDate date) {
    as(
        firm,
        firm.ownerId(),
        () ->
            transactionService.recordDeposit(
                account,
                new RecordDepositRequest(
                    party.client(),
                    party.matter(),
                    new BigDecimal(amount),
                    reference,
                    "Deposit on instruction",
                    date)));
  }

  private UUID payment(
      Firm firm,
      UUID account,
      Party party,
      String amount,
      String reference,
      String description,
      String date) {
    UUID id =
        as(
            firm,
            firm.ownerId(),
            () ->
                transactionService
                    .recordPayment(
                        account,
                        new RecordPaymentRequest(
                            party.client(),
                            party.matter(),
                            new BigDecimal(amount),
                            reference,
                            description,
                            LocalDate.parse(date)))
                    .id());
    as(firm, firm.approverId(), () -> transactionService.approveTransaction(id, firm.approverId()));
    return id;
  }

  private UUID interest(Firm firm, UUID investment, LocalDate date, String gross) {
    return as(
        firm,
        firm.ownerId(),
        () ->
            investmentService
                .recordInterest(
                    investment,
                    new RecordInvestmentInterestRequest(
                        date, new BigDecimal(gross), null, InterestPresentation.NET, null))
                .id());
  }

  private void setModules(String schema, List<String> modules) {
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> {
                      var settings = orgSettingsService.getOrCreateForCurrentTenant();
                      settings.setEnabledModules(modules);
                      settings.updateCurrency("ZAR");
                      orgSettingsRepository.save(settings);
                    }));
  }

  private interface HtmlCall {
    String html() throws Exception;
  }

  private String moduleOff(Firm firm, HtmlCall call) throws Exception {
    setModules(firm.schema(), List.of("disbursements"));
    try {
      return call.html();
    } finally {
      setModules(firm.schema(), List.of("disbursements", "trust_accounting"));
    }
  }

  private String soaHtml(Firm firm, Party party, LocalDate start, LocalDate end) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/matters/" + party.matter() + "/statements")
                    .with(TestJwtFactory.ownerJwt(firm.orgId(), firm.owner()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"periodStart": "%s", "periodEnd": "%s", "templateId": null}
                        """
                            .formatted(start, end)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(
        result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.htmlPreview");
  }

  private UUID ctsTemplate(Firm firm) {
    return owner(
        firm,
        () ->
            documentTemplateRepository
                .findPackSeeded("legal-za", "client-trust-statement")
                .getFirst()
                .getId());
  }

  private String ctsHtml(Firm firm, Party party) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/templates/" + ctsTemplate(firm) + "/preview")
                    .with(TestJwtFactory.ownerJwt(firm.orgId(), firm.owner()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"entityId\":\"%s\"}".formatted(party.client())))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.html");
  }

  /** A posting by {@code member}: no outer transaction, as a request makes it. */
  private <T> T as(Firm firm, UUID member, Supplier<T> action) {
    return ScopedValue.where(RequestScopes.TENANT_ID, firm.schema())
        .where(RequestScopes.ORG_ID, firm.orgId())
        .where(RequestScopes.MEMBER_ID, member)
        .where(RequestScopes.ORG_ROLE, "owner")
        .where(RequestScopes.CAPABILITIES, TrustBooksFixture.TRUST_CAPABILITIES)
        .call(action::get);
  }

  private <T> T owner(Firm firm, Supplier<T> body) {
    return inTenant(firm, "owner", TrustBooksFixture.TRUST_CAPABILITIES, body);
  }

  private <T> T inTenant(Firm firm, String orgRole, Set<String> capabilities, Supplier<T> body) {
    return ScopedValue.where(RequestScopes.TENANT_ID, firm.schema())
        .where(RequestScopes.ORG_ID, firm.orgId())
        .where(RequestScopes.MEMBER_ID, firm.ownerId())
        .where(RequestScopes.ORG_ROLE, orgRole)
        .where(RequestScopes.CAPABILITIES, capabilities)
        .call(() -> transactionTemplate.execute(tx -> body.get()));
  }
}
