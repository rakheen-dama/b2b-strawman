package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import static org.assertj.core.api.Assertions.assertThat;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.multitenancy.OrgSchemaMappingRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportRenderingService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.CreateTrustAccountRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phase 95 follow-up 3 (D-98, F-679B-15): the printed Client Ledger Statement names whose ledger it
 * is and on which trust account — the client's name and the account's label ({@code
 * TrustAccountLabels}, "{name} · ••••{last4}", never the full number) — on every output path: the
 * result's {@code summary.header}, the HTML, the PDF and the CSV's metadata lines. The client's
 * money sits on the firm's second account (not the first one opened), so a header that fell back to
 * another account would fail here. Rows and figures are unchanged.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClientLedgerStatementHeaderIntegrationTest {

  private static final String ORG_ID = "org_cls_header_test";

  /** The summary entry the header lines travel in (the wire key, pinned literally). */
  private static final String HEADER = "header";

  private static final String ACCOUNT_A_NAME = "Header Main Trust";
  private static final String ACCOUNT_A_NUMBER = "62001111111";
  private static final String ACCOUNT_B_NAME = "Header Conveyancing Trust";
  private static final String ACCOUNT_B_NUMBER = "62009874321";
  private static final String ACCOUNT_B_LABEL = "Header Conveyancing Trust · ••••4321";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSchemaMappingRepository orgSchemaMappingRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private ClientLedgerStatementQuery ledgerStatementQuery;
  @Autowired private ReportRenderingService renderingService;

  private String schema;
  private UUID memberId;
  private String clientName;
  private Map<String, Object> params;

  @BeforeAll
  void setup() throws Exception {
    provisioningService.provisionTenant(ORG_ID, "Ledger Header Attorneys", "legal-za");
    schema = orgSchemaMappingRepository.findByClerkOrgId(ORG_ID).orElseThrow().getSchemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_clsh_owner", "clsh_owner@test.com", "CLSH Owner", "owner"));
    var books = fixture.tenant(schema, ORG_ID, memberId);
    UUID accountA = account(ACCOUNT_A_NAME, ACCOUNT_A_NUMBER, true);
    UUID accountB = account(ACCOUNT_B_NAME, ACCOUNT_B_NUMBER, false);
    var client = books.newClient("ledger header");
    clientName = client.name();
    books.deposit(accountA, client, "100.00");
    books.deposit(accountB, client, "750.00");
    params = new HashMap<>();
    params.put("trust_account_id", accountB);
    params.put("customer_id", client.id());
    params.put("dateFrom", "2026-01-01");
    params.put("dateTo", books.today().toString());
  }

  private UUID account(String name, String number, boolean primary) {
    return inTenant(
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
                        LocalDate.of(2026, 1, 1),
                        "follow-up 3 header account"))
                .id());
  }

  private <T> T inTenant(Supplier<T> body) {
    return ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, memberId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .call(() -> transactionTemplate.execute(tx -> body.get()));
  }

  private ReportResult result() {
    return inTenant(() -> ledgerStatementQuery.executeAll(new HashMap<>(params)));
  }

  @Test
  void summaryHeader_namesTheClientAndTheMaskedAccount_figuresUnchanged() {
    var result = result();
    assertThat(result.summary().get(HEADER))
        .isEqualTo(Map.of("Client", clientName, "Trust account", ACCOUNT_B_LABEL));
    // Account B only: one deposit of 750.00, never account A's 100.00
    assertThat(result.rows()).hasSize(1);
    assertThat((BigDecimal) result.rows().getFirst().get("credit")).isEqualByComparingTo("750.00");
    assertThat((BigDecimal) result.summary().get("openingBalance")).isEqualByComparingTo("0");
    assertThat((BigDecimal) result.summary().get("closingBalance")).isEqualByComparingTo("750.00");
    assertThat(List.<Object>copyOf(((Map<?, ?>) result.summary().get(HEADER)).keySet()))
        .as("the client first, then the account")
        .containsExactly("Client", "Trust account");
  }

  @Test
  void htmlAndPdf_printTheClientAndTheMaskedAccount_neverTheFullNumber() {
    var definition = TrustReportPackSeeder.shipped("client-ledger-statement");
    var result = result();

    var html = inTenant(() -> renderingService.renderHtml(definition, result, params));
    assertThat(html)
        .contains("Client:")
        .contains(clientName)
        .contains("Trust account:")
        .contains(ACCOUNT_B_LABEL)
        .doesNotContain(ACCOUNT_B_NUMBER)
        .doesNotContain(ACCOUNT_A_NAME);

    byte[] pdf = inTenant(() -> renderingService.renderPdf(definition, result, params));
    String text;
    try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
      text = new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    assertThat(text)
        .contains("Client: " + clientName)
        .contains("Trust account: " + ACCOUNT_B_LABEL)
        .doesNotContain(ACCOUNT_B_NUMBER)
        .doesNotContain(ACCOUNT_A_NAME);
  }

  @Test
  void csv_carriesTheClientAndTheMaskedAccountInItsMetadataLines() {
    var definition = TrustReportPackSeeder.shipped("client-ledger-statement");
    var result = result();
    var csvOut = new ByteArrayOutputStream();
    try {
      renderingService.writeCsv(definition, result, params, csvOut);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    var lines = csvOut.toString(StandardCharsets.UTF_8).lines().toList();
    assertThat(lines.get(0)).isEqualTo("# Client Ledger Statement");
    assertThat(lines.get(1)).startsWith("# Generated: ");
    // FU-95-12: the parameters line is one quoted CSV cell (its ", " separators are inside it)
    assertThat(lines.get(2)).startsWith("\"# Parameters: ").endsWith("\"");
    assertThat(lines.get(3)).isEqualTo("# Client: " + clientName);
    assertThat(lines.get(4)).isEqualTo("# Trust account: " + ACCOUNT_B_LABEL);
    assertThat(lines.get(5))
        .as("the column header row is unchanged")
        .isEqualTo("Date,Reference,Type,Description,Debit,Credit,Running Balance");
    assertThat(lines).hasSize(7);
    assertThat(String.join("\n", lines)).doesNotContain(ACCOUNT_B_NUMBER);
  }
}
