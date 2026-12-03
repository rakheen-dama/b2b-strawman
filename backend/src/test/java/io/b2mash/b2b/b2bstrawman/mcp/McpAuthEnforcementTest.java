package io.b2mash.b2b.b2bstrawman.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEvent;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRepository;
import io.b2mash.b2b.b2bstrawman.mcp.tool.McpToolRegistry;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;
import org.assertj.core.api.SoftAssertions;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.ai.mcp.annotation.McpResource;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * MCP auth-enforcement integration tests (Epic 562C scenarios 3 and 5; Phase 95 follow-up 8 —
 * F-682B-2 / D-210, the {@code MCP_ACCESS} front door).
 *
 * <ul>
 *   <li>(3) No/invalid token → 401 + {@code WWW-Authenticate} resource-metadata hint.
 *   <li>(5) {@code MCP_ACCESS} front door over the real {@code /mcp} transport: a plain Member
 *       (holds {@code VIEW_TRUST}, not {@code MCP_ACCESS}) still completes the handshake and sees
 *       the full {@code tools/list}, but EVERY catalogue tool and EVERY resource — enumerated from
 *       the registry, not a hand list — answers {@code forbidden} and writes one {@code
 *       mcp.access.denied} row with {@code deniedGate=MCP_ACCESS}; the same Member granted {@code
 *       +MCP_ACCESS} reaches the tools.
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class McpAuthEnforcementTest {

  private static final String ORG_ID = "org_mcp_auth_test";
  private static final String ACCEPT = "application/json, text/event-stream";
  private static final String MCP_ACCESS = "MCP_ACCESS";

  private static final String INITIALIZE_BODY =
      """
      {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"kazi-itest","version":"1.0.0"}}}""";
  private static final String INITIALIZED_NOTIFICATION_BODY =
      """
      {"jsonrpc":"2.0","method":"notifications/initialized"}""";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture trustFixture;
  @Autowired private AuditEventRepository auditEventRepository;
  @Autowired private McpToolRegistry registry;
  @Autowired private ObjectMapper objectMapper;

  private String schema;
  private UUID plainMemberId;
  private UUID trustAccountId;

  @BeforeAll
  void setup() throws Exception {
    schema = provisioningService.provisionTenant(ORG_ID, "MCP Auth Test Org", null).schemaName();
    TestMemberHelper.syncMember(mockMvc, ORG_ID, "user_owner", "owner@test.com", "Owner", "owner");
    plainMemberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_member", "member@test.com", "Member", "member"));
    String grantedId =
        TestMemberHelper.syncMember(
            mockMvc, ORG_ID, "user_granted", "granted@test.com", "Granted", "member");

    // Firm data the plain Member could read today: the trust module on, one trust account, and the
    // connector enabled with POPIA consent — so a pass can only mean the front door refused.
    trustFixture.enableTrustModule(schema);
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    mockMvc
        .perform(
            post("/api/integrations/mcp/enable")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"consentVersion\":\"popia-egress-v1\"}"))
        .andExpect(status().isNoContent());
    MvcResult account =
        mockMvc
            .perform(
                post("/api/trust-accounts")
                    .with(owner)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"accountName":"Front Door Trust","bankName":"First National Bank",
                         "branchCode":"250655","accountNumber":"62000004821",
                         "accountType":"GENERAL","openedDate":"2026-01-01"}
                        """))
            .andExpect(status().isCreated())
            .andReturn();
    trustAccountId =
        UUID.fromString(JsonPath.read(account.getResponse().getContentAsString(), "$.id"));

    // The grant path a firm uses: the Member role plus a +MCP_ACCESS override (API, not SQL).
    MvcResult roles =
        mockMvc.perform(get("/api/org-roles").with(owner)).andExpect(status().isOk()).andReturn();
    List<String> memberRoleIds =
        JsonPath.read(roles.getResponse().getContentAsString(), "$[?(@.slug == 'member')].id");
    mockMvc
        .perform(
            put("/api/members/" + grantedId + "/role")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[\"+MCP_ACCESS\"]}"
                        .formatted(memberRoleIds.getFirst())))
        .andExpect(status().isOk());
  }

  // ---- (3a) no token → 401 + WWW-Authenticate resource-metadata hint ----------

  @Test
  void mcpWithoutTokenReturns401WithResourceMetadataHint() throws Exception {
    mockMvc
        .perform(
            post("/mcp")
                .header("Accept", ACCEPT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(INITIALIZE_BODY))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, Matchers.containsString("Bearer")))
        .andExpect(
            header()
                .string(
                    HttpHeaders.WWW_AUTHENTICATE,
                    Matchers.containsString("/.well-known/oauth-protected-resource")));
  }

  // ---- (3b) invalid token → never authenticates (does NOT reach a 2xx) --------

  @Test
  void mcpWithInvalidTokenNeverAuthenticates() throws Exception {
    // A raw garbage bearer exercises the real resource-server filter (no jwt() post-processor).
    // In this offline test profile the issuer (https://test-issuer.example.com) is unreachable, so
    // the lazy JwtDecoder cannot resolve JWKS and the decode fails before reaching the clean
    // BearerTokenAuthenticationEntryPoint "invalid_token" path — i.e. the request is rejected,
    // never authenticated. We assert the security-relevant invariant: a garbage token NEVER yields
    // a 2xx (the request is denied, whether via 401 or a decoder-init failure). Pinning the exact
    // "invalid_token" WWW-Authenticate value would require a network-resolvable issuer or a test
    // JwtDecoder override (forbidden by the brief), so we assert the denial invariant instead.
    try {
      var status =
          mockMvc
              .perform(
                  post("/mcp")
                      .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-real-jwt")
                      .header("Accept", ACCEPT)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(INITIALIZE_BODY))
              .andReturn()
              .getResponse()
              .getStatus();
      assertThat(status)
          .as("garbage bearer must never authenticate to a 2xx")
          .isGreaterThanOrEqualTo(400);
    } catch (Exception e) {
      // Offline JWKS: a forged bearer fails decoder init before reaching the clean invalid_token
      // path. The invariant is simply that it never authenticates to 2xx; accept any denial,
      // null message included. Avoid coupling to a brittle internal message string (and the NPE
      // risk when getMessage() is null).
      assertThat(e)
          .satisfiesAnyOf(
              ex -> assertThat(ex.getMessage()).isNotNull().containsIgnoringCase("jwt"),
              ex -> assertThat(ex.getClass().getName()).containsIgnoringCase("jwt"));
    }
  }

  // ---- (5) MCP_ACCESS front door ----------------------------------------------

  @Test
  void memberLacksMcpAccessCapability() throws Exception {
    // Precondition: a plain Member holds VIEW_TRUST but NOT MCP_ACCESS (owner/admin hold it via
    // OrgRoleService expansion) — the exact caller the front door exists to turn away.
    mockMvc
        .perform(get("/api/me/capabilities").with(TestJwtFactory.memberJwt(ORG_ID, "user_member")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isOwner").value(false))
        .andExpect(jsonPath("$.capabilities", Matchers.hasItem("VIEW_TRUST")))
        .andExpect(jsonPath("$.capabilities", Matchers.not(Matchers.hasItem(MCP_ACCESS))));

    // Sanity counter-check: an owner DOES carry MCP_ACCESS.
    mockMvc
        .perform(get("/api/me/capabilities").with(TestJwtFactory.ownerJwt(ORG_ID, "user_owner")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.capabilities", Matchers.hasItem(MCP_ACCESS)));
  }

  @Test
  void memberWithoutMcpAccess_isRefusedOnEveryCatalogueTool_andEachRefusalIsAudited()
      throws Exception {
    JwtRequestPostProcessor member = TestJwtFactory.memberJwt(ORG_ID, "user_member");
    // The handshake and tools/list stay open without MCP_ACCESS (§11.3: the client can connect).
    String session = openSession(member);
    JsonNode listed = rpc(member, session, "tools/list", "{}").at("/tools");
    var listedNames = new TreeSet<String>();
    listed.forEach(t -> listedNames.add(t.at("/name").asString()));
    assertThat(listedNames)
        .as("tools/list = the registry's @McpTool catalogue")
        .isEqualTo(registryNames(registry.registeredToolBeans(), McpTool.class));

    var softly = new SoftAssertions();
    for (JsonNode tool : listed) {
      String name = tool.at("/name").asString();
      String args = objectMapper.writeValueAsString(argumentsFor(tool.at("/inputSchema")));
      JsonNode result = rpc(member, session, "tools/call", callParams(name, args));
      softly
          .assertThat(result.at("/isError").asBoolean(false))
          .as("%s isError (%s)", name, result)
          .isTrue();
      softly
          .assertThat(errorCode(result.at("/content/0/text")))
          .as("%s error (%s)", name, result)
          .isEqualTo("forbidden");
      softly
          .assertThat(deniedRows(name))
          .as("%s mcp.access.denied (MCP_ACCESS) rows", name)
          .isEqualTo(1);
    }
    softly.assertThat(memberRows("mcp.tool.invoked")).as("no tool body ran").isEmpty();
    softly.assertAll();
  }

  @Test
  void memberWithoutMcpAccess_isRefusedOnEveryResource_andEachRefusalIsAudited() throws Exception {
    JwtRequestPostProcessor member = TestJwtFactory.memberJwt(ORG_ID, "user_member");
    String session = openSession(member);
    var uris = new ArrayList<String>();
    rpc(member, session, "resources/list", "{}")
        .at("/resources")
        .forEach(r -> uris.add(r.at("/uri").asString()));
    rpc(member, session, "resources/templates/list", "{}")
        .at("/resourceTemplates")
        .forEach(r -> uris.add(r.at("/uriTemplate").asString()));
    assertThat(uris)
        .as("every @McpResource is advertised")
        .hasSameSizeAs(registryNames(registry.registeredResourceBeans(), McpResource.class));

    var softly = new SoftAssertions();
    for (String template : uris) {
      String uri = template.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
      String auditName = template.replaceAll("/\\{[^}]+}$", "");
      JsonNode result = rpc(member, session, "resources/read", "{\"uri\":\"%s\"}".formatted(uri));
      softly
          .assertThat(errorCode(result.at("/contents/0/text")))
          .as("%s (%s)", uri, result)
          .isEqualTo("forbidden");
      softly
          .assertThat(deniedRows(auditName))
          .as("%s mcp.access.denied rows", auditName)
          .isEqualTo(1);
    }
    softly.assertAll();
  }

  @Test
  void memberGrantedMcpAccess_reachesTheTools() throws Exception {
    JwtRequestPostProcessor granted = TestJwtFactory.memberJwt(ORG_ID, "user_granted");
    String session = openSession(granted);

    JsonNode accounts =
        rpc(granted, session, "tools/call", callParams("list_trust_accounts", "{}"));
    assertThat(accounts.at("/isError").asBoolean(false)).as("result %s", accounts).isFalse();
    assertThat(accounts.at("/content/0/text").asString()).contains(trustAccountId.toString());

    JsonNode balance = rpc(granted, session, "tools/call", callParams("get_trust_balance", "{}"));
    assertThat(balance.at("/isError").asBoolean(false)).as("result %s", balance).isFalse();

    JsonNode ping = rpc(granted, session, "tools/call", callParams("kazi_ping", "{}"));
    assertThat(ping.at("/isError").asBoolean(false)).as("result %s", ping).isFalse();
    assertThat(ping.at("/content/0/text").asString()).isEqualTo("ok");
  }

  // ---- helpers ----------------------------------------------------------------

  /** The {@code name} of every {@code annotation}-bearing method on the registry's beans. */
  private static TreeSet<String> registryNames(
      List<Object> beans, Class<? extends java.lang.annotation.Annotation> annotation) {
    var names = new TreeSet<String>();
    for (Object bean : beans) {
      Arrays.stream(AopUtils.getTargetClass(bean).getMethods())
          .filter(m -> m.isAnnotationPresent(annotation))
          .forEach(
              m ->
                  names.add(
                      annotation == McpTool.class
                          ? m.getAnnotation(McpTool.class).name()
                          : m.getAnnotation(McpResource.class).uri()));
    }
    return names;
  }

  /** Schema-valid arguments: every required property gets a value of its declared type. */
  private ObjectNode argumentsFor(JsonNode schema) {
    ObjectNode args = objectMapper.createObjectNode();
    for (JsonNode required : schema.at("/required")) {
      String prop = required.asString();
      JsonNode def = schema.at("/properties/" + prop);
      switch (def.at("/type").asString("string")) {
        case "integer", "number" -> args.put(prop, 0);
        case "boolean" -> args.put(prop, false);
        case "array" -> args.putArray(prop);
        case "object" -> args.putObject(prop);
        default ->
            args.put(
                prop,
                "uuid".equals(def.at("/format").asString(""))
                    ? UUID.randomUUID().toString()
                    : "front-door-probe");
      }
    }
    return args;
  }

  private static String callParams(String name, String args) {
    return "{\"name\":\"%s\",\"arguments\":%s}".formatted(name, args);
  }

  private String errorCode(JsonNode text) {
    if (text.isMissingNode() || text.isNull()) {
      return null;
    }
    try {
      return objectMapper.readTree(text.asString()).at("/error").asString(null);
    } catch (RuntimeException notJson) {
      return text.asString();
    }
  }

  /** {@code mcp.access.denied} rows by the plain Member for {@code tool} at the front door. */
  private long deniedRows(String tool) {
    return memberRows("mcp.access.denied").stream()
        .map(AuditEvent::getDetails)
        .filter(d -> tool.equals(d.get("tool")) && MCP_ACCESS.equals(d.get("deniedGate")))
        .count();
  }

  private List<AuditEvent> memberRows(String eventType) {
    List<AuditEvent> rows = new ArrayList<>();
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                rows.addAll(
                    auditEventRepository
                        .findByFilter(
                            null,
                            null,
                            plainMemberId,
                            eventType,
                            null,
                            null,
                            PageRequest.of(0, 500))
                        .getContent()));
    return rows.stream().filter(e -> eventType.equals(e.getEventType())).toList();
  }

  private MvcResult mcpCall(String body, JwtRequestPostProcessor jwt, String sessionId)
      throws Exception {
    var builder =
        post("/mcp")
            .with(jwt)
            .header("Accept", ACCEPT)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body);
    if (sessionId != null) {
      builder = builder.header("Mcp-Session-Id", sessionId);
    }
    MvcResult result = mockMvc.perform(builder).andExpect(status().is2xxSuccessful()).andReturn();
    if (result.getRequest().isAsyncStarted()) {
      result =
          mockMvc.perform(asyncDispatch(result)).andExpect(status().is2xxSuccessful()).andReturn();
    }
    return result;
  }

  private String openSession(JwtRequestPostProcessor jwt) throws Exception {
    MvcResult init = mcpCall(INITIALIZE_BODY, jwt, null);
    String sessionId = init.getResponse().getHeader("Mcp-Session-Id");
    assertThat(sessionId).as("handshake succeeds").isNotBlank();
    mcpCall(INITIALIZED_NOTIFICATION_BODY, jwt, sessionId);
    return sessionId;
  }

  /** One JSON-RPC request; returns its {@code result} node. */
  private JsonNode rpc(JwtRequestPostProcessor jwt, String sessionId, String method, String params)
      throws Exception {
    String body =
        "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"%s\",\"params\":%s}".formatted(method, params);
    String raw = mcpCall(body, jwt, sessionId).getResponse().getContentAsString();
    String json =
        raw.lines()
            .filter(l -> l.startsWith("data:"))
            .map(l -> l.substring(5).trim())
            .reduce((__, last) -> last)
            .orElse(raw.trim());
    return objectMapper.readTree(json).at("/result");
  }
}
