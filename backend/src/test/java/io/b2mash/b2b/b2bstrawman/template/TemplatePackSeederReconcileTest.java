package io.b2mash.b2b.b2bstrawman.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.b2mash.b2b.b2bstrawman.multitenancy.TenantTransactionHelper;
import io.b2mash.b2b.b2bstrawman.packs.ContentHashUtil;
import io.b2mash.b2b.b2bstrawman.packs.PackInstall;
import io.b2mash.b2b.b2bstrawman.packs.PackInstallRepository;
import io.b2mash.b2b.b2bstrawman.packs.PackType;
import io.b2mash.b2b.b2bstrawman.packs.PackVersionGate;
import io.b2mash.b2b.b2bstrawman.seeder.PackReconcileEntry;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.testutil.TestIds;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import tools.jackson.databind.ObjectMapper;

/**
 * Unit test for the ADR-356 {@code document_template} reconcile resolver of {@link
 * TemplatePackSeeder} (Phase 88 626D, v9 in 626E): the legal-za {@code reconcile} block takes a
 * pristine v7 body (and, for the three templates re-edited in v9, a pristine v8 body) to the
 * shipped body under the one rule; firm-edited bodies and clones are never written. No Spring
 * context: repositories are mocked and {@code reconcileInstalledPack} is called directly with the
 * real classpath {@code pack.json}. The real-Hibernate path (installer gate, refresh pass, hash
 * re-pin) is covered by {@code packs.LegalZaTemplateReconcileIntegrationTest}.
 */
class TemplatePackSeederReconcileTest {

  static final String PACK_ID = "legal-za";
  static final String PACK_JSON = "template-packs/legal-za/pack.json";
  static final String V7_FIXTURES = "fixtures/template-packs/legal-za-v7/";
  static final String V8_FIXTURES = "fixtures/template-packs/legal-za-v8/";
  static final String V9_FIXTURES = "fixtures/template-packs/legal-za-v9/";

  /**
   * Every template body rewritten in v8 (626.8 + ruling R-2), one v7 → shipped reconcile entry
   * each.
   */
  static final List<String> RECONCILED_KEYS =
      List.of(
          "engagement-letter-litigation",
          "engagement-letter-conveyancing",
          "engagement-letter-general",
          "fee-note-za",
          "statement-of-account",
          "matter-closure-letter",
          "deed-of-transfer",
          "bond-cancellation-instruction");

  /**
   * Template bodies re-edited in v9 (626E: fee-note DRAFT conditionals, SoA {@code categoryLabel},
   * closure-letter VAT line), one extra v8 → shipped entry each, appended after the v7 entries.
   */
  static final List<String> V9_EDITED_KEYS =
      List.of("fee-note-za", "statement-of-account", "matter-closure-letter");

  /**
   * Template bodies re-edited in v10 (G88-F12: contract parties bound to explicit matter fields),
   * one v9 → shipped entry each, appended after the v9 entries; the Letter of Demand also moves
   * from the client to the matter ({@code primaryEntityType} CUSTOMER → PROJECT, the last entry).
   */
  static final List<String> V10_EDITED_KEYS =
      List.of(
          "offer-to-purchase",
          "deed-of-transfer",
          "bond-cancellation-instruction",
          "letter-of-demand");

  static final String LETTER_OF_DEMAND = "letter-of-demand";

  /**
   * Client-facing bodies re-edited in v11 (Phase 89 G88-F16 letterhead), one v10 → shipped entry
   * each, appended after the {@code primaryEntityType} entry.
   */
  static final List<String> V11_LETTERHEAD_KEYS =
      List.of(
          "statement-of-account",
          "matter-closure-letter",
          "client-trust-statement",
          "trust-receipt");

  /**
   * Templates whose pack entry declares {@code requiredContextFields} in v11 (Phase 89 C1), one
   * {@code requiredContextFields} entry each, appended last.
   */
  static final List<String> V11_REQUIRED_FIELDS_KEYS =
      List.of(
          "offer-to-purchase",
          "deed-of-transfer",
          "bond-cancellation-instruction",
          "letter-of-demand");

