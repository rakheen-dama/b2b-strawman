package io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar;

import static org.assertj.core.api.Assertions.assertThat;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.SchemaNameGenerator;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Tenant {@code V38__d132_court_date_status_before_outcome} (D-132): {@code
 * court_dates.status_before_outcome varchar(20) NULL} — the status a court date had when its
 * outcome was recorded, which a reopen returns to. Outcomes recorded before V38 are backfilled only
 * where the audit trail proves the prior status:
 *
 * <ul>
 *   <li>a {@code court_date.postponed} event on the row → POSTPONED (a postponed original can only
 *       go to HEARD or CANCELLED, so the postpone preceded the outcome);
 *   <li>otherwise its origin event survives ({@code court_date.created} on the row, or the parent's
 *       {@code court_date.postponed} naming it as {@code new_entry_id}) → SCHEDULED. Retention
 *       purges audit events by an {@code occurred_at} cut-off, so when the origin event survives,
 *       every later event of the row (any postpone) survives too;
 *   <li>neither → NULL: the reopen is refused rather than guessed.
 * </ul>
 *
 * A scratch schema is migrated to V37, seeded, then migrated to V38.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class V38CourtDateStatusBeforeOutcomeTest {

  // Never provisioned or mapped — only names the scratch schema.
  private static final String SCRATCH_SCHEMA =
      SchemaNameGenerator.generateSchemaName("org_v38_court_date_status_before_outcome_scratch");

  private static final String ROLE = "00000000-0000-0000-0000-00000000d130";
  private static final String MEMBER = "00000000-0000-0000-0000-00000000d131";
  private static final String CUSTOMER = "00000000-0000-0000-0000-00000000d132";
  private static final String PROJECT = "00000000-0000-0000-0000-00000000d133";

  /** HEARD, created + postponed events → POSTPONED. */
  private static final String POSTPONED_ORIGINAL = "00000000-0000-0000-0000-0000000d1301";

  /** HEARD, created event only → SCHEDULED. */
  private static final String HEARD_DIRECTLY = "00000000-0000-0000-0000-0000000d1302";

  /** HEARD replacement row: no created event, the parent's postpone names it → SCHEDULED. */
  private static final String HEARD_REPLACEMENT = "00000000-0000-0000-0000-0000000d1303";

  /** HEARD, no audit event at all (purged / seeded) → NULL. */
  private static final String NO_EVIDENCE = "00000000-0000-0000-0000-0000000d1304";

  /** HEARD, created event purged but the postpone survives → POSTPONED. */
  private static final String POSTPONE_ONLY = "00000000-0000-0000-0000-0000000d1305";

  /** SCHEDULED (no outcome yet) → untouched, NULL. */
  private static final String STILL_SCHEDULED = "00000000-0000-0000-0000-0000000d1306";

  /** HEARD replacement that was itself postponed → POSTPONED. */
  private static final String REPLACEMENT_POSTPONED = "00000000-0000-0000-0000-0000000d1307";

  /** CANCELLED → untouched, NULL. */
  private static final String CANCELLED = "00000000-0000-0000-0000-0000000d1308";

  private final DataSource migrationDataSource;

  @Autowired
  V38CourtDateStatusBeforeOutcomeTest(
      @Qualifier("migrationDataSource") DataSource migrationDataSource) {
    this.migrationDataSource = migrationDataSource;
  }

  @BeforeAll
  void migrateScratchSchemaFromV37() throws Exception {
    exec("DROP SCHEMA IF EXISTS \"%s\" CASCADE");
    exec("CREATE SCHEMA \"%s\"");
    flyway().target(MigrationVersion.fromVersion("37")).load().migrate();

    StringBuilder seed = new StringBuilder();
    seed.append(
        """
        INSERT INTO "%s".org_roles (id, name, slug) VALUES ('%ROLE%', 'Owner', 'v38-owner');
        INSERT INTO "%s".members (id, clerk_user_id, email, org_role_id)
          VALUES ('%MEMBER%', 'user_v38', 'v38@test.com', '%ROLE%');
        INSERT INTO "%s".customers (id, name, email, created_by)
          VALUES ('%CUSTOMER%', 'V38 Client', 'v38-client@test.com', '%MEMBER%');
        INSERT INTO "%s".projects (id, name, created_by, customer_id)
          VALUES ('%PROJECT%', 'V38 Matter', '%MEMBER%', '%CUSTOMER%');
        """);
    Map<String, String> statuses = new LinkedHashMap<>();
    statuses.put(POSTPONED_ORIGINAL, "HEARD");
    statuses.put(HEARD_DIRECTLY, "HEARD");
    statuses.put(HEARD_REPLACEMENT, "HEARD");
    statuses.put(NO_EVIDENCE, "HEARD");
    statuses.put(POSTPONE_ONLY, "HEARD");
    statuses.put(STILL_SCHEDULED, "SCHEDULED");
    statuses.put(REPLACEMENT_POSTPONED, "HEARD");
    statuses.put(CANCELLED, "CANCELLED");
    statuses.forEach(
        (id, status) ->
            seed.append(
                """
                INSERT INTO "%%s".court_dates (id, project_id, customer_id, date_type,
                  scheduled_date, court_name, status, outcome, created_by)
                VALUES ('%s', '%%PROJECT%%', '%%CUSTOMER%%', 'HEARING', DATE '2026-11-02',
                  'V38 Court', '%s', 'Judgment granted', '%%MEMBER%%');
                """
                    .formatted(id, status)));
    seed.append(audit("court_date.created", POSTPONED_ORIGINAL, "{}", 1));
    seed.append(
        audit(
            "court_date.postponed",
            POSTPONED_ORIGINAL,
            "{\"new_date\": \"2026-12-01\", \"reason\": \"\", \"new_entry_id\": \""
                + HEARD_REPLACEMENT
                + "\"}",
            2));
    seed.append(audit("court_date.outcome_recorded", POSTPONED_ORIGINAL, "{}", 3));
    seed.append(audit("court_date.created", HEARD_DIRECTLY, "{}", 1));
    seed.append(audit("court_date.outcome_recorded", HEARD_DIRECTLY, "{}", 2));
    seed.append(audit("court_date.outcome_recorded", HEARD_REPLACEMENT, "{}", 4));
    seed.append(
        audit(
            "court_date.postponed",
            POSTPONE_ONLY,
            "{\"new_date\": \"2026-12-02\", \"reason\": \"\", \"new_entry_id\": \""
                + REPLACEMENT_POSTPONED
                + "\"}",
            2));
    seed.append(
        audit(
            "court_date.postponed",
            REPLACEMENT_POSTPONED,
            "{\"new_date\": \"2026-12-20\", \"reason\": \"\","
                + " \"new_entry_id\": \"00000000-0000-0000-0000-0000000d13ff\"}",
            3));
    seed.append(audit("court_date.created", STILL_SCHEDULED, "{}", 1));
    seed.append(audit("court_date.created", CANCELLED, "{}", 1));
    exec(seed.toString());

    flyway().target(MigrationVersion.fromVersion("38")).load().migrate();
  }

  @AfterAll
  void dropScratchSchema() throws Exception {
    exec("DROP SCHEMA IF EXISTS \"%s\" CASCADE");
  }

  @Test
  void statusBeforeOutcomeIsANullableVarchar20WithoutDefault() throws Exception {
    assertThat(
            queryString(
                """
                SELECT data_type || ':' || character_maximum_length || ':' || is_nullable || ':'
                       || coalesce(column_default, 'none')
                FROM information_schema.columns
                WHERE table_schema = '%s' AND table_name = 'court_dates'
                  AND column_name = 'status_before_outcome'
                """))
        .isEqualTo("character varying:20:YES:none");
  }

  @Test
  void backfillSetsOnlyWhatTheAuditTrailProves() throws Exception {
    assertThat(statusBeforeOutcome(POSTPONED_ORIGINAL)).isEqualTo("POSTPONED");
    assertThat(statusBeforeOutcome(HEARD_DIRECTLY)).isEqualTo("SCHEDULED");
    assertThat(statusBeforeOutcome(HEARD_REPLACEMENT)).isEqualTo("SCHEDULED");
    assertThat(statusBeforeOutcome(POSTPONE_ONLY)).isEqualTo("POSTPONED");
    assertThat(statusBeforeOutcome(REPLACEMENT_POSTPONED)).isEqualTo("POSTPONED");
    assertThat(statusBeforeOutcome(NO_EVIDENCE)).isEqualTo("NULL");
  }

  @Test
  void rowsWithoutAnOutcomeAreLeftAlone() throws Exception {
    assertThat(statusBeforeOutcome(STILL_SCHEDULED)).isEqualTo("NULL");
    assertThat(statusBeforeOutcome(CANCELLED)).isEqualTo("NULL");
    assertThat(queryString("SELECT status FROM \"%s\".court_dates WHERE id = '" + CANCELLED + "'"))
        .isEqualTo("CANCELLED");
  }

  /** Re-running the whole V38 body changes nothing; a second migrate to V38 executes nothing. */
  @Test
  void reRunningTheV38BodyIsANoOp() throws Exception {
    String v38 =
        new String(
            getClass()
                .getResourceAsStream(
                    "/db/migration/tenant/V38__d132_court_date_status_before_outcome.sql")
                .readAllBytes(),
            StandardCharsets.UTF_8);
    String before = snapshot();
    try (Connection c = migrationDataSource.getConnection();
        Statement s = c.createStatement()) {
      try {
        s.execute("SET search_path TO \"%s\"".formatted(SCRATCH_SCHEMA));
        s.execute(v38);
      } finally {
        s.execute("RESET search_path"); // pooled connection — leave it as found
      }
    }

    assertThat(snapshot()).isEqualTo(before);
    assertThat(
            flyway().target(MigrationVersion.fromVersion("38")).load().migrate().migrationsExecuted)
        .isZero();
  }

  // ── helpers ──

  private static String audit(String eventType, String entityId, String details, int minute) {
    return """
        INSERT INTO "%%s".audit_events (event_type, entity_type, entity_id, source, details,
          occurred_at)
        VALUES ('%s', 'court_date', '%s', 'API', '%s'::jsonb,
          TIMESTAMPTZ '2026-11-01 08:00:00+00' + INTERVAL '%d minutes');
        """
        .formatted(eventType, entityId, details, minute);
  }

  private String statusBeforeOutcome(String id) throws Exception {
    return queryString(
        "SELECT coalesce(status_before_outcome, 'NULL') FROM \"%s\".court_dates WHERE id = '"
            + id
            + "'");
  }

  private String snapshot() throws Exception {
    return queryString(
        "SELECT string_agg(id || '=' || coalesce(status_before_outcome, 'NULL') || '/' || xmin,"
            + " ',' ORDER BY id) FROM \"%s\".court_dates");
  }

  private String queryString(String sql) throws Exception {
    try (Connection c = migrationDataSource.getConnection();
        Statement s = c.createStatement();
        ResultSet rs = s.executeQuery(sql.replace("%s", SCRATCH_SCHEMA))) {
      return rs.next() ? rs.getString(1) : null;
    }
  }

  private void exec(String sql) throws Exception {
    String resolved =
        sql.replace("%ROLE%", ROLE)
            .replace("%MEMBER%", MEMBER)
            .replace("%CUSTOMER%", CUSTOMER)
            .replace("%PROJECT%", PROJECT)
            .replace("%s", SCRATCH_SCHEMA);
    try (Connection c = migrationDataSource.getConnection();
        Statement s = c.createStatement()) {
      s.execute(resolved);
    }
  }

  private FluentConfiguration flyway() {
    // Same locations/config as TenantProvisioningService.runTenantMigrations.
    return Flyway.configure()
        .dataSource(migrationDataSource)
        .locations("classpath:db/migration/tenant")
        .schemas(SCRATCH_SCHEMA)
        .baselineOnMigrate(false);
  }
}
