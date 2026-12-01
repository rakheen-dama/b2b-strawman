package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.TrustTakeOnPreconditions;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.TrustTakeOnPreconditions.Failure;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.TrustTakeOnPreconditions.Kind;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.TrustTakeOnPreconditions.Messages;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Phase 95 678A (§20.3.1.4, B-1 / D-259): an account's opened date is edited within bounds — not in
 * the future, not after the take-on cutover date, not after the first entry — so a take-on into an
 * account opened "today" no longer needs a new account.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpenedDateEditIntegrationTest {

  private static final String ORG_ID = "org_opened_date_edit";
  private static final String TITLE = "Cannot update trust account";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustTakeOnPreconditions takeOnPreconditions;
  @Autowired private TrustAccountRepository trustAccountRepository;
  @Autowired private JdbcTemplate jdbc;

  private TestTrustFirm firm;
  private TrustBooksFixture.Tenant books;

  @BeforeAll
  void setup() throws Exception {
    firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, ORG_ID);
    books = fixture.tenant(firm.schema(), ORG_ID, firm.ownerId());
  }

  @Test
  void anEarlierDateIsAllowed_andAudited_andAnAbsentDateLeavesItUnchanged() throws Exception {
    var account = books.freshAccount(false);

    edit(account, LocalDate.of(2025, 6, 1))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.openedDate").value("2025-06-01"));
    firm.update(account, "{\"notes\":\"No date\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.openedDate").value("2025-06-01"));

    var audits = updatedAudits(account);
    assertThat(audits).hasSize(2);
    assertThat(audits.getFirst())
        .contains("\"opened_date_from\": \"2026-01-01\"")
        .contains("\"opened_date_to\": \"2025-06-01\"");
    assertThat(audits.getLast()).doesNotContain("opened_date");
  }

  @Test
  void aFutureDateIsRefused_todayIsAllowed() throws Exception {
    var account = books.freshAccount(false);

    assertRefused(
        edit(account, books.today().plusDays(1)), "The opened date can't be in the future.");
    edit(account, books.today())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.openedDate").value(books.today().toString()));
  }

  @Test
  void aDateAfterTheFirstEntryIsRefused_theEntrysOwnDateIsAllowed() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("First entry");
    books.deposit(account, client, "100.00", LocalDate.of(2026, 3, 5));

    assertRefused(
        edit(account, LocalDate.of(2026, 3, 6)),
        "The account has entries from 5 March 2026. The opened date can't be after the first"
            + " entry.");
    edit(account, LocalDate.of(2026, 3, 5))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.openedDate").value("2026-03-05"));
  }

  /** A pending entry is an entry; so is a rejected one (any status, §20.3.1.4). */
  @Test
  void anUnpostedEntryBoundsTheDateToo() throws Exception {
    var approver =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_ode_approver", "ode_approver@test.com", "Ode", "owner"));
    var account = books.freshAccount(false);
    var client = books.newClient("Pending entry");
    books.deposit(account, client, "100.00", LocalDate.of(2026, 3, 20));
    var pending = books.requestPayment(account, client, "10.00", LocalDate.of(2026, 3, 10));

    var refusal =
        "The account has entries from 10 March 2026. The opened date can't be after the first"
            + " entry.";
    assertRefused(edit(account, LocalDate.of(2026, 3, 15)), refusal);
    books.reject(account, pending, approver);
    assertRefused(edit(account, LocalDate.of(2026, 3, 15)), refusal);
  }

  @Test
  void aDateAfterTheTakeOnIsRefused_withTheTakeOnDate() throws Exception {
    var cutover = LocalDate.of(2026, 2, 28);
    var account = books.freshAccount(false);
    books.markTakenOn(account, cutover, books.takeOnBatch(account, cutover));

    assertRefused(
        edit(account, cutover.plusDays(1)),
        "The account was taken on at 28 February 2026. The opened date can't be after the take-on"
            + " date.");
    edit(account, cutover).andExpect(status().isOk());

    // Its first entries are the opening rows at the cutover date: the take-on message still shows
    var withRows = books.freshAccount(false);
    var batch = books.takeOnBatch(withRows, cutover);
    var client = books.newClient("Taken on");
    books.postOpening(
        books.authority(batch, cutover),
        TrustBooksFixture.OpeningRow.client(withRows, "TAKEON_CLIENT", "300.00", client, null));
    books.markTakenOn(withRows, cutover, batch);
    assertRefused(
        edit(withRows, cutover.plusDays(1)),
        "The account was taken on at 28 February 2026. The opened date can't be after the take-on"
            + " date.");
  }

  /**
   * B-1: an account opened after the cutover date fails the take-on; with the date moved it passes.
   */
  @Test
  void aTakeOnIntoTheAccountPasses_onceTheOpenedDateIsMovedBeforeTheCutover() throws Exception {
    var cutover = LocalDate.of(2025, 12, 31);
    var account = books.freshAccount(false); // opened 1 January 2026
    var batch = books.takeOnBatch(account, cutover);
    assertThat(firstTakeOnFailure(account, cutover, batch))
        .get()
        .extracting(Failure::code)
        .isEqualTo(Messages.ACCOUNT_OPENED_AFTER_CUTOVER);

    edit(account, cutover).andExpect(status().isOk());

    assertThat(firstTakeOnFailure(account, cutover, batch)).isEmpty();
  }

  @Test
  void aClosedAccountIsNotEdited() throws Exception {
    var account = books.freshAccount(false);
    firm.close(account).andExpect(status().isOk());

    assertRefused(
        edit(account, LocalDate.of(2025, 1, 1)), "Account is closed and cannot be modified");
  }

  // --- helpers ---

  private ResultActions edit(UUID account, LocalDate openedDate) throws Exception {
    return firm.update(account, "{\"openedDate\":\"" + openedDate + "\"}");
  }

  private static void assertRefused(ResultActions result, String detail) throws Exception {
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value(TITLE))
        .andExpect(jsonPath("$.detail").value(detail));
  }

  private Optional<Failure> firstTakeOnFailure(UUID account, LocalDate cutover, UUID batch) {
    return books.read(
        () ->
            takeOnPreconditions.firstFailure(
                trustAccountRepository.findById(account).orElseThrow(),
                cutover,
                Kind.BANKING,
                batch));
  }

  private List<String> updatedAudits(UUID account) {
    return jdbc.queryForList(
        ("SELECT details::text FROM \"%s\".audit_events"
                + " WHERE event_type = 'trust_account.updated' AND entity_id = ?"
                + " ORDER BY occurred_at")
            .formatted(firm.schema()),
        String.class,
        account);
  }
}