  /**
   * Bodies re-edited in v13 (G89-F6 Legal Practice Act wording, D11 client trust statement data,
   * the SoA unbilled-WIP row), one v12 → shipped entry each, appended after the {@code
   * requiredContextFields} entries.
   */
  static final List<String> V13_EDITED_KEYS =
      List.of("statement-of-account", "client-trust-statement", "trust-receipt");

  /**
   * Bodies re-edited in v14 (G89-F57: the SoA summary reads "Fees / Disbursements billed in
   * period"), one v13 → shipped entry each, appended last.
   */
  static final List<String> V14_EDITED_KEYS = List.of("statement-of-account");

  /**
   * Bodies re-edited in v15 (G89 W2-c3: the SoA trust Payments Type column binds the client-facing
   * {@code transactionTypeLabel}), one v14 → shipped entry each, appended last.
   */
  static final List<String> V15_EDITED_KEYS = List.of("statement-of-account");

  /**
   * Bodies re-edited in v16 (Phase 92 648F: the "Section 86(4) investment" block on both client
   * statements, the SoA Deposits Type column, the client trust statement's held-in-trust lines),
   * one v15 → shipped entry each, appended last.
   */
  static final List<String> V16_EDITED_KEYS =
      List.of("statement-of-account", "client-trust-statement");

  /**
   * Bodies re-edited in v17 (Phase 95 681B: every included trust account on both client
   * statements), one v16 → shipped entry each, appended after the v16 entries.
   */
  static final List<String> V17_EDITED_KEYS =
      List.of("statement-of-account", "client-trust-statement");

  /**
   * Bodies re-edited in v18 (Phase 95 follow-up 4, D-166: with several trust accounts the SoA
   * summary names the general part of the total held in trust), one v17 → shipped entry each,
   * appended after the v17 entries.
   */
  static final List<String> V18_EDITED_KEYS = List.of("statement-of-account");

  /**
   * Bodies re-edited in v19 (Phase 95 RG-c: a one-account SoA for a client with section 86(4) money
   * invested prints general, invested and total summary lines), one v18 → shipped entry each,
   * appended after the v18 entries.
   */
  static final List<String> V19_EDITED_KEYS = List.of("statement-of-account");

  /**
   * Bodies re-edited in v20 (Phase 95 RG-d: the attorney-pack wording — "Opening general balance",
   * "held in the trust banking account(s) (not invested)", and the client trust statement's header
   * with two or more accounts), one v19 → shipped entry each, appended last.
   */
  static final List<String> V20_EDITED_KEYS =
      List.of("statement-of-account", "client-trust-statement");

  private static final ObjectMapper JSON = new ObjectMapper();

  private final UUID installId = UUID.randomUUID();
  private final Resource packResource = new ClassPathResource(PACK_JSON);
  private DocumentTemplateRepository templateRepository;
  private PackInstallRepository packInstallRepository;
  private TemplatePackSeeder seeder;
  private TemplatePackDefinition shippedPack;

  @BeforeEach
  void setUp() throws IOException {
    templateRepository = mock(DocumentTemplateRepository.class);
    packInstallRepository = mock(PackInstallRepository.class);
    var install =
        new PackInstall(
            PACK_ID,
            PackType.DOCUMENT_TEMPLATE,
            "9",
            "SA Legal Templates",
            Instant.now(),
            null,
            17);
    TestIds.withId(install, installId);
    when(packInstallRepository.findByPackId(PACK_ID)).thenReturn(Optional.of(install));

    seeder =
        new TemplatePackSeeder(
            mock(ResourcePatternResolver.class),
            JSON,
            templateRepository,
            mock(OrgSettingsRepository.class),
            mock(TenantTransactionHelper.class),
            mock(PackVersionGate.class),
            packInstallRepository);

    try (InputStream in = packResource.getInputStream()) {
      shippedPack = JSON.readValue(in, TemplatePackDefinition.class);
    }
  }

  // --- shipped-pack guard (rulings R-11 / R-12) ---

