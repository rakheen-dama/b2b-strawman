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
 * Tenant {@code V39__d135_court_date_outcome_before_outcome} (D-135(c)): {@code
 * court_dates.outcome_before_outcome text NULL} — the outcome text a court date had when its
 * outcome was recorded (the "Postponed: reason" of a postponed original), which a reopen restores.
 * Outcomes recorded before V39 are backfilled only where the audit trail proves that text: a HEARD
 * row reopenable to POSTPONED with exactly one {@code court_date.postponed} event whose {@code
 * reason} is not blank, and no {@code court_date.reopened} event (a reopen before V39 cleared the
 * outcome, so a later outcome replaced nothing provable). Everything else stays NULL, and the
 * reopen then clears the outcome as before.
 *
 * <p>A scratch schema is migrated to V38, seeded, then migrated to V39.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class V39CourtDateOutcomeBeforeOutcomeTest {

  // Never provisioned or mapped — only names the scratch schema.
  private static final String SCRATCH_SCHEMA =
      SchemaNameGenerator.generateSchemaName("org_v39_court_date_outcome_before_outcome_scratch");

  private static final String ROLE = "00000000-0000-0000-0000-00000000d140";
  private static final String MEMBER = "00000000-0000-0000-0000-00000000d141";
  private static final String CUSTOMER = "00000000-0000-0000-0000-00000000d142";
  private static final String PROJECT = "00000000-0000-0000-0000-00000000d143";

  /** HEARD from POSTPONED, one postpone with a reason → "Postponed: Counsel unavailable". */
  private static final String WITH_REASON = "00000000-0000-0000-0000-0000000d1401";

  /** HEARD from POSTPONED, the postpone had an empty reason (no outcome written) → NULL. */
  private static final String EMPTY_REASON = "00000000-0000-0000-0000-0000000d1402";

  /** HEARD from POSTPONED, whitespace-only reason (Java isBlank: no outcome written) → NULL. */
  private static final String BLANK_REASON = "00000000-0000-0000-0000-0000000d1403";

  /** HEARD from POSTPONED, postpone with a reason, then reopened before V39 (cleared) → NULL. */
  private static final String REOPENED_BEFORE = "00000000-0000-0000-0000-0000000d1404";

  /** HEARD from POSTPONED, the postpone event purged → NULL. */
  private static final String NO_POSTPONE_EVENT = "00000000-0000-0000-0000-0000000d1405";

  /** HEARD from SCHEDULED → NULL (it had no outcome before the outcome). */
  private static final String FROM_SCHEDULED = "00000000-0000-0000-0000-0000000d1406";

  /** HEARD, prior status unknown (V38 left NULL) with a postpone event → NULL (not reopenable). */
  private static final String UNKNOWN_PRIOR = "00000000-0000-0000-0000-0000000d1407";

  /** POSTPONED (no outcome recorded) → untouched, NULL. */
  private static final String STILL_POSTPONED = "00000000-0000-0000-0000-0000000d1408";

  /** Reason with a quote and a colon, kept verbatim. */
  private static final String VERBATIM_REASON = "00000000-0000-0000-0000-0000000d1409";

  private final DataSource migrationDataSource;

  @Autowired
  V39CourtDateOutcomeBeforeOutcomeTest(
      @Qualifier("migrationDataSource") DataSource migrationDataSource) {
    this.migrationDataSource = migrationDataSource;
  }

  @BeforeAll
  void migrateScratchSchemaFromV38() throws Exception {
    exec("DROP SCHEMA IF EXISTS \"%s\" CASCADE");
    exec("CREATE SCHEMA \"%s\"");
    flyway().target(MigrationVersion.fromVersion("38")).load().migrate();

    StringBuilder seed = new StringBuilder();
    seed.append(
        """
        INSERT INTO "%s".org_roles (id, name, slug) VALUES ('%ROLE%', 'Owner', 'v39-owner');
        INSERT INTO "%s".members (id, clerk_user_id, email, org_role_id)
          VALUES ('%MEMBER%', 'user_v39', 'v39@test.com', '%ROLE%');
        INSERT INTO "%s".customers (id, name, email, created_by)
          VALUES ('%CUSTOMER%', 'V39 Client', 'v39-client@test.com', '%MEMBER%');
        INSERT INTO "%s".projects (id, name, created_by, customer_id)
          VALUES ('%PROJECT%', 'V39 Matter', '%MEMBER%', '%CUSTOMER%');
        """);
    // id -> {status, status_before_outcome}
    Map<String, String[]> rows = new LinkedHashMap<>();
    rows.put(WITH_REASON, new String[] {"HEARD", "'POSTPONED'"});
    rows.put(EMPTY_REASON, new String[] {"HEARD", "'POSTPONED'"});
    rows.put(BLANK_REASON, new String[] {"HEARD", "'POSTPONED'"});
    rows.put(REOPENED_BEFORE, new String[] {"HEARD", "'POSTPONED'"});
    rows.put(NO_POSTPONE_EVENT, new String[] {"HEARD", "'POSTPONED'"});
    rows.put(FROM_SCHEDULED, new String[] {"HEARD", "'SCHEDULED'"});
    rows.put(UNKNOWN_PRIOR, new String[] {"HEARD", "NULL"});
    rows.put(STILL_POSTPONED, new String[] {"POSTPONED", "NULL"});
    rows.put(VERBATIM_REASON, new String[] {"HEARD", "'POSTPONED'"});
    rows.forEach(
        (id, v) ->
            seed.append(
                """
                INSERT INTO "%%s".court_dates (id, project_id, customer_id, date_type,
                  scheduled_date, court_name, status, outcome, status_before_outcome, created_by)
                VALUES ('%s', '%%PROJECT%%', '%%CUSTOMER%%', 'HEARING', DATE '2026-11-02',
                  'V39 Court', '%s', 'Judgment granted', %s, '%%MEMBER%%');
                """
                    .formatted(id, v[0], v[1])));
    seed.append(postponed(WITH_REASON, "Counsel unavailable"));
    seed.append(postponed(EMPTY_REASON, ""));
    seed.append(postponed(BLANK_REASON, "   "));
    seed.append(postponed(REOPENED_BEFORE, "Roll full"));
    seed.append(audit("court_date.reopened", REOPENED_BEFORE, "{}", 4));
    seed.append(postponed(UNKNOWN_PRIOR, "Roll full"));
    seed.append(postponed(STILL_POSTPONED, "Roll full"));
    seed.append(postponed(VERBATIM_REASON, "Judge''s roll: full"));
    exec(seed.toString());

    flyway().target(MigrationVersion.fromVersion("39")).load().migrate();
  }

  @AfterAll
  void dropScratchSchema() throws Exception {
    exec("DROP SCHEMA IF EXISTS \"%s\" CASCADE");
  }

  @Test
  void outcomeBeforeOutcomeIsANullableTextWithoutDefault() throws Exception {
    assertThat(
            queryString(
                """
                SELECT data_type || ':' || is_nullable || ':' || coalesce(column_default, 'none')
                FROM information_schema.columns
                WHERE table_schema = '%s' AND table_name = 'court_dates'
                  AND column_name = 'outcome_before_outcome'
                """))
        .isEqualTo("text:YES:none");
  }

  @Test
  void backfillRestoresOnlyAPostponeReasonTheAuditTrailProves() throws Exception {
    assertThat(outcomeBeforeOutcome(WITH_REASON)).isEqualTo("Postponed: Counsel unavailable");
    assertThat(outcomeBeforeOutcome(VERBATIM_REASON)).isEqualTo("Postponed: Judge's roll: full");
    assertThat(outcomeBeforeOutcome(EMPTY_REASON)).isEqualTo("NULL");
    assertThat(outcomeBeforeOutcome(BLANK_REASON)).isEqualTo("NULL");
    assertThat(outcomeBeforeOutcome(REOPENED_BEFORE)).isEqualTo("NULL");
    assertThat(outcomeBeforeOutcome(NO_POSTPONE_EVENT)).isEqualTo("NULL");
  }

  @Test
  void rowsNotReopenableToPostponedAreLeftAlone() throws Exception {
    assertThat(outcomeBeforeOutcome(FROM_SCHEDULED)).isEqualTo("NULL");
    assertThat(outcomeBeforeOutcome(UNKNOWN_PRIOR)).isEqualTo("NULL");
    assertThat(outcomeBeforeOutcome(STILL_POSTPONED)).isEqualTo("NULL");
    // The recorded outcome itself is never touched.
    assertThat(
            queryString(
                "SELECT string_agg(DISTINCT outcome, ',') FROM \"%s\".court_dates"
                    + " WHERE project_id = '"
                    + PROJECT
                    + "'"))
        .isEqualTo("Judgment granted");
  }

  /** Re-running the whole V39 body changes nothing; a second migrate to V39 executes nothing. */
  @Test
  void reRunningTheV39BodyIsANoOp() throws Exception {
    String v39 =
        new String(
            getClass()
                .getResourceAsStream(
                    "/db/migration/tenant/V39__d135_court_date_outcome_before_outcome.sql")
                .readAllBytes(),
            StandardCharsets.UTF_8);
    String before = snapshot();
    try (Connection c = migrationDataSource.getConnection();
        Statement s = c.createStatement()) {
      try {
        s.execute("SET search_path TO \"%s\"".formatted(SCRATCH_SCHEMA));
        s.execute(v39);
      } finally {
        s.execute("RESET search_path"); // pooled connection — leave it as found
      }
    }

    assertThat(snapshot()).isEqualTo(before);
    assertThat(
            flyway().target(MigrationVersion.fromVersion("39")).load().migrate().migrationsExecuted)
        .isZero();
  }

  // ── helpers ──

  private static String postponed(String entityId, String reason) {
    return audit(
        "court_date.postponed",
        entityId,
        "{\"new_date\": \"2026-12-01\", \"reason\": \""
            + reason
            + "\", \"new_entry_id\": \"00000000-0000-0000-0000-0000000d14ff\"}",
        2);
  }

  private static String audit(String eventType, String entityId, String details, int minute) {
    return """
        INSERT INTO "%%s".audit_events (event_type, entity_type, entity_id, source, details,
          occurred_at)
        VALUES ('%s', 'court_date', '%s', 'API', '%s'::jsonb,
          TIMESTAMPTZ '2026-11-01 08:00:00+00' + INTERVAL '%d minutes');
        """
        .formatted(eventType, entityId, details, minute);
  }

  private String outcomeBeforeOutcome(String id) throws Exception {
    return queryString(
        "SELECT coalesce(outcome_before_outcome, 'NULL') FROM \"%s\".court_dates WHERE id = '"
            + id
            + "'");
  }

  private String snapshot() throws Exception {
    return queryString(
        "SELECT string_agg(id || '=' || coalesce(outcome_before_outcome, 'NULL') || '/' || xmin,"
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
