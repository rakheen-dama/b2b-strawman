package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.b2mash.b2b.b2bstrawman.dashboard.dto.TrustBalanceTrendPoint;
import io.b2mash.b2b.b2bstrawman.dashboard.dto.TrustBalanceTrendResponse;
import io.b2mash.b2b.b2bstrawman.dashboard.dto.TrustPositionResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.CreditorLine;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorRow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListLateEntry;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FlagSubject;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.IntegrityFlag;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustBooksService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustIntegrityService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.creditor.TrustInterestMemoService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.creditor.UnidentifiedDepositService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.dto.MatterTrustBalanceResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustBalancesService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.StatementLinePostingService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.dto.PendingApprovalResponse;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * ADR-365 wire-shape pin for the trust transaction screens (Phase 92 646E — WIRE-PIN starts here).
 * Snapshots, under {@code records}, the record components — name and generic type, in declaration
 * order — of the response records the frontend mirrors in {@code lib/types/trust.ts}, and, under
 * {@code enums}, the constants (declaration order) of every enum a pinned record component carries;
 * then compares the JSON byte-for-byte to {@code src/test/resources/wire/trust-contract.json}. The
 * frontend twin {@code frontend/__tests__/trust-wire-shapes.test.ts} imports the same JSON and
 * asserts each TS literal's key list and each TS string union's members against it. Later Phase 92
 * slices add their new or changed trust DTOs to {@link #PINNED}; 646D adds the dashboard trust
 * position and the total-balance response (both carry the creditor breakdown); 647A the bank
 * statement, its line and the record-from-statement response; 647B the unidentified deposit; 647D
 * the two requests that resolve it (allocate, pay to the Fund); 648C the trust account response
 * (investment basis and derived section) and the create request; 648A the investment response
 * (investment account, matter, balance; nullable client) and its place and withdraw requests; 648E
 * the client-ledger card (general balance, invested balance, placement and return totals); 648B the
 * section 86(4) interest entry, its record request, the record-from-statement request (investment,
 * gross, Fund share, presentation) and the investment response's interest totals (gross, Fund
 * share, net — replacing {@code interestEarned}); 649C the integrity report (one account and the
 * firm, its flags and their subjects, the position and bank terms it carries), the dashboard
 * position's integrity summary, and the reconciliation's integrity flags; 650A the monthly
 * trust-creditor list (summary, one list with its creditor lines and the entries made after the
 * lock) and the reconciliation's {@code monthlyListId}; 650B the at-source memo record and its save
 * request; 652C the body of calculate and complete (the statement the wizard reviewed); 679A the
 * dashboard account refs; 680A the pending approval and its account; 681A the client's balances per
 * account and the matter balance with its account rows; 683A the firm-wide trust creditor list (its
 * accounts, the comparison, the creditor rows and the entries made after a lock); 683B the stored
 * firm-wide list (its accounts and summary) and the all-accounts view's stored-list ref and
 * not-stored reason; RG-b the late entries stored with the list and the position with them counted.
 *
 * <p>The actual is always written to {@code target/wire/trust-contract.actual.json}. Regenerate
 * ONLY deliberately with {@code -Dtrust.contract.update=true}; the PR that does so must say why in
 * its body and update the frontend literal.
 */
class TrustWireContractTest {