  /**
   * The shipped legal-za {@code reconcile} block: one entry per v8-rewritten template whose {@code
   * from} is the v7 body, then one entry per v9-re-edited template whose {@code from} is the v8
   * body (test fixtures copied from git before each edit); every {@code to} is the body shipped on
   * the classpath — a later body tweak without re-computing {@code to} fails here, not at a
   * tenant's boot.
   */
  @Test
  void shippedPack_reconcileBlock_takesEachPriorBodyToTheShippedBody() {
    assertThat(shippedPack.version()).isEqualTo(20);
    var entries = PackReconcileEntry.parse(PACK_ID, shippedPack.reconcile());
    var expectedKeys = new ArrayList<>(RECONCILED_KEYS);
    expectedKeys.addAll(V9_EDITED_KEYS);
    expectedKeys.addAll(V10_EDITED_KEYS);
    expectedKeys.add(LETTER_OF_DEMAND);
    expectedKeys.addAll(V11_LETTERHEAD_KEYS);
    expectedKeys.addAll(V11_REQUIRED_FIELDS_KEYS);
    expectedKeys.addAll(V13_EDITED_KEYS);
    expectedKeys.addAll(V14_EDITED_KEYS);
    expectedKeys.addAll(V15_EDITED_KEYS);
    expectedKeys.addAll(V16_EDITED_KEYS);
    expectedKeys.addAll(V17_EDITED_KEYS);
    expectedKeys.addAll(V18_EDITED_KEYS);
    expectedKeys.addAll(V19_EDITED_KEYS);
    expectedKeys.addAll(V20_EDITED_KEYS);
    assertThat(entries).extracting(PackReconcileEntry::key).containsExactlyElementsOf(expectedKeys);

    int v9Start = RECONCILED_KEYS.size();
    int v10Start = v9Start + V9_EDITED_KEYS.size();
    int v11Start = v10Start + V10_EDITED_KEYS.size() + 1;
    int v13Start = v11Start + V11_LETTERHEAD_KEYS.size() + V11_REQUIRED_FIELDS_KEYS.size();
    int v14Start = v13Start + V13_EDITED_KEYS.size();
    int v15Start = v14Start + V14_EDITED_KEYS.size();
    int v16Start = v15Start + V15_EDITED_KEYS.size();
    int v17Start = v16Start + V16_EDITED_KEYS.size();
    int v18Start = v17Start + V17_EDITED_KEYS.size();
    int v19Start = v18Start + V18_EDITED_KEYS.size();
    int v20Start = v19Start + V19_EDITED_KEYS.size();
    for (int i = 0; i < entries.size(); i++) {
      PackReconcileEntry entry = entries.get(i);
      assertThat(entry.entity()).as(entry.key()).isEqualTo("document_template");
      assertThat(shippedPack.templates())
          .as("reconcile key %s is a templateKey of the pack", entry.key())
          .anyMatch(t -> entry.key().equals(t.templateKey()));
      if ("requiredContextFields".equals(entry.field())) {
        // Phase 89 C1: from null (never declared before v11), to = sha256 of the shipped list
        var shippedFields = shippedTemplate(entry.key()).requiredContextFields();
        assertThat(shippedFields).as(entry.key()).isNotEmpty();
        assertThat(entry.from()).as(entry.key()).isNull();
        assertThat(entry.to())
            .as("%s to = sha256 of the shipped requiredContextFields", entry.key())
            .isEqualTo(PackReconcileEntry.HASH_PREFIX + ContentHashUtil.hashOf(shippedFields));
        continue;
      }
      if ("primaryEntityType".equals(entry.field())) {
        // G88-F12: the Letter of Demand renders with the matter (its opposing party)
        assertThat(entry.field()).isEqualTo("primaryEntityType");
        assertThat(entry.from()).isEqualTo("CUSTOMER");
        assertThat(entry.to())
            .isEqualTo("PROJECT")
            .isEqualTo(shippedTemplate(LETTER_OF_DEMAND).primaryEntityType());
        continue;
      }
      String prior =
          i >= v20Start
              ? "v19"
              : i >= v19Start
                  ? "v18"
                  : i >= v18Start
                      ? "v17"
                      : i >= v17Start
                          ? "v16"
                          : i >= v16Start
                              ? "v15"
                              : i >= v15Start
                                  ? "v14"
                                  : i >= v14Start
                                      ? "v13"
                                      : i >= v13Start
                                          ? "v12"
                                          : i >= v11Start
                                              ? "v10"
                                              : i >= v10Start ? "v9" : i >= v9Start ? "v8" : "v7";
      assertThat(entry.field()).as(entry.key()).isEqualTo("content");
      assertThat(entry.from())
          .as("%s from = sha256 of the %s body", entry.key(), prior)
          .isEqualTo(hashRef(priorBody(prior, entry.key())));
      assertThat(entry.to())
          .as("%s to = sha256 of the shipped body", entry.key())
          .isEqualTo(hashRef(shippedBody(entry.key())));
      assertThat(entry.to()).as(entry.key()).isNotEqualTo(entry.from());
    }
  }

