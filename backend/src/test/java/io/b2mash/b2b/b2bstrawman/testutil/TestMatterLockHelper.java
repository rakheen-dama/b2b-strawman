package io.b2mash.b2b.b2bstrawman.testutil;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Locks and unlocks a matter over HTTP for the closed-matter guard tests (founder ruling
 * 2026-11-29: closing a matter locks new work and billing until it is reopened). {@code "CLOSED"}
 * goes through the matter-closure flow with an override (the {@code matter_closure} module must be
 * enabled); {@code "ARCHIVED"} through the archive endpoint.
 */
public final class TestMatterLockHelper {

  private static final String OVERRIDE_JUSTIFICATION =
      "Senior partner approved closing with open items for this test.";

  private TestMatterLockHelper() {}

  /**
   * Replaces the tenant's enabled modules (vertical modules such as {@code matter_closure} are not
   * accepted by the settings endpoint, so this writes the settings row directly).
   */
  public static void enableModules(
      String tenantSchema,
      TransactionTemplate transactionTemplate,
      OrgSettingsService orgSettingsService,
      OrgSettingsRepository orgSettingsRepository,
      String... moduleIds) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx ->
                        TestModuleHelper.enableModulesInTenant(
                            orgSettingsService, orgSettingsRepository, moduleIds)));
  }

  /** Closes ({@code "CLOSED"}) or archives ({@code "ARCHIVED"}) the matter. */
  public static void lock(MockMvc mockMvc, RequestPostProcessor jwt, UUID matterId, String lock)
      throws Exception {
    if ("CLOSED".equals(lock)) {
      mockMvc
          .perform(
              post("/api/matters/" + matterId + "/closure/close")
                  .with(jwt)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      """
                      {"reason":"CONCLUDED","notes":"Work done.","generateClosureLetter":false,
                       "override":true,"overrideJustification":"%s"}
                      """
                          .formatted(OVERRIDE_JUSTIFICATION)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("CLOSED"));
    } else if ("ARCHIVED".equals(lock)) {
      mockMvc
          .perform(patch("/api/matters/" + matterId + "/archive").with(jwt))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("ARCHIVED"));
    } else {
      throw new IllegalArgumentException("lock must be CLOSED or ARCHIVED: " + lock);
    }
  }

  /** Reopens a CLOSED matter (closure reopen) or restores an ARCHIVED one (generic reopen). */
  public static void unlock(MockMvc mockMvc, RequestPostProcessor jwt, UUID matterId, String lock)
      throws Exception {
    if ("CLOSED".equals(lock)) {
      mockMvc
          .perform(
              post("/api/matters/" + matterId + "/closure/reopen")
                  .with(jwt)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"notes\":\"Client instructed us again on the matter.\"}"))
          .andExpect(status().isOk());
    } else {
      mockMvc
          .perform(patch("/api/matters/" + matterId + "/reopen").with(jwt))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("ACTIVE"));
    }
  }

  /** Completes an ACTIVE matter (COMPLETED stays open for work). */
  public static void complete(MockMvc mockMvc, RequestPostProcessor jwt, UUID matterId)
      throws Exception {
    mockMvc
        .perform(
            patch("/api/matters/" + matterId + "/complete")
                .with(jwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"acknowledgeUnbilledTime\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));
  }

  /** Creates a client over HTTP and takes it to ACTIVE (onboarding checklist completed). */
  public static String createActiveClient(
      MockMvc mockMvc, JwtRequestPostProcessor jwt, String name, String email) throws Exception {
    String clientId = TestEntityHelper.createCustomer(mockMvc, jwt, name, email);
    mockMvc
        .perform(
            post("/api/clients/" + clientId + "/transition")
                .with(jwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetStatus\": \"ONBOARDING\"}"))
        .andExpect(status().isOk());
    TestChecklistHelper.transitionToActive(mockMvc, clientId, jwt);
    return clientId;
  }

  /** Creates an ACTIVE matter for the client over HTTP (the caller becomes its lead). */
  public static UUID createMatter(
      MockMvc mockMvc, JwtRequestPostProcessor jwt, String name, String clientId) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/matters")
                    .with(jwt)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"%s\",\"clientId\":\"%s\"}".formatted(name, clientId)))
            .andExpect(status().isCreated())
            .andReturn();
    return UUID.fromString(TestEntityHelper.extractId(result));
  }

  /** The ProblemDetail title a refused write carries for the given lock. */
  public static String refusalTitle(String lock) {
    return "CLOSED".equals(lock) ? "Matter is closed" : "Matter is archived";
  }

  /** The ProblemDetail detail a refused write carries, e.g. for change {@code "log time on it"}. */
  public static String refusalDetail(String lock, String change) {
    return "CLOSED".equals(lock)
        ? "This matter is closed. Reopen it to " + change + "."
        : "This matter is archived. Restore it to " + change + ".";
  }

  /** Asserts the 400 ProblemDetail (status, title, detail) of a closed-matter refusal. */
  public static ResultActions expectRefused(ResultActions result, String lock, String change)
      throws Exception {
    return result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value(refusalTitle(lock)))
        .andExpect(jsonPath("$.detail").value(refusalDetail(lock, change)));
  }
}