  static final List<Class<?>> PINNED =
      List.of(
          TrustTransactionService.TrustTransactionResponse.class,
          TrustTransactionService.TrustTransactionTypeResponse.class,
          TrustReconciliationService.TrustReconciliationResponse.class,
          TrustReconciliationService.CreditorBreakdown.class,
          TrustPositionResponse.class,
          ClientLedgerService.TotalBalanceResponse.class,
          // 647A: the statement GET's lines gain classification + created ids; record response
          TrustReconciliationService.BankStatementResponse.class,
          TrustReconciliationService.BankStatementLineResponse.class,
          StatementLinePostingService.RecordFromLineResponse.class,
          // 647B: one unidentified deposit (GET /api/trust-accounts/{id}/unidentified-deposits)
          UnidentifiedDepositService.UnidentifiedDepositResponse.class,
          // 647D: the two resolution requests the frontend sends (allocate / pay to the Fund)
          UnidentifiedDepositService.AllocateRequest.class,
          UnidentifiedDepositService.PayToFundRequest.class,
          // 648C: the account response (investmentBasis + derived section) and the create request
          TrustAccountService.TrustAccountResponse.class,
          TrustAccountService.CreateTrustAccountRequest.class,
          // FU-95-7 (XC-2): the full number, read only by the Settings edit dialog (MANAGE_TRUST);
          // the account response loses accountNumber, the investment response carries last four
          TrustAccountService.TrustAccountNumberResponse.class,
          // 648A: an investment held in an investment account, and its place / withdraw requests
          TrustInvestmentService.TrustInvestmentResponse.class,
          TrustInvestmentService.PlaceInvestmentRequest.class,
          TrustInvestmentService.WithdrawInvestmentRequest.class,
          // 648E: the client-ledger card (general, invested, placement totals)
          ClientLedgerService.ClientLedgerCardResponse.class,
          // 648B: section 86(4) interest entries and the record-from-statement request
          TrustInvestmentService.RecordInvestmentInterestRequest.class,
          TrustInvestmentService.InvestmentInterestResponse.class,
          StatementLinePostingService.RecordFromLineRequest.class,
          // 649C: the integrity check (§16.3.9) and the dashboard's integrity summary (D-3)
          TrustIntegrityService.TrustIntegrityReport.class,
          TrustIntegrityService.FirmIntegrityReport.class,
          IntegrityFlag.class,
          FlagSubject.class,
          TrustBooksService.TrustPosition.class,
          TrustBooksService.BankPosition.class,
          TrustPositionResponse.IntegritySummary.class,
          TrustPositionResponse.FlagCount.class,
          // 650A: the Rule 54.15 monthly list (summary, one list, its lines and the entries made
          // after the lock); the reconciliation gains monthlyListId
          TrustMonthlyListService.MonthlyListSummary.class,
          TrustMonthlyListService.MonthlyListResponse.class,
          TrustMonthlyListService.AdjustmentsSinceLock.class,
          TrustMonthlyListService.AdjustmentEntry.class,
          CreditorLine.class,
          CreditorLine.MatterBalance.class,
          // 650B: the at-source memo record (GET/PUT …/interest-memos) and its save request
          TrustInterestMemoService.InterestMemoResponse.class,
          TrustInterestMemoService.SaveInterestMemoRequest.class,
          // 652C: the body of calculate and complete — the statement the wizard reviewed
          TrustReconciliationService.ExpectedStatementRequest.class,
          // 657D: the trust trend over a cutover (takenOnAt); BankStatementResponse gains warnings
          TrustBalanceTrendResponse.class,
          TrustBalanceTrendPoint.class,
          // 678A: the account edit and make-primary requests; the close check and its blockers
          // (also the 409 CLOSE_BLOCKED body's "blockers")
          TrustAccountService.UpdateTrustAccountRequest.class,
          TrustAccountService.MakePrimaryRequest.class,
          TrustAccountCloseGuard.CloseCheck.class,
          TrustAccountCloseGuard.CloseBlocker.class,
          TrustAccountCloseGuard.CloseSuccessor.class,
          TrustAccountCloseGuard.ClosePromotion.class,
          // 679A: the dashboard's account refs (type, status, last four, default)
          TrustPositionResponse.TrustAccountRef.class,
          // 680A: one transaction awaiting approval and the account it is on
          PendingApprovalResponse.class,
          PendingApprovalResponse.PendingApprovalAccount.class,
          // 681A: the client's balances per account, and the matter balance's account rows
          ClientTrustBalancesService.ClientTrustBalances.class,
          ClientTrustBalancesService.AccountBalance.class,
          MatterTrustBalanceResponse.class,
          MatterTrustBalanceResponse.MatterAccountBalance.class,
          // 683A: "Trust creditors, all accounts" — the firm-wide list for a month end
          FirmCreditorListResponse.class,
          FirmCreditorListResponse.FirmCreditorAccount.class,
          FirmCreditorListResponse.FirmCreditorComparison.class,
          FirmCreditorRow.class,
          FirmCreditorListResponse.FirmCreditorAfterLockEntry.class,
          // 683B: the stored firm-wide monthly list; FirmCreditorListResponse + 2
          FirmMonthlyListResponse.class,
          FirmMonthlyListResponse.FirmMonthlyListSummary.class,
          FirmMonthlyListAccount.class,
          // RG-b: the late entries stored with it and the position with them counted
          FirmMonthlyListLateEntry.class,
          FirmMonthlyListResponse.LateEntriesPosition.class);

  private static final String UPDATE_FLAG = "trust.contract.update";
  private static final Path SNAPSHOT = Path.of("src/test/resources/wire/trust-contract.json");
  private static final Path ACTUAL = Path.of("target/wire/trust-contract.actual.json");

