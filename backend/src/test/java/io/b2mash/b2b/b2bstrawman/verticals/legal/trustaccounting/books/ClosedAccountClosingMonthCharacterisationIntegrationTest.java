package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.config.KaziTime;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * CHARACTERISATION TEST — RG-a (investigation, not a fix). It pins what the product does today with
 * the month in which a trust account closes; it states current behaviour, not the desired one.
 * Evidence: {@code qa_cycle/evidence/rg-a-closing-month/README.md}.
 *
 * <p>Story: client X's R500 arrives on account C in February (February reconciled and locked); it
 * is paid out on 10 March and C is closed on 15 March (balance nil). Account A, the primary, holds
 * client Y's R1 000 and is reconciled for March as usual. Then:
 *
 * <ol>
 *   <li>On 15 March the close stamps today as the close date (no date in the request) and the close
 *       check only warns that the final month is unreconciled.
 *   <li>On 20 March (the closing month has not ended) C's March reconciliation is refused: "The
 *       period end cannot be in the future".
 *   <li>After March has ended, A's March list locks but the firm-wide list is not stored: C, closed
 *       during March, is in scope (FD-11) and not locked.
 *   <li>The server still accepts C's March reconciliation through the public endpoints although C
 *       is CLOSED (D-45: the screens hide it, the server allows it); completing it locks C's March
 *       list and the firm-wide March list is then stored.
 * </ol>
 *
 * <p>"A day" is simulated by swapping the {@code clock} of the services whose "today" matters
 * ({@link TrustAccountService} for the close date, {@link TrustAccountCloseGuard} for the warning,
 * {@link TrustReconciliationService} for "the period end cannot be in the future") for a fixed SA
 * clock, restored afterwards — no new Spring context key. The rest runs on the real clock, which is
 * after March 2026.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosedAccountClosingMonthCharacterisationIntegrationTest {

  private static final String ORG_ID = "org_rga_closing_month";
  private static final String ALL_ACCOUNTS = "/api/trust-creditors/all-accounts";
  private static final LocalDate FEB_END = LocalDate.of(2026, 2, 28);
  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);
  private static final LocalDate CLOSE_DAY = LocalDate.of(2026, 3, 15);
  private static final LocalDate MID_CLOSING_MONTH = LocalDate.of(2026, 3, 20);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private TrustAccountCloseGuard closeGuard;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void closingMonthOfAClosedAccount_whatTheProductDoesToday() throws Exception {
    var firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, ORG_ID);
    var approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                "user_rga_approver",
                "rga_approver@test.com",
                "Approver",
                "admin"));
    var books = fixture.tenant(firm.schema(), ORG_ID, firm.ownerId());
    var a = firm.account("Account A", "GENERAL", true);
    var c = firm.account("Account C", "GENERAL", null);
    var x = books.newClient("rga client x");
    var y = books.newClient("rga client y");

    // February: X's R500 arrives on C; C's February is reconciled and its list locked.
    var xDeposit = books.deposit(c, x, "500.00", LocalDate.of(2026, 2, 2));
    var cFeb = importStatement(firm, c, "02/02/2026,Deposit received,500.00,500.00,RGA-C-FEB");
    var cFebDone = reconcile(firm, c, FEB_END, cFeb, xDeposit);
    assertThat(JsonPath.<String>read(cFebDone, "$.monthlyListId")).isNotNull();

    // March: Y's R1 000 on A; X's R500 paid out of C on 10 March (approved by a second member).
    var yDeposit = books.deposit(a, y, "1000.00", LocalDate.of(2026, 3, 1));
    var xPayment = books.requestPayment(c, x, "500.00", LocalDate.of(2026, 3, 10));
    books.approve(c, xPayment, approverId, Expected.cashbookAndClient("-500.00"));

    // (a) 15 March: the close check only warns; the close stamps today. POST /close has no body.
    onDay(
        CLOSE_DAY,
        () -> {
          firm.closeCheck(c)
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.canClose").value(true))
              .andExpect(jsonPath("$.blockers").isEmpty())
              .andExpect(
                  jsonPath("$.warnings[0]")
                      .value(
                          "The account's last reconciliation is for 28 February 2026. Reconcile"
                              + " the final month before you close it."));
          firm.close(c)
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.status").value("CLOSED"))
              .andExpect(jsonPath("$.closedDate").value(CLOSE_DAY.toString()));
        },
        trustAccountService,
        closeGuard);

    // (b) 20 March: the closing month has not ended — its month end is refused as "the future".
    var cMarch = new String[1];
    onDay(
        MID_CLOSING_MONTH,
        () -> {
          cMarch[0] = importStatement(firm, c, "10/03/2026,Payment,-500.00,0.00,RGA-C-MAR");
          createReconciliation(firm, c, MARCH_END, id(cMarch[0]))
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value("Invalid period end"))
              .andExpect(jsonPath("$.detail").value("The period end cannot be in the future"));
        },
        reconciliationService);

    // Real clock from here: March 2026 has ended. A's March list locks as usual.
    var aMarch = importStatement(firm, a, "01/03/2026,Deposit received,1000.00,1000.00,RGA-A-MAR");
    var aDone = reconcile(firm, a, MARCH_END, aMarch, yDeposit);
    assertThat(JsonPath.<String>read(aDone, "$.monthlyListId")).isNotNull();

    // The consequence: C (closed 15 March) is in scope for March and not locked, so the firm-wide
    // March list is not stored — and the page gives no "Not stored" reason (not every account
    // is locked).
    var before = allAccounts(firm);
    assertThat((Boolean) JsonPath.read(before, "$.fullyLocked")).isFalse();
    assertThat(JsonPath.<List<String>>read(before, "$.accounts[*].trustAccountId"))
        .containsExactlyInAnyOrder(a.toString(), c.toString());
    assertThat(account(before, c, "status")).isEqualTo("CLOSED");
    assertThat(account(before, c, "source")).isEqualTo("LIVE");
    assertThat(account(before, a, "source")).isEqualTo("LOCKED");
    assertThat((Object) JsonPath.read(before, "$.storedList")).isNull();
    assertThat((Object) JsonPath.read(before, "$.notStoredReason")).isNull();
    assertThat(storedCount(firm)).isZero();
    System.out.println("RG-a C's note on the all-accounts page: " + account(before, c, "note"));

    // (c) on the server: the CLOSED account's March reconciliation is still accepted through the
    // public endpoints (D-45: the screens offer no "New Reconciliation" on a closed account).
    firm.account(c)
        .andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.closedDate").value(CLOSE_DAY.toString()));
    var cDone = reconcile(firm, c, MARCH_END, cMarch[0], xPayment);
    assertThat(JsonPath.<String>read(cDone, "$.status")).isEqualTo("COMPLETED");
    assertThat(JsonPath.<String>read(cDone, "$.monthlyListId")).isNotNull();

    // ... and with C's closing month locked, the firm-wide March list is stored.
    var after = allAccounts(firm);
    assertThat((Boolean) JsonPath.read(after, "$.fullyLocked")).isTrue();
    assertThat((Object) JsonPath.read(after, "$.storedList")).isNotNull();
    assertThat(account(after, c, "source")).isEqualTo("LOCKED");
    assertThat(storedCount(firm)).isEqualTo(1);
  }

  // --- helpers ------------------------------------------------------------------------------

  private interface Step {
    void run() throws Exception;
  }

  /**
   * Runs {@code step} with "today" = {@code day} (midday SA time) in each of {@code services}:
   * their {@code clock} field is swapped for a fixed clock and restored afterwards.
   */
  private static void onDay(LocalDate day, Step step, Object... services) throws Exception {
    var fixed =
        Clock.fixed(day.atTime(LocalTime.NOON).atZone(KaziTime.ZONE).toInstant(), KaziTime.ZONE);
    var targets = new ArrayList<Object>();
    var saved = new ArrayList<Object>();
    for (Object service : services) {
      Object target = AopTestUtils.getUltimateTargetObject(service);
      targets.add(target);
      saved.add(ReflectionTestUtils.getField(target, "clock"));
    }
    try {
      targets.forEach(t -> ReflectionTestUtils.setField(t, "clock", fixed));
      step.run();
    } finally {
      for (int i = 0; i < targets.size(); i++) {
        ReflectionTestUtils.setField(targets.get(i), "clock", saved.get(i));
      }
    }
  }

  /** {@code POST /api/trust-accounts/{id}/bank-statements}: an FNB CSV with one line (201). */
  private String importStatement(TestTrustFirm firm, UUID account, String line) throws Exception {
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        %s
        """
            .formatted(line);
    var file =
        new MockMultipartFile(
            "file", "statement.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    return body(
        mockMvc
            .perform(
                multipart("/api/trust-accounts/" + account + "/bank-statements")
                    .file(file)
                    .with(firm.owner()))
            .andExpect(status().isCreated()));
  }

  private ResultActions createReconciliation(
      TestTrustFirm firm, UUID account, LocalDate periodEnd, UUID statementId) throws Exception {
    return mockMvc.perform(
        post("/api/trust-accounts/" + account + "/reconciliations")
            .with(firm.owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"periodEnd\":\"%s\",\"bankStatementId\":\"%s\"}"
                    .formatted(periodEnd, statementId)));
  }

  /**
   * The wizard's order through the public endpoints: create the draft (201), match the statement's
   * one line to {@code transactionId}, calculate, complete (200). Returns the completion's body.
   */
  private String reconcile(
      TestTrustFirm firm, UUID account, LocalDate periodEnd, String statement, UUID transactionId)
      throws Exception {
    UUID statementId = id(statement);
    var draft =
        body(
            createReconciliation(firm, account, periodEnd, statementId)
                .andExpect(status().isCreated()));
    String lineId = JsonPath.read(statement, "$.lines[0].id");
    mockMvc
        .perform(
            post("/api/bank-statement-lines/" + lineId + "/match")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"%s\"}".formatted(transactionId)))
        .andExpect(status().isOk());
    var expected = "{\"expectedBankStatementId\":\"%s\"}".formatted(statementId);
    mockMvc
        .perform(
            post("/api/trust-reconciliations/" + id(draft) + "/calculate")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(expected))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isBalanced").value(true));
    return body(
        mockMvc
            .perform(
                post("/api/trust-reconciliations/" + id(draft) + "/complete")
                    .with(firm.owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(expected))
            .andExpect(status().isOk()));
  }

  /** "Trust creditors, all accounts" for March, as the owner reads it (200). */
  private String allAccounts(TestTrustFirm firm) throws Exception {
    return body(
        mockMvc
            .perform(get(ALL_ACCOUNTS + "?periodEnd=" + MARCH_END).with(firm.owner()))
            .andExpect(status().isOk()));
  }

  private int storedCount(TestTrustFirm firm) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".trust_firm_monthly_lists WHERE period_end = ?"
            .formatted(firm.schema()),
        Integer.class,
        MARCH_END);
  }

  private static Object account(String body, UUID account, String field) {
    List<Object> values =
        JsonPath.read(body, "$.accounts[?(@.trustAccountId == '%s')].%s".formatted(account, field));
    assertThat(values).as("account " + account + " listed").hasSize(1);
    return values.getFirst();
  }

  private static UUID id(String body) {
    return UUID.fromString(JsonPath.read(body, "$.id"));
  }

  private static String body(ResultActions result) throws Exception {
    return result.andReturn().getResponse().getContentAsString();
  }
}