  // --- the one rule ---

  @Test
  void pristineV7Rows_areUpdatedToTheShippedBody_cssKept() {
    var rows = new ArrayList<DocumentTemplate>();
    for (String key : RECONCILED_KEYS) {
      rows.add(platformRow(key, v7Body(key)));
    }
    rows.getFirst().setCss("p { margin: 0; }");
    stubInstallRows(rows);

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    for (DocumentTemplate row : rows) {
      assertThat(ContentHashUtil.hashOf(row.getContent()))
          .as("%s carries the shipped body", row.getPackTemplateKey())
          .isEqualTo(ContentHashUtil.hashOf(shippedBody(row.getPackTemplateKey())));
    }
    assertThat(rows.getFirst().getCss()).isEqualTo("p { margin: 0; }");
    assertThat(logs)
        .filteredOn(m -> m.startsWith("Reconcile applied") && m.contains("field content"))
        .hasSize(8);
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile entry ignored"));
  }

  @Test
  void firmEditedRow_isLeftAlone_andLoggedAtInfo() {
    Map<String, Object> edited = withExtraParagraph(v7Body("fee-note-za"), "Our own wording");
    var feeNote = platformRow("fee-note-za", edited);
    var general = platformRow("engagement-letter-general", v7Body("engagement-letter-general"));
    stubInstallRows(List.of(feeNote, general));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    assertThat(feeNote.getContent()).isEqualTo(edited);
    assertThat(ContentHashUtil.hashOf(general.getContent()))
        .isEqualTo(ContentHashUtil.hashOf(shippedBody("engagement-letter-general")));
    assertThat(logs)
        .anyMatch(
            m ->
                m.startsWith("Reconcile skipped (edited)")
                    && m.contains("pack=legal-za")
                    && m.contains("'fee-note-za'"));
  }

  @Test
  void pristineV8Rows_ofTheV9EditedTemplates_reachTheV9Body() {
    var rows = new ArrayList<DocumentTemplate>();
    for (String key : V9_EDITED_KEYS) {
      rows.add(platformRow(key, v8Body(key)));
    }
    stubInstallRows(rows);

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    for (DocumentTemplate row : rows) {
      assertThat(ContentHashUtil.hashOf(row.getContent()))
          .as("%s carries the shipped v9 body", row.getPackTemplateKey())
          .isEqualTo(ContentHashUtil.hashOf(shippedBody(row.getPackTemplateKey())));
    }
    assertThat(logs)
        .filteredOn(m -> m.startsWith("Reconcile applied"))
        .hasSize(V9_EDITED_KEYS.size());
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile entry ignored"));
  }

  @Test
  void firmEditedV8Row_isLeftAlone() {
    Map<String, Object> edited =
        withExtraParagraph(v8Body("statement-of-account"), "Our own SoA wording");
    var soa = platformRow("statement-of-account", edited);
    stubInstallRows(List.of(soa));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    assertThat(soa.getContent()).isEqualTo(edited);
    assertThat(logs)
        .anyMatch(
            m ->
                m.startsWith("Reconcile skipped (edited)")
                    && m.contains("pack=legal-za")
                    && m.contains("'statement-of-account'"));
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile applied"));
  }

  /**
   * Phase 95 RG-c (v18 → v19): a statement of account still on its v18 body (n−1) reaches the
   * shipped v19 body through the appended v18 entry.
   */
  @Test
  void v18StatementOfAccount_reachesTheV19Body() {
    var soa = platformRow("statement-of-account", priorBody("v18", "statement-of-account"));
    stubInstallRows(List.of(soa));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    assertThat(ContentHashUtil.hashOf(soa.getContent()))
        .isEqualTo(ContentHashUtil.hashOf(shippedBody("statement-of-account")))
        .isNotEqualTo(ContentHashUtil.hashOf(priorBody("v18", "statement-of-account")));
    assertThat(logs)
        .filteredOn(m -> m.startsWith("Reconcile applied") && m.contains("'statement-of-account'"))
        .hasSize(1);
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile entry ignored"));
  }