  private static final JsonMapper CANONICAL =
      JsonMapper.builder()
          .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
          .enable(SerializationFeature.INDENT_OUTPUT)
          .build();

  @Test
  void pinnedRecordShapesMatchCommittedSnapshot() throws IOException {
    Map<String, Object> contract = new TreeMap<>();
    contract.put("records", recordShapes());
    contract.put("enums", enumConstants());
    String actual = normalise(CANONICAL.writeValueAsString(contract));
    Files.createDirectories(ACTUAL.getParent());
    Files.writeString(ACTUAL, actual, StandardCharsets.UTF_8);

    if (Boolean.getBoolean(UPDATE_FLAG)) {
      Files.createDirectories(SNAPSHOT.getParent());
      Files.writeString(SNAPSHOT, actual, StandardCharsets.UTF_8);
      System.out.println(
          "[TrustWireContractTest] -D"
              + UPDATE_FLAG
              + "=true: rewrote "
              + SNAPSHOT
              + " — the PR body must justify the change (ADR-365)");
      return;
    }

    assertThat(SNAPSHOT)
        .as("missing %s — generate with -D%s=true (ADR-365)", SNAPSHOT, UPDATE_FLAG)
        .exists();
    String expected = normalise(Files.readString(SNAPSHOT, StandardCharsets.UTF_8));
    if (!expected.equals(actual)) {
      fail(
          String.format(
              "ADR-365: a pinned trust wire record changed shape (the frontend mirrors it in"
                  + " lib/types/trust.ts).%n"
                  + "Inspect: diff -u %s %s%n"
                  + "If intended, rerun with -D%s=true, update"
                  + " frontend/__tests__/trust-wire-shapes.test.ts and the TS"
                  + " type, and justify the change in the PR body.%n%s",
              SNAPSHOT, ACTUAL, UPDATE_FLAG, diff(expected, actual)));
    }
  }

  /** {@code SimpleName -> [{name, type}, ...]} in declaration order; keys sorted (TreeMap). */
  private static Map<String, List<Map<String, String>>> recordShapes() {
    Map<String, List<Map<String, String>>> shapes = new TreeMap<>();
    for (Class<?> c : PINNED) {
      assertThat(c.isRecord()).as("%s must stay a record (ADR-365)", c.getName()).isTrue();
      List<Map<String, String>> components = new ArrayList<>();
      for (RecordComponent rc : c.getRecordComponents()) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("name", rc.getName());
        m.put("type", rc.getGenericType().getTypeName());
        components.add(m);
      }
      assertThat(shapes.put(c.getSimpleName(), components))
          .as("duplicate simple name %s in PINNED", c.getSimpleName())
          .isNull();
    }
    return shapes;
  }

  /**
   * {@code Name -> [CONSTANT, ...]} in declaration order, for every enum-typed component of a
   * pinned record; a nested enum is keyed {@code Outer.Inner} (e.g. {@code
   * TrustTransactionType.Reversal}).
   */
  private static Map<String, List<String>> enumConstants() {
    Map<String, List<String>> enums = new TreeMap<>();
    for (Class<?> c : PINNED) {
      for (RecordComponent rc : c.getRecordComponents()) {
        Class<?> type = rc.getType();
        if (!type.isEnum()) {
          continue;
        }
        List<String> constants =
            Arrays.stream(type.getEnumConstants()).map(e -> ((Enum<?>) e).name()).toList();
        enums.put(type.getCanonicalName().substring(type.getPackageName().length() + 1), constants);
      }
    }
    return enums;
  }

  private static String normalise(String s) {
    return s.replace("\r\n", "\n").stripTrailing() + "\n";
  }

  /** Positional line diff of the first 40 differing lines (copied from McpToolContractTest). */
  private static String diff(String expected, String actual) {
    List<String> e = expected.lines().toList();
    List<String> a = actual.lines().toList();
    StringBuilder sb = new StringBuilder();
    int shown = 0;
    for (int i = 0; i < Math.max(e.size(), a.size()) && shown < 40; i++) {
      String el = i < e.size() ? e.get(i) : null;
      String al = i < a.size() ? a.get(i) : null;
      if (Objects.equals(el, al)) {
        continue;
      }
      sb.append("@@ line ").append(i + 1).append('\n');
      if (el != null) {
        sb.append("- ").append(el).append('\n');
      }
      if (al != null) {
        sb.append("+ ").append(al).append('\n');
      }
      shown++;
    }
    return sb.toString();
  }
}
