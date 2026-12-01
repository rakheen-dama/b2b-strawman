package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.TrustInvestmentResponse;
import java.time.LocalDate;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * {@code GET /api/trust-investments} (Phase 95 679A, §20.3.3): the firm's investments across every
 * funding account, in one fixed order, paged, filtered, gated like the per-account list. Each case
 * has a firm of its own, so its rows are all there are.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FirmInvestmentsIntegrationTest {

  private static final String URL = "/api/trust-investments";
  private static final LocalDate MARCH_1 = LocalDate.of(2026, 3, 1);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;

  /** One firm's two funding accounts and its two investment accounts; money enough to place. */
  private record Books(
      TestTrustFirm firm,
      TrustBooksFixture.Tenant tenant,
      UUID a,
      UUID b,
      UUID firmDiscretion,
      UUID clientInstruction,
      TrustBooksFixture.Client client) {}

  @Test
  void investmentsOfEveryFundingAccount_areOneList_newestDepositFirst() throws Exception {
    var books = books("org_firm_inv_order");
    var first = place(books, books.a(), "100.00", MARCH_1);
    var second = place(books, books.b(), "200.00", MARCH_1.plusDays(4));
    var third = placeForClient(books, books.a(), "50.00", MARCH_1.plusDays(9)).id();

    mockMvc
        .perform(get(URL).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains(third.toString(), second.toString(), first.toString())))
        .andExpect(jsonPath("$.content[0].trustAccountId").value(books.a().toString()))
        .andExpect(
            jsonPath("$.content[0].investmentAccountId")
                .value(books.clientInstruction().toString()))
        .andExpect(jsonPath("$.content[0].clientId").value(books.client().id().toString()))
        .andExpect(jsonPath("$.content[0].clientName").value(books.client().name()))
        .andExpect(jsonPath("$.content[1].trustAccountId").value(books.b().toString()))
        .andExpect(
            jsonPath("$.content[1].investmentAccountId").value(books.firmDiscretion().toString()))
        .andExpect(jsonPath("$.content[1].clientName").value(nullValue()))
        .andExpect(jsonPath("$.page.totalElements").value(3));

    // The per-account list still holds its own rows only
    assertThat(ids(books, "/api/trust-accounts/" + books.a() + "/investments"))
        .containsExactly(third.toString(), first.toString());
    assertThat(ids(books, "/api/trust-accounts/" + books.b() + "/investments"))
        .containsExactly(second.toString());
    books.tenant().assertFirmBalanced();
  }

  @Test
  void theOrderIsTotal_depositDateThenId_acrossPages_andAClientSortIsIgnored() throws Exception {
    var books = books("org_firm_inv_pages");
    var sameDay = new ArrayList<UUID>();
    for (int i = 0; i < 3; i++) {
      sameDay.add(place(books, i % 2 == 0 ? books.a() : books.b(), "10.00", MARCH_1));
    }
    var later = place(books, books.b(), "10.00", MARCH_1.plusDays(3));
    var latest = place(books, books.a(), "20.00", MARCH_1.plusDays(5));
    // PostgreSQL orders uuids bytewise: the order of their lowercase text (not UUID.compareTo)
    var expected = new ArrayList<String>();
    expected.add(latest.toString());
    expected.add(later.toString());
    sameDay.stream().map(UUID::toString).sorted().forEach(expected::add);

    var listed = new ArrayList<String>();
    for (int page = 0; page < 3; page++) {
      listed.addAll(ids(books, URL + "?page=" + page + "&size=2"));
    }
    assertThat(listed).containsExactlyElementsOf(expected);
    mockMvc
        .perform(get(URL + "?page=2&size=2").with(books.firm().owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.number").value(2))
        .andExpect(jsonPath("$.page.size").value(2))
        .andExpect(jsonPath("$.page.totalPages").value(3))
        .andExpect(jsonPath("$.page.totalElements").value(5));

    // A client sort neither breaks the order nor fails
    assertThat(ids(books, URL + "?sort=principal,asc")).containsExactlyElementsOf(expected);
    assertThat(ids(books, URL + "?sort=nonsense,desc")).containsExactlyElementsOf(expected);
    books.tenant().assertFirmBalanced();
  }

  @Test
  void filtersByBasisAndStatus() throws Exception {
    var books = books("org_firm_inv_filters");
    var firmWide = place(books, books.a(), "100.00", MARCH_1).toString();
    var clients = placeForClient(books, books.b(), "50.00", MARCH_1.plusDays(1)).id().toString();
    var rejected = placeForClient(books, books.a(), "25.00", MARCH_1.plusDays(2));
    var rejecter =
        TestMemberHelper.syncMember(
            mockMvc,
            books.firm().orgId(),
            "user_firm_inv_rejecter",
            "firm_inv_rejecter@test.com",
            "Rejecter",
            "admin");
    books.tenant().reject(books.a(), rejected.depositTransactionId(), UUID.fromString(rejecter));
    var cancelled = rejected.id().toString();

    assertThat(ids(books, URL)).containsExactly(cancelled, clients, firmWide);
    assertThat(ids(books, URL + "?basis=CLIENT_INSTRUCTION")).containsExactly(cancelled, clients);
    assertThat(ids(books, URL + "?basis=FIRM_DISCRETION")).containsExactly(firmWide);
    assertThat(ids(books, URL + "?status=ACTIVE")).containsExactly(clients, firmWide);
    assertThat(ids(books, URL + "?status=CANCELLED")).containsExactly(cancelled);
    assertThat(ids(books, URL + "?status=ACTIVE&basis=CLIENT_INSTRUCTION"))
        .containsExactly(clients);
    assertThat(ids(books, URL + "?status=NO_SUCH_STATUS")).isEmpty();
    mockMvc
        .perform(get(URL + "?basis=NO_SUCH_BASIS").with(books.firm().owner()))
        .andExpect(status().isBadRequest());
    books.tenant().assertFirmBalanced();
  }

  /** HB-11: one tenant's investments never appear in another's list. */
  @Test
  void anotherFirmsInvestments_areNeverListed() throws Exception {
    var ours = books("org_firm_inv_iso_a");
    var theirs = books("org_firm_inv_iso_b");
    var mine = place(ours, ours.a(), "10.00", MARCH_1);
    var other = place(theirs, theirs.a(), "10.00", MARCH_1);

    assertThat(ids(ours, URL)).containsExactly(mine.toString());
    assertThat(ids(theirs, URL)).containsExactly(other.toString());
  }

  @Test
  void moduleOff_is403() throws Exception {
    var orgId = "org_firm_inv_nomod";
    provisioningService.provisionTenant(orgId, "Firm Investments No Module", null);
    TestMemberHelper.syncMember(
        mockMvc, orgId, "user_firm_inv_nomod", "firm_inv_nomod@test.com", "No Module", "owner");
    mockMvc
        .perform(get(URL).with(TestJwtFactory.ownerJwt(orgId, "user_firm_inv_nomod")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Module not enabled"))
        .andExpect(jsonPath("$.moduleId").value("trust_accounting"));
  }

  @Test
  void withoutViewTrust_is403_andASystemMemberReads() throws Exception {
    var firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, "org_firm_inv_gate");
    var noTrust =
        TestMemberHelper.syncMember(
            mockMvc,
            firm.orgId(),
            "user_firm_inv_no_trust",
            "firm_inv_no_trust@test.com",
            "No Trust",
            "member");
    TestMemberHelper.syncMember(
        mockMvc,
        firm.orgId(),
        "user_firm_inv_member",
        "firm_inv_member@test.com",
        "Member",
        "member");
    var role =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(firm.owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"No trust","description":"Test role","capabilities":["VIEW_LEGAL"]}
                        """))
            .andExpect(status().isCreated())
            .andReturn();
    mockMvc
        .perform(
            put("/api/members/" + noTrust + "/role")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}"
                        .formatted(
                            JsonPath.<String>read(
                                role.getResponse().getContentAsString(), "$.id"))))
        .andExpect(status().isOk());

    mockMvc
        .perform(get(URL).with(TestJwtFactory.memberJwt(firm.orgId(), "user_firm_inv_no_trust")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));
    mockMvc
        .perform(get(URL).with(TestJwtFactory.memberJwt(firm.orgId(), "user_firm_inv_member")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(0));
  }

  // --- helpers ---

  private Books books(String orgId) throws Exception {
    var firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
    var tenant = fixture.tenant(firm.schema(), firm.orgId(), firm.ownerId());
    var a = tenant.freshAccount(false);
    var b = tenant.freshAccount(false);
    var client = tenant.newClient("firm investments");
    tenant.deposit(a, client, "10000.00"); // dated 2026-03-01
    tenant.deposit(b, client, "10000.00");
    return new Books(
        firm,
        tenant,
        a,
        b,
        tenant.freshInvestmentAccount(InvestmentBasis.FIRM_DISCRETION),
        tenant.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION),
        client);
  }

  /** A section 86(3) placement awaiting approval (nothing moves; the row is listed). */
  private UUID place(Books books, UUID funding, String amount, LocalDate date) {
    return books
        .tenant()
        .requestPlacement(funding, books.firmDiscretion(), null, amount, date)
        .id();
  }

  /** A section 86(4) placement awaiting approval. */
  private TrustInvestmentResponse placeForClient(
      Books books, UUID funding, String amount, LocalDate date) {
    return books
        .tenant()
        .requestPlacement(funding, books.clientInstruction(), books.client(), amount, date);
  }

  private List<String> ids(Books books, String url) throws Exception {
    return JsonPath.read(
        mockMvc
            .perform(get(url).with(books.firm().owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(),
        "$.content[*].id");
  }
}