  /** Phase 95 RG-c: a firm-edited v18 statement of account keeps its body and is logged. */
  @Test
  void firmEditedV18StatementOfAccount_isLeftAlone() {
    Map<String, Object> edited =
        withExtraParagraph(priorBody("v18", "statement-of-account"), "Our own SoA wording");
    var soa = platformRow("statement-of-account", edited);
    stubInstallRows(List.of(soa));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    assertThat(soa.getContent()).isEqualTo(edited);
    assertThat(logs)
        .anyMatch(
            m ->
                m.startsWith("Reconcile skipped (edited)")
                    && m.contains("pack=legal-za")
                    && m.contains("'statement-of-account'"));
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile applied"));
  }

  /**
   * Phase 95 RG-d (v19 → v20): both client statements still on their v19 bodies (n−1) reach the
   * shipped v20 bodies through the appended v19 entries.
   */
  @Test
  void v19ClientStatements_reachTheV20Bodies() {
    var rows = new ArrayList<DocumentTemplate>();
    for (String key : V20_EDITED_KEYS) {
      rows.add(platformRow(key, priorBody("v19", key)));
    }
    stubInstallRows(rows);

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    for (DocumentTemplate row : rows) {
      String key = row.getPackTemplateKey();
      assertThat(ContentHashUtil.hashOf(row.getContent()))
          .as("%s carries the shipped body", key)
          .isEqualTo(ContentHashUtil.hashOf(shippedBody(key)))
          .isNotEqualTo(ContentHashUtil.hashOf(priorBody("v19", key)));
      assertThat(logs)
          .filteredOn(m -> m.startsWith("Reconcile applied") && m.contains("'" + key + "'"))
          .hasSize(1);
    }
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile entry ignored"));
  }

  /** Phase 95 RG-d: a firm-edited v19 client trust statement keeps its body and is logged. */
  @Test
  void firmEditedV19ClientTrustStatement_isLeftAlone() {
    Map<String, Object> edited =
        withExtraParagraph(priorBody("v19", "client-trust-statement"), "Our own CTS wording");
    var cts = platformRow("client-trust-statement", edited);
    stubInstallRows(List.of(cts));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    assertThat(cts.getContent()).isEqualTo(edited);
    assertThat(logs)
        .anyMatch(
            m ->
                m.startsWith("Reconcile skipped (edited)")
                    && m.contains("pack=legal-za")
                    && m.contains("'client-trust-statement'"));
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile applied"));
  }

  /**
   * G88-F12: pristine v9 rows of the four party-bound templates reach the v10 body, and the Letter
   * of Demand moves from the client to the matter once its body is the shipped one (the {@code
   * content} entry precedes the {@code primaryEntityType} entry).
   */
  @Test
  void pristineV9Rows_reachTheV10Body_letterOfDemandMovesToTheMatter() {
    var rows = new ArrayList<DocumentTemplate>();
    for (String key : V10_EDITED_KEYS) {
      rows.add(
          platformRow(
              key,
              v9Body(key),
              LETTER_OF_DEMAND.equals(key)
                  ? TemplateEntityType.CUSTOMER
                  : TemplateEntityType.PROJECT));
    }
    stubInstallRows(rows);

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    for (DocumentTemplate row : rows) {
      assertThat(ContentHashUtil.hashOf(row.getContent()))
          .as("%s carries the shipped v10 body", row.getPackTemplateKey())
          .isEqualTo(ContentHashUtil.hashOf(shippedBody(row.getPackTemplateKey())));
      assertThat(row.getPrimaryEntityType())
          .as(row.getPackTemplateKey())
          .isEqualTo(TemplateEntityType.PROJECT);
    }
    assertThat(logs)
        .filteredOn(
            m -> m.startsWith("Reconcile applied") && !m.contains("field requiredContextFields"))
        .hasSize(V10_EDITED_KEYS.size() + 1);
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile entry ignored"));
  }

