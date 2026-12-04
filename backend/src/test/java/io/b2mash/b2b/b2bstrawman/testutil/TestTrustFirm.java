package io.b2mash.b2b.b2bstrawman.testutil;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * A provisioned firm with the trust module on and its owner, for tests whose subject is the firm's
 * set of trust accounts (Phase 95 678A) — each such case needs a firm of its own, because "the
 * primary" is one per firm. Accounts are opened, moved and closed over HTTP as the owner.
 */
public record TestTrustFirm(
    MockMvc mockMvc, String orgId, String schema, UUID ownerId, JwtRequestPostProcessor owner) {

  private static final String ACCOUNTS = "/api/trust-accounts";

  public static TestTrustFirm provision(
      MockMvc mockMvc,
      TenantProvisioningService provisioningService,
      TrustBooksFixture fixture,
      String orgId)
      throws Exception {
    var schema = provisioningService.provisionTenant(orgId, "Firm " + orgId, null).schemaName();
    var subject = "user_" + orgId + "_owner";
    var ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, orgId, subject, orgId + "_owner@test.com", "Firm Owner", "owner"));
    fixture.enableTrustModule(schema);
    return new TestTrustFirm(
        mockMvc, orgId, schema, ownerId, TestJwtFactory.ownerJwt(orgId, subject));
  }

  /** {@code isPrimary} null leaves the field out of the request (the service decides). */
  public ResultActions create(String name, String type, Boolean isPrimary, String openedDate)
      throws Exception {
    return create(name, type, isPrimary, openedDate, "62000004821");
  }

  /** As {@link #create(String, String, Boolean, String)}, with the account's own number. */
  public ResultActions create(
      String name, String type, Boolean isPrimary, String openedDate, String accountNumber)
      throws Exception {
    return mockMvc.perform(
        post(ACCOUNTS)
            .with(owner)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"accountName":"%s","bankName":"First National Bank","branchCode":"250655",
                 "accountNumber":"%s","accountType":"%s","openedDate":"%s"%s%s}
                """
                    .formatted(
                        name,
                        accountNumber,
                        type,
                        openedDate,
                        "INVESTMENT".equals(type) ? ",\"investmentBasis\":\"FIRM_DISCRETION\"" : "",
                        isPrimary == null ? "" : ",\"isPrimary\":" + isPrimary)));
  }

  /** An opened account's id (opened 2026-01-01). */
  public UUID account(String name, String type, Boolean isPrimary) throws Exception {
    return account(name, type, isPrimary, "2026-01-01");
  }

  public UUID account(String name, String type, Boolean isPrimary, String openedDate)
      throws Exception {
    return UUID.fromString(
        TestEntityHelper.extractId(
            create(name, type, isPrimary, openedDate).andExpect(status().isCreated()).andReturn()));
  }

  /** As {@link #account(String, String, Boolean, String)}, with the account's own number. */
  public UUID account(
      String name, String type, Boolean isPrimary, String openedDate, String accountNumber)
      throws Exception {
    return UUID.fromString(
        TestEntityHelper.extractId(
            create(name, type, isPrimary, openedDate, accountNumber)
                .andExpect(status().isCreated())
                .andReturn()));
  }

  /** {@code expectedPrimaryId} null is sent as JSON null: "there was no primary". */
  public ResultActions makePrimary(UUID id, UUID expectedPrimaryId) throws Exception {
    return mockMvc.perform(
        post(ACCOUNTS + "/" + id + "/make-primary")
            .with(owner)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"expectedPrimaryId\":%s}"
                    .formatted(
                        expectedPrimaryId == null ? "null" : "\"" + expectedPrimaryId + "\"")));
  }

  public ResultActions close(UUID id) throws Exception {
    return mockMvc.perform(post(ACCOUNTS + "/" + id + "/close").with(owner));
  }

  public ResultActions closeCheck(UUID id) throws Exception {
    return mockMvc.perform(get(ACCOUNTS + "/" + id + "/close-check").with(owner));
  }

  public ResultActions account(UUID id) throws Exception {
    return mockMvc.perform(get(ACCOUNTS + "/" + id).with(owner));
  }

  public ResultActions list(boolean includeClosed) throws Exception {
    return mockMvc.perform(
        get(ACCOUNTS).param("includeClosed", String.valueOf(includeClosed)).with(owner));
  }

  public ResultActions update(UUID id, String json) throws Exception {
    return mockMvc.perform(
        put(ACCOUNTS + "/" + id).with(owner).contentType(MediaType.APPLICATION_JSON).content(json));
  }
}
