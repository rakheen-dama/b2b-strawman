package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Phase 95 678A (HB-11): another firm's trust account id is 404 on every account-management
 * endpoint, never listed, and unchanged by the attempt. Two firms, each with a primary of its own
 * ({@code uq_trust_accounts_one_primary} is per tenant schema).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustAccountIsolationIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private JdbcTemplate jdbc;

  private TestTrustFirm firmA;
  private TestTrustFirm firmB;
  private UUID bPrimary;
  private UUID bSecond;
  private UUID aSecond;

  @BeforeAll
  void setup() throws Exception {
    firmA = TestTrustFirm.provision(mockMvc, provisioningService, fixture, "org_tai_a");
    firmB = TestTrustFirm.provision(mockMvc, provisioningService, fixture, "org_tai_b");
    firmA.account("A primary", "GENERAL", null);
    aSecond = firmA.account("A second", "GENERAL", null);
    bPrimary = firmB.account("B primary", "GENERAL", null);
    bSecond = firmB.account("B second", "GENERAL", null);
  }

  @Test
  void theList_holdsOnlyTheFirmsOwnAccounts() throws Exception {
    firmA
        .list(true)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].accountName").value(contains("A primary", "A second")));
    firmB
        .list(true)
        .andExpect(jsonPath("$[*].accountName").value(contains("B primary", "B second")));
  }

  @Test
  void anotherFirmsAccount_isNotFound_onEveryEndpoint() throws Exception {
    var path = "/api/trust-accounts/" + bSecond;
    assertNotFound(get(path));
    assertNotFound(get(path + "/close-check"));
    assertNotFound(post(path + "/close"));
    assertNotFound(
        post(path + "/make-primary").contentType(MediaType.APPLICATION_JSON).content("{}"));
    assertNotFound(
        put(path)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"openedDate\":\"2025-01-01\"}"));

    assertThat(
            jdbc.queryForMap(
                "SELECT status, is_primary, opened_date::text AS opened FROM"
                    + " \"%s\".trust_accounts WHERE id = ?".formatted(firmB.schema()),
                bSecond))
        .containsEntry("status", "ACTIVE")
        .containsEntry("is_primary", false)
        .containsEntry("opened", "2026-01-01");
  }

  /** The stale-page check cannot be satisfied by another firm's primary either. */
  @Test
  void anotherFirmsPrimary_isNotTheExpectedPrimary() throws Exception {
    firmA
        .makePrimary(aSecond, bPrimary)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.status").value(409))
        .andExpect(jsonPath("$.code").value("PRIMARY_CHANGED"))
        .andExpect(jsonPath("$.title").value("The primary account has changed"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "Someone else changed the primary trust account. Reload to see the current"
                        + " primary."));
  }

  private void assertNotFound(MockHttpServletRequestBuilder request) throws Exception {
    mockMvc
        .perform(request.with(firmA.owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("TrustAccount not found"))
        .andExpect(jsonPath("$.detail").value("No trustaccount found with id " + bSecond));
  }
}