  /**
   * A firm-edited Letter of Demand keeps its body AND stays a client template: the entity type
   * decides the render context, so it never moves under a body the pack did not ship.
   */
  @Test
  void firmEditedLetterOfDemand_keepsItsBodyAndEntityType() {
    Map<String, Object> edited =
        withExtraParagraph(v9Body(LETTER_OF_DEMAND), "Our own demand wording");
    var letter = platformRow(LETTER_OF_DEMAND, edited, TemplateEntityType.CUSTOMER);
    stubInstallRows(List.of(letter));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    assertThat(letter.getContent()).isEqualTo(edited);
    assertThat(letter.getPrimaryEntityType()).isEqualTo(TemplateEntityType.CUSTOMER);
    assertThat(logs)
        .anyMatch(
            m ->
                m.startsWith("Reconcile skipped (edited)")
                    && m.contains("'letter-of-demand' field primaryEntityType"));
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile applied"));
  }

  /**
   * The resolver asks only for this install's pack-seeded rows ({@code findPackSeededByInstall}:
   * PLATFORM, not a clone, tagged with the install — the predicate is JPQL, proven against real
   * Hibernate in {@code LegalZaTemplateReconcileIntegrationTest}); none for the key → no target.
   */
  @Test
  void noPackSeededRowForTheKey_resolvesNoTarget() {
    var general = platformRow("engagement-letter-general", v7Body("engagement-letter-general"));
    stubInstallRows(List.of(general));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    // fee-note-za has two entries since v9 (v7 → shipped, v8 → shipped): resolved once per entry.
    verify(templateRepository, times(2)).findPackSeededByInstall(installId, "fee-note-za");
    assertThat(logs)
        .anyMatch(
            m ->
                m.startsWith("Reconcile skipped (no pack-seeded row)")
                    && m.contains("fee-note-za"));
  }

  @Test
  void rowAlreadyAtTheShippedBody_isNotWritten() {
    var row = platformRow("fee-note-za", shippedBody("fee-note-za"));
    Instant before = row.getUpdatedAt();
    stubInstallRows(List.of(row));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    assertThat(row.getUpdatedAt()).isEqualTo(before);
    assertThat(logs).noneMatch(m -> m.startsWith("Reconcile applied"));
  }

  @Test
  void twoPackSeededRowsForOneKey_isAmbiguous_warnsAndWritesNeither() {
    Map<String, Object> v7 = v7Body("fee-note-za");
    var a = platformRow("fee-note-za", v7);
    var b = platformRow("fee-note-za", v7);
    stubInstallRows(List.of(a, b));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(shippedPack, packResource, "t"));

