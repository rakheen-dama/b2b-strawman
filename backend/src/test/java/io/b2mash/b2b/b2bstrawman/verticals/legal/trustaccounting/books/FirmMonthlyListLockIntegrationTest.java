package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static io.b2mash.b2b.b2bstrawman.testutil.FixedDay.onDay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustInvestmentAccountHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.BankStatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.TrustReconciliationResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionRepository;
import jakarta.persistence.EntityManager;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

/**
 * The stored firm-wide monthly trust creditors list (Phase 95 683B, §20.3.9.3, ADR-408): written
 * once, from locked lists only, by the completion that locks the last in-scope account. A
 * completion is never refused because of it (HB-12). Each case has a firm of its own ({@code
 * period_end} is unique per tenant).
 *
 * <p>RG-b (founder 2026-12-05, P-1 reversed; supersedes P-1 (a)): when every in-scope account is
 * locked the list is stored even when entries landed between the accounts' locks; those late
 * entries are stored with it, and the stored list shows the position with them counted and the
 * timing sentence (no deficit) or the shortfall warning (a deficit, rule 54.14.10). Totals that do
 * not tie with no late entry still store nothing.
 *
 * <p>The two {@code characterise_*} cases were written first, on main's code (683.6): they pin P-1
 * — the firm-wide totals when the lists lock apart — and, since the hook, that the completion still
 * succeeds; since RG-b, that the list is stored with the late entry beside it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FirmMonthlyListLockIntegrationTest {

  private static final String ALL_ACCOUNTS = "/api/trust-creditors/all-accounts";
  private static final String LISTS = "/api/trust-firm-monthly-lists";
  private static final String MARCH_END = "2026-03-31";
  private static final LocalDate MARCH_END_DATE = LocalDate.parse(MARCH_END);
  private static final String FULL_NUMBER = "62000004821";

  /** RG-b: the stored list's sentence when the position with the late entries has no deficit. */
  private static final String TIMING =
      "An entry dated in or before this month was recorded after an account's list was locked."
          + " The difference shown comes from that timing, not from a shortfall. See 'Entered"
          + " after a list was locked'.";

  /** RG-b: the stored list's warning when the position with the late entries is a deficit. */
  private static final String SHORTFALL =
      "An entry dated in or before this month was recorded after an account's list was locked."
          + " With those entries counted, the trust money held is less than the trust creditors:"
          + " this may be a shortfall. Investigate now: a shortfall must be reported to the Legal"
          + " Practice Council (rule 54.14.10). See 'Entered after a list was locked'.";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private EntityManager entityManager;
  @Autowired private TrustAccountService trustAccountService;

  /** A firm, its books (the owner is the maker), and a second member who may approve. */
  private record Books(TestTrustFirm firm, TrustBooksFixture.Tenant tenant, UUID approverId) {}

  // --- 683.6: P-1 characterisation (the firm-wide assembly when the lists lock apart) ---------

  /**
   * P-1 / AC-8, section 86(3): A's March list locks; then a placement dated 20 March moves R600
   * from A to the investment account I3; I3's March list locks with it. A's frozen list still holds
   * the R600 as bank money, I3 holds it too, and its inter-account line is dropped firm-wide: the
   * firm-wide difference is −R600, not 0. Since 683B: I3's completion succeeds. Since RG-b: the
   * list is stored with A's placement as a late entry; with it counted the position ties (R1 000
   * against R400 + R600), so the stored list gives the timing sentence.
   */
  @Test
  void characterise_s86_3_placementBetweenTwoLocks_firmDifferenceIsNotZero() throws Exception {
    var books = books("org_fml_char_s86_3");
    var a = books.firm().account("Account A", "GENERAL", true);
    var i3 = books.firm().account("Investment I3", "INVESTMENT", null);
    lockMarch(books, a, books.tenant().newClient("fml char s86_3"), "1000.00");
    var placed = books.tenant().requestPlacement(a, i3, null, "600.00", LocalDate.of(2026, 3, 20));
    books
        .tenant()
        .approvePlacement(
            a,
            Expected.cashbookAndInterAccount("-600.00"),
            i3,
            Expected.cashbookAndInterAccount("600.00"),
            placed.depositTransactionId(),
            books.approverId());
    var log = new ArrayList<ILoggingEvent>();
    var i3Locked = hookLog(log, () -> lockEmptyMarch(books, i3));

    assertCompleted(books, i3Locked);
    // one line, ids only (D-228); the stored-with-late-entries branch, not a swallowed failure
    assertThat(log)
        .singleElement()
        .satisfies(
            e -> {
              assertThat(e.getLevel()).isEqualTo(Level.INFO);
              assertThat(e.getFormattedMessage())
                  .isEqualTo(
                      "Firm monthly list for 2026-03-31 stored with entries recorded after a lock"
                          + " (accounts %s)"
                              .formatted(List.of(a, i3))); // the assembly's order: by name
              // ids only, no amount: pinned by the equality above. (Main also asserted
              // doesNotContain("600"), which fails whenever a random account id contains "600";
              // seen once in this PR's full verify.)
            });
    var body = allAccounts(books);
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isTrue();
    assertThat(money(JsonPath.read(body, "$.comparison.creditorTotal")))
        .isEqualByComparingTo("1000.00");
    assertThat(money(JsonPath.read(body, "$.comparison.bankTotal")))
        .isEqualByComparingTo("1000.00");
    assertThat(money(JsonPath.read(body, "$.comparison.investmentAccountTotal")))
        .isEqualByComparingTo("600.00");
    assertThat(money(JsonPath.read(body, "$.comparison.difference")))
        .isEqualByComparingTo("-600.00");
    assertThat(JsonPath.<List<String>>read(body, "$.afterLock[*].trustAccountId"))
        .containsExactly(a.toString());
    assertThat(money(JsonPath.read(body, "$.afterLock[0].cashbookEffect")))
        .isEqualByComparingTo("-600.00");
    assertThat(JsonPath.<String>read(body, "$.interAccountNote")).isNotNull();
    // RG-b: stored, the late entry beside it
    assertThat(storedCount(books)).isEqualTo(1);
    var id = storedId(books);
    assertThat(JsonPath.<String>read(body, "$.storedList.id")).isEqualTo(id.toString());
    assertThat((Object) JsonPath.read(body, "$.notStoredReason")).isNull();
    var stored = storedList(books, id, "");
    // the locked figures, as frozen (HB-9: the creditor total is the sum of the rows)
    assertComparison(stored, "$.comparison", "1000.00", "1000.00", "600.00", "-600.00");
    assertThat(money(JsonPath.read(stored, "$.comparison.creditorTotal")))
        .isEqualByComparingTo(sumOf(JsonPath.read(stored, "$.rows.content[*].total")));
    // the late entry, stored with the list
    assertThat(JsonPath.<List<String>>read(stored, "$.lateEntries[*].trustAccountId"))
        .containsExactly(a.toString());
    assertThat(JsonPath.<String>read(stored, "$.lateEntries[0].transactionDate"))
        .isEqualTo("2026-03-20");
    assertThat(JsonPath.<String>read(stored, "$.lateEntries[0].periodEnd")).isEqualTo(MARCH_END);
    assertThat(JsonPath.<String>read(stored, "$.lateEntries[0].ledger")).isEqualTo("INTER_ACCOUNT");
    assertThat(money(JsonPath.read(stored, "$.lateEntries[0].cashbookEffect")))
        .isEqualByComparingTo("-600.00");
    // the position with it counted: no deficit, so the timing sentence
    assertComparison(stored, "$.withLateEntries.comparison", "1000.00", "400.00", "600.00", "0.00");
    assertThat((Boolean) JsonPath.read(stored, "$.withLateEntries.possibleShortfall")).isFalse();
    assertThat(JsonPath.<String>read(stored, "$.withLateEntries.note")).isEqualTo(TIMING);
    assertThat(auditDetails(books, id)).contains("\"late_entry_count\": 1");
  }

  /**
   * P-1 / AC-8, section 86(4): client X's R1 000 is on A when A's March list locks; then a
   * placement for X dated 20 March moves R600 to the investment account I4; I4's March list locks
   * with it. The firm-wide totals tie, but X's R600 is counted twice: R1 000 general (frozen on A)
   * and R600 invested (I4), R1 600 though X holds R1 000. Since 683B: I4's completion succeeds.
   * Since RG-b: the list is stored with the placement as a late entry; with it counted X holds R1
   * 000 (R1 000 against R400 + R600), so the timing sentence.
   */
  @Test
  void characterise_s86_4_placementBetweenTwoLocks_balancedButCountedTwice() throws Exception {
    var books = books("org_fml_char_s86_4");
    var a = books.firm().account("Account A", "GENERAL", true);
    var i4 =
        TestTrustInvestmentAccountHelper.openInvestmentAccount(
            mockMvc,
            books.firm().owner(),
            "Investment I4",
            "62000009999",
            InvestmentBasis.CLIENT_INSTRUCTION);
    var x = books.tenant().newClient("fml char s86_4");
    lockMarch(books, a, x, "1000.00");
    var placed = books.tenant().requestPlacement(a, i4, x, "600.00", LocalDate.of(2026, 3, 20));
    books
        .tenant()
        .approvePlacement(
            a,
            Expected.cashbookAndClient("-600.00"),
            i4,
            Expected.cashbookAndInvestment("600.00"),
            placed.depositTransactionId(),
            books.approverId());
    var i4Locked = lockEmptyMarch(books, i4);

    assertCompleted(books, i4Locked);
    var body = allAccounts(books);
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isTrue();
    assertThat(money(JsonPath.read(body, "$.comparison.difference"))).isEqualByComparingTo("0");
    var row = "$.rows.content[?(@.clientId == '%s')]".formatted(x.id());
    assertThat(sumOf(JsonPath.read(body, row + ".generalBalance"))).isEqualByComparingTo("1000.00");
    assertThat(sumOf(JsonPath.read(body, row + ".investedBalance"))).isEqualByComparingTo("600.00");
    assertThat(sumOf(JsonPath.read(body, row + ".total"))).isEqualByComparingTo("1600.00");
    assertThat(JsonPath.<List<Object>>read(body, "$.afterLock")).isNotEmpty();
    // RG-b: balanced as locked, a late entry — stored, with the position as the books now say
    assertThat(storedCount(books)).isEqualTo(1);
    assertThat((Object) JsonPath.read(body, "$.notStoredReason")).isNull();
    var stored = storedList(books, storedId(books), "");
    assertComparison(stored, "$.comparison", "1600.00", "1000.00", "600.00", "0.00");
    assertThat(JsonPath.<List<String>>read(stored, "$.lateEntries[*].trustAccountId"))
        .containsExactly(a.toString());
    assertThat(JsonPath.<String>read(stored, "$.lateEntries[0].ledger")).isEqualTo("CLIENT");
    assertThat(money(JsonPath.read(stored, "$.lateEntries[0].ledgerEffect")))
        .isEqualByComparingTo("-600.00");
    assertComparison(stored, "$.withLateEntries.comparison", "1000.00", "400.00", "600.00", "0.00");
    assertThat((Boolean) JsonPath.read(stored, "$.withLateEntries.possibleShortfall")).isFalse();
    assertThat(JsonPath.<String>read(stored, "$.withLateEntries.note")).isEqualTo(TIMING);
  }

  // --- 683.10: the lock hook ------------------------------------------------------------------

  /**
   * X5: A's and B's March reconciliations complete at once. The first holds the firm-list lock to
   * its commit and sees B's list uncommitted (not locked), so it stores nothing; B waits on the
   * lock — observed in {@code pg_stat_activity} — then sees both lists and stores the one row.
   */
  @Test
  void twoAccountsCompletingAtOnce_exactlyOneRow() throws Exception {
    var books = books("org_fml_race");
    var a = books.firm().account("Account A", "GENERAL", true);
    var b = books.firm().account("Account B", "GENERAL", null);
    var draftA = draftMarch(books, a, books.tenant().newClient("fml race a"), "1000.00");
    var draftB = draftMarch(books, b, books.tenant().newClient("fml race b"), "400.00");
    var completedA = new AtomicReference<TrustReconciliationResponse>();
    var completedB = new AtomicReference<TrustReconciliationResponse>();

    var outcome =
        race(
            books,
            () ->
                completedA.set(
                    reconciliationService.completeReconciliation(
                        draftA.id(), draftA.bankStatementId())),
            () ->
                completedB.set(
                    reconciliationService.completeReconciliation(
                        draftB.id(), draftB.bankStatementId())));

    assertThat(outcome.second()).as("B's completion").isNull();
    assertThat(outcome.secondBlockedOnFirst())
        .as("B's completion waited for the firm-list lock")
        .isTrue();
    assertCompleted(books, completedA.get());
    assertCompleted(books, completedB.get());
    assertThat(storedCount(books)).isEqualTo(1);
    assertThat(auditCount(books)).isEqualTo(1);
    var stored = storedList(books, storedId(books), "");
    assertThat(JsonPath.<List<String>>read(stored, "$.accounts[*].monthlyListId"))
        .containsExactly(
            completedA.get().monthlyListId().toString(),
            completedB.get().monthlyListId().toString());
  }

  /** One of two accounts locked: not the last, so nothing is stored and there is no reason. */
  @Test
  void oneOfTwoLocked_noRow() throws Exception {
    var books = books("org_fml_one_of_two");
    var a = books.firm().account("Account A", "GENERAL", true);
    var b = books.firm().account("Account B", "GENERAL", null);
    var lockedA = lockMarch(books, a, books.tenant().newClient("fml one a"), "1000.00");
    books.tenant().deposit(b, books.tenant().newClient("fml one b"), "300.00");

    assertCompleted(books, lockedA);
    assertThat(storedCount(books)).isZero();
    var body = allAccounts(books);
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isFalse();
    assertThat((Object) JsonPath.read(body, "$.storedList")).isNull();
    assertThat((Object) JsonPath.read(body, "$.notStoredReason")).isNull();
  }

  /**
   * Both locked, no late entry, totals tied: the second completion stores the firm list — its
   * accounts are the locked lists, its rows the view's rows at that moment, its totals tie and its
   * creditor total is the sum of its rows (HB-9); the audit names the month; the view points at it.
   */
  @Test
  void bothLocked_noLateEntry_isStored() throws Exception {
    var books = books("org_fml_stored");
    var a = books.firm().account("Account A", "GENERAL", true);
    var b = books.firm().account("Account B", "GENERAL", null);
    var log = new ArrayList<ILoggingEvent>();
    var lockedA =
        hookLog(
            log, () -> lockMarch(books, a, books.tenant().newClient("fml stored a"), "1000.00"));
    var lockedB =
        hookLog(log, () -> lockMarch(books, b, books.tenant().newClient("fml stored b"), "400.00"));

    assertThat(log).as("nothing logged: not the last, then stored").isEmpty();
    assertThat(storedCount(books)).isEqualTo(1);
    var id = storedId(books);
    var stored = storedList(books, id, "");
    var view = allAccounts(books);
    var today = books.tenant().today().toString();

    assertThat(JsonPath.<String>read(stored, "$.periodEnd")).isEqualTo(MARCH_END);
    assertThat(JsonPath.<List<String>>read(stored, "$.accounts[*].trustAccountId"))
        .containsExactly(a.toString(), b.toString());
    assertThat(storedAccount(stored, a, "monthlyListId"))
        .isEqualTo(lockedA.monthlyListId().toString());
    assertThat(storedAccount(stored, b, "monthlyListId"))
        .isEqualTo(lockedB.monthlyListId().toString());
    assertThat(storedAccount(stored, a, "lockedOn")).isEqualTo(today);
    assertThat(money(storedAccount(stored, a, "moneySide"))).isEqualByComparingTo("1000.00");
    assertThat(money(storedAccount(stored, b, "creditorTotal"))).isEqualByComparingTo("400.00");
    assertThat(storedAccount(stored, a, "accountName")).isEqualTo("Account A");
    assertThat(storedAccount(stored, a, "accountType")).isEqualTo("GENERAL");
    // the rows are the view's rows (built from the same locked lists)
    assertThat(rowKeys(stored)).isEqualTo(rowKeys(view)).hasSize(4); // 2 clients, 2 Fund lines
    // totals tie; HB-9
    var creditorTotal = money(JsonPath.read(stored, "$.comparison.creditorTotal"));
    assertThat(creditorTotal)
        .isEqualByComparingTo("1400.00")
        .isEqualByComparingTo(sumOf(JsonPath.read(stored, "$.rows.content[*].total")))
        .isEqualByComparingTo(sumOf(JsonPath.read(stored, "$.accounts[*].creditorTotal")));
    assertThat(money(JsonPath.read(stored, "$.comparison.bankTotal")))
        .isEqualByComparingTo("1400.00");
    assertThat(money(JsonPath.read(stored, "$.comparison.difference"))).isEqualByComparingTo("0");
    assertThat(JsonPath.<String>read(stored, "$.comparison.trustCashNote"))
        .isEqualTo(
            "Trust cash, estate money and other trust assets held outside the trust accounts are not"
                + " recorded in Kazi. Add them to this comparison yourself.");
    // no late entry: none stored, no position with them, no sentence (RG-b)
    assertThat(JsonPath.<List<Object>>read(stored, "$.lateEntries")).isEmpty();
    assertThat((Object) JsonPath.read(stored, "$.withLateEntries")).isNull();
    assertThat(JsonPath.<String>read(stored, "$.lockedBy"))
        .isEqualTo(books.firm().ownerId().toString());
    assertThat(JsonPath.<String>read(stored, "$.lockedByName")).isEqualTo("Firm Owner");
    assertThat(JsonPath.<String>read(stored, "$.lockedOn")).isEqualTo(today);
    // audit
    var details =
        jdbc.queryForObject(
            """
            SELECT details::text FROM "%s".audit_events
            WHERE entity_id = ? AND event_type = 'trust_firm_monthly_list.locked'
              AND entity_type = 'trust_firm_monthly_list'
            """
                .formatted(books.firm().schema()),
            String.class,
            id);
    assertThat(details)
        .contains("\"period_end\": \"2026-03-31\"")
        .contains("\"account_count\": 2")
        .contains("\"creditor_total\": \"1400.00\"")
        .contains("\"late_entry_count\": 0");
    // the view points at it, with no reason
    assertThat(JsonPath.<String>read(view, "$.storedList.id")).isEqualTo(id.toString());
    assertThat(JsonPath.<Integer>read(view, "$.storedList.accountCount")).isEqualTo(2);
    assertThat(JsonPath.<String>read(view, "$.storedList.lockedOn")).isEqualTo(today);
    assertThat((Object) JsonPath.read(view, "$.notStoredReason")).isNull();
  }

  /**
   * Built from locked lists, not live: after the row is stored, a deposit dated 15 March on A is
   * shown after the lock on the view; the stored row is unchanged and the view still points at it.
   */
  @Test
  void aLaterBackDatedEntry_changesNothingStored() throws Exception {
    var books = books("org_fml_after");
    var a = books.firm().account("Account A", "GENERAL", true);
    var b = books.firm().account("Account B", "GENERAL", null);
    lockMarch(books, a, books.tenant().newClient("fml after a"), "1000.00");
    lockMarch(books, b, books.tenant().newClient("fml after b"), "400.00");
    var id = storedId(books);
    var before = storedList(books, id, "");

    var late = books.tenant().newClient("fml after late");
    var deposit = books.tenant().deposit(a, late, "250.00", LocalDate.of(2026, 3, 15));

    var after = storedList(books, id, "");
    assertThat(rowKeys(after)).isEqualTo(rowKeys(before));
    assertThat(money(JsonPath.read(after, "$.comparison.creditorTotal")))
        .isEqualByComparingTo("1400.00");
    assertThat(after).doesNotContain(late.id().toString());
    // RG-b: the late entries are those stored with the list, never a later one
    assertThat(JsonPath.<List<Object>>read(after, "$.lateEntries")).isEmpty();
    assertThat(after).doesNotContain(deposit.toString());
    var view = allAccounts(books);
    assertThat(JsonPath.<List<String>>read(view, "$.afterLock[*].transactionId"))
        .containsExactly(deposit.toString());
    assertThat(JsonPath.<String>read(view, "$.storedList.id")).isEqualTo(id.toString());
    assertThat((Object) JsonPath.read(view, "$.notStoredReason")).isNull();
    assertThat(storedCount(books)).isEqualTo(1);
  }

  /**
   * A late entry dated in an earlier month: posted on A after A's March lock and dated 15 February
   * (on or before 31 March, so in A's March after-lock schedule). B's completion succeeds; since
   * RG-b the list is stored with it (R1 480 on both sides with it counted: the timing sentence).
   */
  @Test
  void aLateEntryDatedInAnEarlierMonth_isStoredWithIt() throws Exception {
    var books = books("org_fml_earlier");
    var a = books.firm().account("Account A", "GENERAL", true);
    var b = books.firm().account("Account B", "GENERAL", null);
    lockMarch(books, a, books.tenant().newClient("fml earlier a"), "1000.00");
    var late =
        books
            .tenant()
            .deposit(a, books.tenant().newClient("fml earlier late"), "80.00", FEBRUARY_15);
    var lockedB = lockMarch(books, b, books.tenant().newClient("fml earlier b"), "400.00");

    assertCompleted(books, lockedB);
    assertThat(storedCount(books)).isEqualTo(1);
    var body = allAccounts(books);
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isTrue();
    assertThat(money(JsonPath.read(body, "$.comparison.difference"))).isEqualByComparingTo("0");
    assertThat(JsonPath.<List<String>>read(body, "$.afterLock[*].transactionDate"))
        .containsExactly("2026-02-15");
    assertThat((Object) JsonPath.read(body, "$.notStoredReason")).isNull();
    var stored = storedList(books, storedId(books), "");
    assertThat(JsonPath.<List<String>>read(stored, "$.lateEntries[*].transactionId"))
        .containsExactly(late.toString());
    assertComparison(stored, "$.comparison", "1400.00", "1400.00", "0.00", "0.00");
    assertComparison(stored, "$.withLateEntries.comparison", "1480.00", "1480.00", "0.00", "0.00");
    assertThat(JsonPath.<String>read(stored, "$.withLateEntries.note")).isEqualTo(TIMING);
  }

  /**
   * RG-b display rule, the warning branch: a stored list whose position with its late entries
   * counted is a deficit (money less than the trust creditors) shows the plain shortfall warning,
   * not the timing sentence (rule 54.14.8 tests the accounting records; rule 54.14.10). Each of the
   * product's postings balances, so such a row cannot be produced through the APIs ({@code
   * FirmMonthlyListServiceStoreTest} has the hook storing one); it is written here as the hook
   * would write it, then read through the endpoint.
   */
  @Test
  void aStoredListWhosePositionWithTheLateEntriesIsADeficit_showsTheShortfallWarning()
      throws Exception {
    var books = books("org_fml_deficit");
    var a = books.firm().account("Account A", "GENERAL", true);
    var id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO "%s".trust_firm_monthly_lists (id, period_end, accounts, lines,
            creditor_total, bank_total, investment_account_total, difference, late_entries,
            locked_by, locked_at)
        VALUES (?, DATE '2026-05-31', ?::jsonb, '[]'::jsonb, 1000.00, 950.00, 0.00, 50.00,
                ?::jsonb, ?, now())
        """
            .formatted(books.firm().schema()),
        id,
        """
        [{"trustAccountId":"%s","accountName":"Account A","accountNumberLast4":"4821",
          "accountType":"GENERAL","investmentBasis":null,"monthlyListId":"%s",
          "lockedOn":"2026-06-01","moneySide":950.00,"creditorTotal":1000.00}]
        """
            .formatted(a, UUID.randomUUID()),
        """
        [{"trustAccountId":"%s","periodEnd":"2026-05-31","transactionId":"%s",
          "transactionDate":"2026-05-20","postedAt":"2026-06-02T08:00:00Z","typeLabel":"Deposit",
          "clientName":"Late client","reference":"FML-DEF","cashbookEffect":200.00,
          "ledger":"CLIENT","ledgerEffect":200.00}]
        """
            .formatted(a, UUID.randomUUID()),
        books.firm().ownerId());

    var stored = storedList(books, id, "");
    assertComparison(stored, "$.comparison", "1000.00", "950.00", "0.00", "50.00");
    assertThat(JsonPath.<String>read(stored, "$.lateEntries[0].clientName"))
        .isEqualTo("Late client");
    assertComparison(stored, "$.withLateEntries.comparison", "1200.00", "1150.00", "0.00", "50.00");
    assertThat((Boolean) JsonPath.read(stored, "$.withLateEntries.possibleShortfall")).isTrue();
    assertThat(JsonPath.<String>read(stored, "$.withLateEntries.note")).isEqualTo(SHORTFALL);
  }

  /**
   * RG-b fix round 1 (CodeRabbit, PR #1950): the late entries are read in one snapshot. A and the
   * investment account I3 are locked (A: R1 000 for X, R600 placed in I3 on 2 March), then a late
   * R10 deposit on A dated 15 March; C completes last. While C's hook reads the late entries, a
   * section 86(3) withdrawal of I3's R600 back to A, dated 20 March, commits from another
   * transaction ({@link AfterLockReadSeam}: after the hook's first after-lock read returns). The
   * completion runs at READ COMMITTED and the withdrawal takes no lock the completion holds, so
   * reading each account's late entries in its own statement saw A without the withdrawal and I3
   * with it: only I3's −R600 leg was frozen, and the stored list showed a false R600 deficit with
   * the shortfall warning. Read in one statement, both legs or neither are stored, and the position
   * with the late entries counted ties.
   */
  @Test
  void aTwoLegWithdrawalCommittedDuringTheHooksReads_isFrozenWholeOrNotAtAll() throws Exception {
    var books = books("org_fml_snapshot");
    var tenant = books.tenant();
    var a = books.firm().account("Account A", "GENERAL", true);
    var c = books.firm().account("Account C", "GENERAL", null);
    var i3 = books.firm().account("Investment I3", "INVESTMENT", null);
    var x = tenant.newClient("fml snapshot x");
    tenant.deposit(a, x, "1000.00");
    var placed = tenant.requestPlacement(a, i3, null, "600.00", LocalDate.of(2026, 3, 2));
    tenant.approvePlacement(
        a,
        Expected.cashbookAndInterAccount("-600.00"),
        i3,
        Expected.cashbookAndInterAccount("600.00"),
        placed.depositTransactionId(),
        books.approverId());
    tenant.deposit(c, tenant.newClient("fml snapshot c"), "200.00");
    assertCompleted(books, lockEmptyMarch(books, a));
    assertCompleted(books, lockEmptyMarch(books, i3));
    var late = tenant.deposit(a, x, "10.00", LocalDate.of(2026, 3, 15));

    AfterLockReadSeam.arm(
        () ->
            tenant.withdraw(
                a,
                Expected.cashbookAndInterAccount("600.00"),
                i3,
                Expected.cashbookAndInterAccount("-600.00"),
                placed.id(),
                LocalDate.of(2026, 3, 20)));
    TrustReconciliationResponse cLocked;
    try {
      cLocked = lockEmptyMarch(books, c);
    } finally {
      AfterLockReadSeam.disarm();
    }

    assertThat(AfterLockReadSeam.ran()).as("the withdrawal ran inside C's hook").isTrue();
    assertThat(AfterLockReadSeam.error()).as("the withdrawal committed").isNull();
    assertCompleted(books, cLocked);
    var stored = storedList(books, storedId(books), "");
    assertComparison(stored, "$.comparison", "1200.00", "600.00", "600.00", "0.00");
    // soft, so a torn read shows everything it got wrong
    assertSoftly(
        soft -> {
          // both legs of the withdrawal or neither: the inter-account entries net to nil
          List<Object> interAccount =
              JsonPath.read(stored, "$.lateEntries[?(@.ledger == 'INTER_ACCOUNT')].cashbookEffect");
          soft.assertThat(sumOf(interAccount))
              .as("the withdrawal's legs net to nil")
              .isEqualByComparingTo("0");
          // one statement, read before the withdrawal committed: only the late deposit is frozen
          soft.assertThat(JsonPath.<List<String>>read(stored, "$.lateEntries[*].transactionId"))
              .as("the frozen late entries")
              .containsExactly(late.toString());
          var counted = "$.withLateEntries.comparison";
          soft.assertThat(money(JsonPath.read(stored, counted + ".creditorTotal")))
              .as("counted creditors")
              .isEqualByComparingTo("1210.00");
          soft.assertThat(money(JsonPath.read(stored, counted + ".bankTotal")))
              .as("counted banking")
              .isEqualByComparingTo("610.00");
          soft.assertThat(money(JsonPath.read(stored, counted + ".investmentAccountTotal")))
              .as("counted investment")
              .isEqualByComparingTo("600.00");
          soft.assertThat(money(JsonPath.read(stored, counted + ".difference")))
              .as("counted difference")
              .isEqualByComparingTo("0.00");
          soft.assertThat((Boolean) JsonPath.read(stored, "$.withLateEntries.possibleShortfall"))
              .as("possibleShortfall")
              .isFalse();
          soft.assertThat(JsonPath.<String>read(stored, "$.withLateEntries.note"))
              .as("note")
              .isEqualTo(TIMING);
        });
    // the live schedule (the same one-statement read): the deposit and both legs, A's then I3's
    var body = allAccounts(books);
    assertThat(JsonPath.<List<String>>read(body, "$.afterLock[*].trustAccountId"))
        .containsExactly(a.toString(), a.toString(), i3.toString());
    assertThat(sumOf(JsonPath.read(body, "$.afterLock[*].cashbookEffect")))
        .isEqualByComparingTo("10.00");
  }

  /**
   * #1948 carry-forward with a late entry: C closes on 15 March with a nil cashbook; the bank's
   * R12.50 fee of 31 March is recorded in its closing month's draft, so C is carried into April
   * with its March list as its April list. A's March and April lists lock first; then a deposit on
   * A dated 10 April is recorded (a late entry in A's April list). C's March completion stores
   * March (no late entry: the deposit is after 31 March) and the April list that waited for it —
   * since RG-b with A's late deposit beside it (before RG-b April was never stored).
   */
  @Test
  void aCarriedClosedAccountsClosingLock_storesTheWaitingMonth_withItsLateEntry() throws Exception {
    var books = books("org_fml_carry_late");
    var tenant = books.tenant();
    var a = books.firm().account("Account A", "GENERAL", true, "2026-03-01");
    var c = books.firm().account("Account C", "GENERAL", null, "2026-03-01");
    var x = tenant.newClient("fml carry x");
    tenant.deposit(a, tenant.newClient("fml carry y"), "1000.00", LocalDate.of(2026, 3, 1));
    tenant.deposit(c, x, "500.00", LocalDate.of(2026, 3, 2));
    var xPayment = tenant.requestPayment(c, x, "500.00", LocalDate.of(2026, 3, 10));
    tenant.approve(c, xPayment, books.approverId(), Expected.cashbookAndClient("-500.00"));
    onDay(
        LocalDate.of(2026, 3, 15),
        () -> books.firm().close(c).andExpect(status().isOk()),
        trustAccountService);
    var cStatement =
        tenant.statementDirect(c, LocalDate.of(2026, 3, 1), MARCH_END_DATE, "0.00", "-12.50");
    var feeLine = tenant.addLine(cStatement, 1, MARCH_END_DATE, "-12.50", "FML-CARRY-FEE");
    var cDraft = new TrustReconciliationResponse[1];
    tenant.as(
        books.firm().ownerId(),
        () ->
            cDraft[0] = reconciliationService.createReconciliation(c, MARCH_END_DATE, cStatement));
    mockMvc
        .perform(
            post("/api/bank-statement-lines/" + feeLine + "/record")
                .with(books.firm().owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"classification\":\"BANK_CHARGE\",\"chargeRecoverable\":false,"
                        + "\"chargeVatAmount\":1.63}"))
        .andExpect(status().isCreated());
    lockEmpty(books, a, MARCH_END_DATE);
    lockEmpty(books, a, APRIL_END);
    var late =
        tenant.deposit(a, tenant.newClient("fml carry late"), "250.00", LocalDate.of(2026, 4, 10));
    assertThat(storedIdFor(books, APRIL_END)).as("April waits for C's March list").isNull();

    var cMarch = new TrustReconciliationResponse[1];
    tenant.as(
        books.firm().ownerId(),
        () -> cMarch[0] = reconciliationService.completeReconciliation(cDraft[0].id(), cStatement));
    assertCompleted(books, cMarch[0]);

    var march = storedList(books, storedIdFor(books, MARCH_END_DATE), "");
    assertThat(JsonPath.<List<Object>>read(march, "$.lateEntries")).isEmpty();
    var aprilId = storedIdFor(books, APRIL_END);
    assertThat(aprilId).as("April stored with its late entry").isNotNull();
    var april = storedList(books, aprilId, "");
    assertThat(storedAccount(april, c, "monthlyListId"))
        .isEqualTo(cMarch[0].monthlyListId().toString());
    assertComparison(april, "$.comparison", "987.50", "987.50", "0.00", "0.00");
    assertThat(JsonPath.<List<String>>read(april, "$.lateEntries[*].transactionId"))
        .containsExactly(late.toString());
    assertThat(JsonPath.<String>read(april, "$.lateEntries[0].periodEnd")).isEqualTo("2026-04-30");
    assertComparison(april, "$.withLateEntries.comparison", "1237.50", "1237.50", "0.00", "0.00");
    assertThat(JsonPath.<String>read(april, "$.withLateEntries.note")).isEqualTo(TIMING);
  }

  /**
   * An investment account is in scope like any other: a section 86(3) placement made before both
   * locks (dated 5 March) — the list is stored with I3 in it, the investment account total, and no
   * inter-account row. HB-9 here: the accounts' own creditor totals include their section 86(3)
   * lines (−600 on A, +600 on I3), which net to nil, so they still sum to the creditor total.
   */
  @Test
  void anInvestmentAccount_isInScope_andStored() throws Exception {
    var books = books("org_fml_investment");
    var a = books.firm().account("Account A", "GENERAL", true);
    var i3 = books.firm().account("Investment I3", "INVESTMENT", null);
    var deposit = books.tenant().deposit(a, books.tenant().newClient("fml inv"), "1000.00");
    var placed = books.tenant().requestPlacement(a, i3, null, "600.00", LocalDate.of(2026, 3, 5));
    books
        .tenant()
        .approvePlacement(
            a,
            Expected.cashbookAndInterAccount("-600.00"),
            i3,
            Expected.cashbookAndInterAccount("600.00"),
            placed.depositTransactionId(),
            books.approverId());
    assertCompleted(books, complete(books, draftMarch(books, a, deposit, "1000.00")));
    assertThat(storedCount(books)).as("I3 not locked yet").isZero();
    assertCompleted(books, lockEmptyMarch(books, i3));

    assertThat(storedCount(books)).isEqualTo(1);
    var stored = storedList(books, storedId(books), "");
    assertThat(JsonPath.<List<String>>read(stored, "$.accounts[*].trustAccountId"))
        .containsExactlyInAnyOrder(a.toString(), i3.toString());
    assertThat(storedAccount(stored, i3, "accountType")).isEqualTo("INVESTMENT");
    assertThat(storedAccount(stored, i3, "investmentBasis")).isEqualTo("FIRM_DISCRETION");
    assertThat(money(JsonPath.read(stored, "$.comparison.investmentAccountTotal")))
        .isEqualByComparingTo("600.00");
    assertThat(money(JsonPath.read(stored, "$.comparison.bankTotal")))
        .isEqualByComparingTo("400.00");
    assertThat(JsonPath.<List<String>>read(stored, "$.rows.content[*].kind"))
        .doesNotContain("INTER_ACCOUNT");
    assertThat(money(JsonPath.read(stored, "$.comparison.creditorTotal")))
        .isEqualByComparingTo("1000.00")
        .isEqualByComparingTo(sumOf(JsonPath.read(stored, "$.rows.content[*].total")))
        .isEqualByComparingTo(sumOf(JsonPath.read(stored, "$.accounts[*].creditorTotal")));
  }

  /** An account closed before the month is out of scope: A alone completes the set. */
  @Test
  void anAccountClosedBeforeTheMonth_isOutOfScope() throws Exception {
    var books = books("org_fml_closed");
    var a = books.firm().account("Account A", "GENERAL", true);
    var c = books.firm().account("Account C", "GENERAL", null);
    books.firm().close(c).andExpect(status().isOk());
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET closed_date = ? WHERE id = ?"
            .formatted(books.firm().schema()),
        LocalDate.of(2026, 2, 10),
        c);
    lockMarch(books, a, books.tenant().newClient("fml closed a"), "1000.00");

    assertThat(storedCount(books)).isEqualTo(1);
    var stored = storedList(books, storedId(books), "");
    assertThat(JsonPath.<List<String>>read(stored, "$.accounts[*].trustAccountId"))
        .containsExactly(a.toString());
  }

  /** Immutable: no setter on the entity, and the controller exposes reads only. */
  @Test
  void immutable_noUpdateOrDeletePath() {
    assertThat(TrustFirmMonthlyList.class.getAnnotation(org.hibernate.annotations.Immutable.class))
        .isNotNull();
    assertThat(Arrays.stream(TrustFirmMonthlyList.class.getDeclaredMethods()))
        .noneMatch(m -> Modifier.isPublic(m.getModifiers()) && m.getName().startsWith("set"));
    assertThat(Arrays.stream(TrustFirmMonthlyListController.class.getDeclaredMethods()))
        .noneMatch(
            m ->
                m.isAnnotationPresent(PostMapping.class)
                    || m.isAnnotationPresent(PutMapping.class)
                    || m.isAnnotationPresent(PatchMapping.class)
                    || m.isAnnotationPresent(DeleteMapping.class));
  }

  /**
   * The reads: a bare array newest first; one list with its rows paged (the totals cover every
   * row); an unknown id is 404; the last four only, never the full number (HB-10).
   */
  @Test
  void reads_listNewestFirst_onePaged_unknown404_maskedNumber() throws Exception {
    var books = books("org_fml_reads");
    var a = books.firm().account("Account A", "GENERAL", true);
    lockMarch(books, a, books.tenant().newClient("fml reads"), "1000.00");
    var april = books.tenant().statementDirect(a, APRIL_1, APRIL_END, "1000.00", "1000.00");
    var aprilDone = new TrustReconciliationResponse[1];
    books
        .tenant()
        .as(
            books.firm().ownerId(),
            () -> {
              var draft = reconciliationService.createReconciliation(a, APRIL_END, april);
              aprilDone[0] = reconciliationService.completeReconciliation(draft.id(), april);
            });
    assertCompleted(books, aprilDone[0]);

    var all =
        mockMvc
            .perform(get(LISTS).with(books.firm().owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(JsonPath.<List<String>>read(all, "$[*].periodEnd"))
        .containsExactly("2026-04-30", MARCH_END);
    assertThat(JsonPath.<List<Integer>>read(all, "$[*].accountCount")).containsExactly(1, 1);
    assertThat(JsonPath.<List<String>>read(all, "$[*].lockedByName"))
        .containsExactly("Firm Owner", "Firm Owner");

    var marchId = UUID.fromString(JsonPath.read(all, "$[1].id"));
    var paged = storedList(books, marchId, "?size=1");
    assertThat(JsonPath.<List<Object>>read(paged, "$.rows.content")).hasSize(1);
    assertThat(JsonPath.<Integer>read(paged, "$.rows.page.totalElements")).isEqualTo(2);
    assertThat(JsonPath.<Integer>read(paged, "$.rows.page.size")).isEqualTo(1);
    assertThat(money(JsonPath.read(paged, "$.comparison.creditorTotal")))
        .isEqualByComparingTo("1000.00");
    assertThat(paged).doesNotContain(FULL_NUMBER);
    assertThat(all).doesNotContain(FULL_NUMBER);
    assertThat(storedAccount(paged, a, "accountNumberLast4")).isEqualTo("4821");

    var unknown = UUID.randomUUID();
    mockMvc
        .perform(get(LISTS + "/" + unknown).with(books.firm().owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("TrustFirmMonthlyList not found"))
        .andExpect(jsonPath("$.detail").value("No trustfirmmonthlylist found with id " + unknown));
  }

  /** X1: VIEW_TRUST; a plain member (Carol) has it and reads the lists; the module first. */
  @Test
  void gates() throws Exception {
    var books = books("org_fml_gate");
    var orgId = books.firm().orgId();
    var noTrust =
        TestMemberHelper.syncMember(
            mockMvc, orgId, "user_fml_no_trust", "fml_no_trust@test.com", "No Trust", "member");
    TestMemberHelper.syncMember(
        mockMvc, orgId, "user_fml_member", "fml_member@test.com", "Member", "member");
    giveRoleWithoutTrust(books, noTrust);

    mockMvc.perform(get(LISTS)).andExpect(status().isUnauthorized());
    for (var url : List.of(LISTS, LISTS + "/" + UUID.randomUUID())) {
      mockMvc
          .perform(get(url).with(TestJwtFactory.memberJwt(orgId, "user_fml_no_trust")))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.status").value(403))
          .andExpect(jsonPath("$.title").value("Access denied"))
          .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));
    }
    mockMvc
        .perform(get(LISTS).with(TestJwtFactory.memberJwt(orgId, "user_fml_member")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").isArray());

    var noModule = "org_fml_nomod";
    provisioningService.provisionTenant(noModule, "Firm Monthly List No Module", null);
    TestMemberHelper.syncMember(
        mockMvc, noModule, "user_fml_nomod", "fml_nomod@test.com", "No Module", "owner");
    mockMvc
        .perform(get(LISTS).with(TestJwtFactory.ownerJwt(noModule, "user_fml_nomod")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Module not enabled"))
        .andExpect(jsonPath("$.moduleId").value("trust_accounting"));
  }

  /** HB-11: another firm's stored list is 404, and never appears in this firm's lists. */
  @Test
  void isolation_anotherFirmsListIsNotFound() throws Exception {
    var mine = books("org_fml_iso_one");
    var theirs = books("org_fml_iso_two");
    var a = mine.firm().account("Account A", "GENERAL", true);
    lockMarch(mine, a, mine.tenant().newClient("fml iso mine"), "1000.00");
    var x = theirs.firm().account("Foreign X", "GENERAL", true);
    var theirClient = theirs.tenant().newClient("fml iso theirs");
    lockMarch(theirs, x, theirClient, "999.00");
    var theirId = storedId(theirs);

    mockMvc
        .perform(get(LISTS + "/" + theirId).with(mine.firm().owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.title").value("TrustFirmMonthlyList not found"));
    var all =
        mockMvc
            .perform(get(LISTS).with(mine.firm().owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(JsonPath.<List<String>>read(all, "$[*].id"))
        .containsExactly(storedId(mine).toString());
    assertThat(storedList(mine, storedId(mine), ""))
        .doesNotContain(x.toString())
        .doesNotContain(theirClient.id().toString())
        .doesNotContain(theirClient.name())
        .doesNotContain("Foreign X");
  }

  // --- helpers ------------------------------------------------------------------------------

  private static final LocalDate FEBRUARY_15 = LocalDate.of(2026, 2, 15);
  private static final LocalDate APRIL_1 = LocalDate.of(2026, 4, 1);
  private static final LocalDate APRIL_END = LocalDate.of(2026, 4, 30);

  private Books books(String orgId) throws Exception {
    var firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
    var approverId =
        TestMemberHelper.syncMember(
            mockMvc,
            orgId,
            "user_" + orgId + "_approver",
            orgId + "_approver@test.com",
            "Firm Approver",
            "admin");
    return new Books(
        firm, fixture.tenant(firm.schema(), orgId, firm.ownerId()), UUID.fromString(approverId));
  }

  /** The all-accounts view for March as the owner reads it (200). */
  private String allAccounts(Books books) throws Exception {
    return mockMvc
        .perform(get(ALL_ACCOUNTS + "?periodEnd=" + MARCH_END).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  /** One stored list as the owner reads it (200). */
  private String storedList(Books books, UUID id, String query) throws Exception {
    return mockMvc
        .perform(get(LISTS + "/" + id + query).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  /** The firm's stored March list's id (scoped to the firm's own schema). */
  private UUID storedId(Books books) {
    return jdbc.queryForObject(
        "SELECT id FROM \"%s\".trust_firm_monthly_lists WHERE period_end = ?"
            .formatted(books.firm().schema()),
        UUID.class,
        MARCH_END_DATE);
  }

  /** The stored list's id for {@code monthEnd} in the firm's own schema, or null. */
  private UUID storedIdFor(Books books, LocalDate monthEnd) {
    var ids =
        jdbc.queryForList(
            "SELECT id FROM \"%s\".trust_firm_monthly_lists WHERE period_end = ?"
                .formatted(books.firm().schema()),
            UUID.class,
            monthEnd);
    return ids.isEmpty() ? null : ids.getFirst();
  }

  /** The stored list's audit details (one row). */
  private String auditDetails(Books books, UUID id) {
    return jdbc.queryForObject(
        """
        SELECT details::text FROM "%s".audit_events
        WHERE entity_id = ? AND event_type = 'trust_firm_monthly_list.locked'
        """
            .formatted(books.firm().schema()),
        String.class,
        id);
  }

  /** The comparison at {@code path}: creditors, banking, investment, difference (as numbers). */
  private static void assertComparison(
      String body,
      String path,
      String creditorTotal,
      String bankTotal,
      String investmentAccountTotal,
      String difference) {
    assertThat(money(JsonPath.read(body, path + ".creditorTotal")))
        .as(path + ".creditorTotal")
        .isEqualByComparingTo(creditorTotal);
    assertThat(money(JsonPath.read(body, path + ".bankTotal")))
        .as(path + ".bankTotal")
        .isEqualByComparingTo(bankTotal);
    assertThat(money(JsonPath.read(body, path + ".investmentAccountTotal")))
        .as(path + ".investmentAccountTotal")
        .isEqualByComparingTo(investmentAccountTotal);
    assertThat(money(JsonPath.read(body, path + ".difference")))
        .as(path + ".difference")
        .isEqualByComparingTo(difference);
  }

  /**
   * Locks {@code account}'s list for {@code monthEnd} with an empty statement (every posted row
   * outstanding, so the adjusted bank balance is the cashbook).
   */
  private void lockEmpty(Books books, UUID account, LocalDate monthEnd) {
    var tenant = books.tenant();
    var statement =
        tenant.statementDirect(account, monthEnd.withDayOfMonth(1), monthEnd, "0.00", "0.00");
    var completed = new TrustReconciliationResponse[1];
    tenant.as(
        books.firm().ownerId(),
        () -> {
          var draft = reconciliationService.createReconciliation(account, monthEnd, statement);
          completed[0] = reconciliationService.completeReconciliation(draft.id(), statement);
        });
    assertCompleted(books, completed[0]);
  }

  private int storedCount(Books books) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".trust_firm_monthly_lists WHERE period_end = ?"
            .formatted(books.firm().schema()),
        Integer.class,
        MARCH_END_DATE);
  }

  private int auditCount(Books books) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".audit_events WHERE event_type = ?"
            .formatted(books.firm().schema()),
        Integer.class,
        "trust_firm_monthly_list.locked");
  }

  /** HB-12: the completion went through — COMPLETED in the database, its own list locked. */
  private void assertCompleted(Books books, TrustReconciliationResponse completed) {
    assertThat(completed).isNotNull();
    assertThat(completed.status()).isEqualTo("COMPLETED");
    assertThat(completed.monthlyListId()).isNotNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM \"%s\".trust_reconciliations WHERE id = ?"
                    .formatted(books.firm().schema()),
                String.class,
                completed.id()))
        .isEqualTo("COMPLETED");
  }

  /**
   * Runs {@code action} with the hook's logger at INFO (the test profile logs at ERROR), collecting
   * what the hook logs into {@code into}.
   */
  private static <T> T hookLog(List<ILoggingEvent> into, Supplier<T> action) {
    var logger = (Logger) LoggerFactory.getLogger(FirmMonthlyListService.class);
    var level = logger.getLevel();
    var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    logger.addAppender(appender);
    logger.setLevel(Level.INFO);
    try {
      return action.get();
    } finally {
      logger.setLevel(level);
      logger.detachAppender(appender);
      into.addAll(appender.list);
    }
  }

  private static Object storedAccount(String body, UUID account, String field) {
    List<Object> values =
        JsonPath.read(body, "$.accounts[?(@.trustAccountId == '%s')].%s".formatted(account, field));
    assertThat(values).as("account " + account + " listed").hasSize(1);
    return values.getFirst();
  }

  /** Each row as "kind|name|client|account|accountCount|total" (amounts compared as numbers). */
  private static List<String> rowKeys(String body) {
    List<Map<String, Object>> rows = JsonPath.read(body, "$.rows.content");
    return rows.stream()
        .map(
            r ->
                String.join(
                    "|",
                    String.valueOf(r.get("kind")),
                    String.valueOf(r.get("name")),
                    String.valueOf(r.get("clientId")),
                    String.valueOf(r.get("trustAccountId")),
                    String.valueOf(r.get("accountCount")),
                    money(r.get("total")).stripTrailingZeros().toPlainString()))
        .toList();
  }

  /**
   * A deposit for {@code client} on 1 March, then {@link #draftMarch(Books, UUID, UUID, String)}.
   */
  private TrustReconciliationResponse draftMarch(
      Books books, UUID account, TrustBooksFixture.Client client, String amount) {
    return draftMarch(books, account, books.tenant().deposit(account, client, amount), amount);
  }

  /**
   * A March statement with one line of {@code amount} matched to {@code deposit}, and the
   * reconciliation as at 31 March created and calculated (a draft, not completed).
   */
  private TrustReconciliationResponse draftMarch(
      Books books, UUID account, UUID deposit, String amount) {
    var tenant = books.tenant();
    var owner = books.firm().ownerId();
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        01/03/2026,Deposit received,%s,%s,FML-%s
        """
            .formatted(amount, amount, account.toString().substring(0, 8));
    var file =
        new MockMultipartFile(
            "file", "march.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    var statement = new BankStatementResponse[1];
    tenant.as(owner, () -> statement[0] = reconciliationService.importBankStatement(account, file));
    var lineId = statement[0].lines().getFirst().id();
    // FU-95-2b: as the wizard does, the draft first, then the match on its statement
    var draft = new TrustReconciliationResponse[1];
    tenant.as(
        owner,
        () -> {
          var created =
              reconciliationService.createReconciliation(
                  account, MARCH_END_DATE, statement[0].id());
          reconciliationService.manualMatch(lineId, deposit);
          draft[0] =
              reconciliationService.calculateReconciliation(
                  created.id(), created.bankStatementId());
        });
    return draft[0];
  }

  private TrustReconciliationResponse complete(Books books, TrustReconciliationResponse draft) {
    var completed = new TrustReconciliationResponse[1];
    books
        .tenant()
        .as(
            books.firm().ownerId(),
            () ->
                completed[0] =
                    reconciliationService.completeReconciliation(
                        draft.id(), draft.bankStatementId()));
    return completed[0];
  }

  /**
   * Locks {@code account}'s March list through the product path: a deposit of {@code amount} for
   * {@code client} on 1 March, a March statement with that line, matched, then the reconciliation
   * as at 31 March completed (completion locks the month-end list).
   */
  private TrustReconciliationResponse lockMarch(
      Books books, UUID account, TrustBooksFixture.Client client, String amount) {
    var completed = complete(books, draftMarch(books, account, client, amount));
    assertThat(completed.monthlyListId()).isNotNull();
    return completed;
  }

  /**
   * Locks {@code account}'s March list with no statement work: a March statement with no lines and
   * a zero balance, so every posted cashbook row is outstanding and the adjusted bank balance is
   * the cashbook ({@code TrustAccountCloseGuardIntegrationTest.completedReconciliation}).
   */
  private TrustReconciliationResponse lockEmptyMarch(Books books, UUID account) {
    var tenant = books.tenant();
    var statement =
        tenant.statementDirect(account, LocalDate.of(2026, 3, 1), MARCH_END_DATE, "0.00", "0.00");
    var completed = new TrustReconciliationResponse[1];
    tenant.as(
        books.firm().ownerId(),
        () -> {
          var draft =
              reconciliationService.createReconciliation(account, MARCH_END_DATE, statement);
          completed[0] = reconciliationService.completeReconciliation(draft.id(), statement);
        });
    return completed[0];
  }

  private static BigDecimal money(Object value) {
    return new BigDecimal(String.valueOf(value));
  }

  private static BigDecimal sumOf(List<Object> values) {
    return values.stream()
        .map(FirmMonthlyListLockIntegrationTest::money)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private void giveRoleWithoutTrust(Books books, String memberId) throws Exception {
    var role =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(books.firm().owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"No trust","description":"Test role","capabilities":["VIEW_LEGAL"]}
                        """))
            .andExpect(status().isCreated())
            .andReturn();
    var roleId = JsonPath.<String>read(role.getResponse().getContentAsString(), "$.id");
    mockMvc
        .perform(
            put("/api/members/" + memberId + "/role")
                .with(books.firm().owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}".formatted(roleId)))
        .andExpect(status().isOk());
  }

  // --- the race (TrustMonthlyListIntegrationTest's latch + pg_blocking_pids helper) ----------

  /** Each side's failure (null = succeeded) and whether {@code second} was seen blocked. */
  private record RaceOutcome(Throwable second, boolean secondBlockedOnFirst) {}

  /**
   * Runs {@code first} as the owner in a transaction held open after it returns, starts {@code
   * second} on another thread, waits (bounded) until {@code second} is blocked by {@code first}'s
   * backend or has finished, then commits {@code first}. {@code first} must succeed.
   */
  private RaceOutcome race(Books books, Runnable first, Runnable second) throws Exception {
    var owner = books.firm().ownerId();
    var firstDone = new CountDownLatch(1);
    var releaseFirst = new CountDownLatch(1);
    var firstError = new AtomicReference<Throwable>();
    var secondError = new AtomicReference<Throwable>();
    var secondFinished = new AtomicBoolean(false);
    var firstPid = new AtomicInteger();
    Thread firstThread =
        Thread.ofPlatform()
            .start(
                () -> {
                  try {
                    books
                        .tenant()
                        .as(
                            owner,
                            () ->
                                transactionTemplate.executeWithoutResult(
                                    tx -> {
                                      first.run();
                                      firstPid.set(
                                          ((Number)
                                                  entityManager
                                                      .createNativeQuery("SELECT pg_backend_pid()")
                                                      .getSingleResult())
                                              .intValue());
                                      firstDone.countDown();
                                      await(releaseFirst);
                                    }));
                  } catch (Throwable t) {
                    firstError.set(t);
                    firstDone.countDown();
                  }
                });
    assertThat(firstDone.await(30, TimeUnit.SECONDS)).isTrue();
    assertThat(firstError.get()).as("the first operation").isNull();

    Thread secondThread =
        Thread.ofPlatform()
            .start(
                () -> {
                  try {
                    books.tenant().as(owner, second);
                  } catch (Throwable t) {
                    secondError.set(t);
                  } finally {
                    secondFinished.set(true);
                  }
                });
    boolean blocked;
    try {
      blocked = awaitBlockedByOrFinished(firstPid.get(), secondFinished);
    } finally {
      releaseFirst.countDown();
      join(firstThread);
      join(secondThread);
    }
    assertThat(firstError.get()).as("the first operation's commit").isNull();
    return new RaceOutcome(secondError.get(), blocked);
  }

  /** True once a backend is blocked by {@code holderPid}; false if the waiter finished first. */
  private boolean awaitBlockedByOrFinished(int holderPid, AtomicBoolean waiterFinished) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (System.nanoTime() < deadline) {
      Long blocked =
          jdbc.queryForObject(
              "SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))",
              Long.class,
              holderPid);
      if (blocked != null && blocked > 0) {
        return true;
      }
      if (waiterFinished.get()) {
        return false;
      }
      LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
    }
    throw new AssertionError("the second operation neither blocked nor finished within 30 s");
  }

  private static void join(Thread thread) throws InterruptedException {
    thread.join(30_000);
    assertThat(thread.isAlive()).as("thread finished within 30 s").isFalse();
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  // --- the after-lock read seam (test only; RG-b fix round 1) ------------------------------

  /**
   * Wraps the {@link TrustTransactionRepository} bean in a delegating proxy: after a {@code
   * findPostedAfterLock…} call made inside the firm-list hook ({@code
   * FirmMonthlyListService.lockIfComplete}) returns, the armed action runs once on another thread —
   * its own transaction, committed — and the hook continues when it has finished. Inert unless
   * armed. A nested test configuration (picked up by {@code @SpringBootTest}): no production seam.
   */
  @TestConfiguration
  static class AfterLockReadSeam {

    private static final AtomicReference<Runnable> ARMED = new AtomicReference<>();
    private static final AtomicBoolean RAN = new AtomicBoolean();
    private static final AtomicReference<Throwable> ERROR = new AtomicReference<>();

    static void arm(Runnable action) {
      RAN.set(false);
      ERROR.set(null);
      ARMED.set(action);
    }

    static void disarm() {
      ARMED.set(null);
    }

    static boolean ran() {
      return RAN.get();
    }

    static Throwable error() {
      return ERROR.get();
    }

    @Bean
    static BeanPostProcessor afterLockReadSeamPostProcessor() {
      return new BeanPostProcessor() {
        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
          if (!(bean instanceof TrustTransactionRepository)) {
            return bean;
          }
          return Proxy.newProxyInstance(
              TrustTransactionRepository.class.getClassLoader(),
              ClassUtils.getAllInterfaces(bean),
              (proxy, method, args) -> {
                Object result;
                try {
                  result = method.invoke(bean, args);
                } catch (InvocationTargetException e) {
                  throw e.getCause();
                }
                if (method.getName().startsWith("findPostedAfterLock") && inTheFirmListHook()) {
                  var action = ARMED.getAndSet(null);
                  if (action != null) {
                    runOnAnotherThread(action);
                  }
                }
                return result;
              });
        }
      };
    }

    private static boolean inTheFirmListHook() {
      return StackWalker.getInstance()
          .walk(
              frames ->
                  frames.anyMatch(
                      f ->
                          f.getClassName().equals(FirmMonthlyListService.class.getName())
                              && f.getMethodName().equals("lockIfComplete")));
    }

    private static void runOnAnotherThread(Runnable action) {
      var thread =
          Thread.ofPlatform()
              .start(
                  () -> {
                    try {
                      action.run();
                    } catch (Throwable t) {
                      ERROR.set(t);
                    }
                  });
      try {
        thread.join(30_000);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      if (thread.isAlive()) {
        ERROR.set(new AssertionError("the armed action did not finish within 30 s"));
      }
      RAN.set(true);
    }
  }
}