    assertThat(a.getContent()).isSameAs(v7);
    assertThat(b.getContent()).isSameAs(v7);
    assertThat(logs).anyMatch(m -> m.startsWith("Reconcile entry ignored") && m.contains("ambig"));
  }

  @Test
  void unsupportedEntityFieldOrValue_warnsAndNeverThrows() {
    Map<String, Object> v7 = v7Body("fee-note-za");
    var row = platformRow("fee-note-za", v7);
    stubInstallRows(List.of(row));
    String to = hashRef(shippedBody("fee-note-za"));
    String from = hashRef(v7);
    var pack =
        packWith(
            new PackReconcileEntry("clause", "fee-note-za", "content", from, to),
            new PackReconcileEntry("document_template", "fee-note-za", "css", from, to),
            new PackReconcileEntry("document_template", "fee-note-za", "content", "a", "b"),
            new PackReconcileEntry("document_template", "no-such-key", "content", from, to),
            new PackReconcileEntry(
                "document_template", LETTER_OF_DEMAND, "primaryEntityType", "CUSTOMER", "INVOICE"),
            new PackReconcileEntry(
                "document_template", LETTER_OF_DEMAND, "primaryEntityType", "CUSTOMER", 42));

    var logs = new ArrayList<String>();
    assertThatCode(
            () ->
                logs.addAll(
                    captureLogs(() -> seeder.reconcileInstalledPack(pack, packResource, "t"))))
        .doesNotThrowAnyException();

    assertThat(row.getContent()).isSameAs(v7);
    assertThat(logs).filteredOn(m -> m.startsWith("Reconcile entry ignored")).hasSize(6);
  }

  @Test
  void toHashNotMatchingTheShippedBody_warnsAndSkips() {
    Map<String, Object> v7 = v7Body("fee-note-za");
    var row = platformRow("fee-note-za", v7);
    stubInstallRows(List.of(row));
    var pack =
        packWith(
            new PackReconcileEntry(
                "document_template",
                "fee-note-za",
                "content",
                hashRef(v7),
                PackReconcileEntry.HASH_PREFIX + "0".repeat(64)));

    var logs = captureLogs(() -> seeder.reconcileInstalledPack(pack, packResource, "t"));

    assertThat(row.getContent()).isSameAs(v7);
    assertThat(logs)
        .anyMatch(
            m ->
                m.startsWith("Reconcile entry ignored")
                    && m.contains("to-hash does not match the shipped body"));
  }

  @Test
  void noInstallRow_resolvesNoTarget() {
    when(packInstallRepository.findByPackId(PACK_ID)).thenReturn(Optional.empty());
    Map<String, Object> v7 = v7Body("fee-note-za");
    var row = platformRow("fee-note-za", v7);
    stubInstallRows(List.of(row));

    seeder.reconcileInstalledPack(shippedPack, packResource, "t");

    assertThat(row.getContent()).isSameAs(v7);
  }

  // --- helpers ---

  /** Stubs the install-scoped finder per key (the JPQL itself is exercised by real Hibernate). */
  private void stubInstallRows(List<DocumentTemplate> rows) {
    when(templateRepository.findPackSeededByInstall(eq(installId), anyString()))
        .thenAnswer(
            inv ->
                rows.stream()
                    .filter(dt -> inv.getArgument(1, String.class).equals(dt.getPackTemplateKey()))
                    .toList());
  }

  private TemplatePackDefinition packWith(PackReconcileEntry... entries) {
    return new TemplatePackDefinition(
        shippedPack.packId(),
        shippedPack.version(),
        shippedPack.verticalProfile(),
        shippedPack.name(),
        shippedPack.description(),
        shippedPack.templates(),
        List.of(entries));
  }

  private DocumentTemplate platformRow(String key, Map<String, Object> content) {
    return platformRow(key, content, TemplateEntityType.PROJECT);
  }

  private DocumentTemplate platformRow(
      String key, Map<String, Object> content, TemplateEntityType entityType) {
    var dt = new DocumentTemplate(entityType, key, key, TemplateCategory.OTHER, content);
    TestIds.withId(dt, UUID.randomUUID());
    dt.setSource(TemplateSource.PLATFORM);
    dt.setPackId(PACK_ID);
    dt.setPackTemplateKey(key);
    dt.setSourcePackInstallId(installId);
    dt.setContentHash("a".repeat(64));
    return dt;
  }

  private static String hashRef(Map<String, Object> body) {
    return PackReconcileEntry.HASH_PREFIX + ContentHashUtil.hashOf(body);
  }

  static Map<String, Object> v7Body(String key) {
    return readBody(V7_FIXTURES + key + ".json");
  }

  static Map<String, Object> v8Body(String key) {
    return readBody(V8_FIXTURES + key + ".json");
  }

  static Map<String, Object> v9Body(String key) {
    return readBody(V9_FIXTURES + key + ".json");
  }

  static Map<String, Object> priorBody(String version, String key) {
    return readBody("fixtures/template-packs/legal-za-" + version + "/" + key + ".json");
  }

  private TemplatePackTemplate shippedTemplate(String key) {
    return shippedPack.templates().stream()
        .filter(t -> key.equals(t.templateKey()))
        .findFirst()
        .orElseThrow();
  }

  static Map<String, Object> shippedBody(String key) {
    return readBody("template-packs/legal-za/" + key + ".json");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> readBody(String path) {
    try (InputStream in = new ClassPathResource(path).getInputStream()) {
      return JSON.readValue(in, Map.class);
    } catch (IOException e) {
      throw new IllegalStateException("Cannot read " + path, e);
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> withExtraParagraph(Map<String, Object> body, String text) {
    var copy = new LinkedHashMap<>(body);
    var content = new ArrayList<>((List<Object>) body.get("content"));
    content.add(
        Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", text))));
    copy.put("content", content);
    return copy;
  }

  private static List<String> captureLogs(Runnable action) {
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    Logger logger = (Logger) LoggerFactory.getLogger(TemplatePackSeeder.class);
    logger.addAppender(appender);
    logger.setLevel(Level.INFO);
    try {
      action.run();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(null);
    }
    return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
  }
}
