package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.SchemaNameGenerator;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;

/**
 * RG-b (founder 2026-12-05, P-1 reversed): tenant {@code V42} lets {@code trust_firm_monthly_lists}
 * hold a list stored with the entries recorded between the accounts' locks. It adds {@code
 * late_entries} ({@code jsonb}, not null, default {@code []}: a list stored before has none) and
 * replaces {@code CHECK (difference = 0)} with {@code CHECK (difference = 0 OR late entries)}: the
 * locked lists' difference may be non-zero only when late entries explain it; totals that do not
 * tie with no late entry are still refused (the hook stores nothing then; the CHECK is the
 * backstop).
 *
 * <p>A scratch tenant schema is migrated to V41, seeded with a member and a stored list, then
 * migrated to V42 — pinned so a later migration cannot change these expectations.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustFirmMonthlyListLateEntriesMigrationTest {

  /** The late-entries migration (pinned, not "latest"). */
  private static final String MIGRATION_VERSION = "42";

  private static final String MIGRATION_FILE =
      "db/migration/tenant/V42__rg_b_trust_firm_monthly_list_late_entries.sql";

  private static final String CHECK_VIOLATION = "23514";

  // Never provisioned or mapped — only names the scratch schema.
  private static final String SCRATCH_SCHEMA =
      SchemaNameGenerator.generateSchemaName("org_trust_firm_list_late_entries_scratch");

  /** Placeholders — none is a prefix of another. */
  private static final Map<String, String> IDS = new LinkedHashMap<>();

  static {
    IDS.put("%owner", "00000000-0000-0000-0000-000000000001");
    IDS.put("%before", "00000000-0000-0000-0000-0000000000b1");
  }

  private static final String LATE_ENTRY =
      "[{\"trustAccountId\":\"00000000-0000-0000-0000-0000000000a1\",\"cashbookEffect\":-600.00}]";

  private final DataSource migrationDataSource;

  @Autowired
  TrustFirmMonthlyListLateEntriesMigrationTest(
      @Qualifier("migrationDataSource") DataSource migrationDataSource) {
    this.migrationDataSource = migrationDataSource;
  }

  @BeforeAll
  void migrateScratchSchemaFromV41() throws Exception {
    exec("DROP SCHEMA IF EXISTS \"%s\" CASCADE");
    exec("CREATE SCHEMA \"%s\"");
    tenantFlyway().target(MigrationVersion.fromVersion("41")).load().migrate();
    exec(
        """
        INSERT INTO "%s".members (id, clerk_user_id, email, org_role_id)
        SELECT '%owner', 'user_tfmlle', 'tfmlle@test.com', id FROM "%s".org_roles WHERE slug = 'owner';
        """);
    // A list stored before V42 (tied, as V41 required)
    exec(
        """
        INSERT INTO "%s".trust_firm_monthly_lists (id, period_end, accounts, lines, creditor_total,
            bank_total, investment_account_total, difference, locked_by, locked_at)
        VALUES ('%before', DATE '2026-01-31', '[]'::jsonb, '[]'::jsonb, 100.00, 100.00, 0.00, 0.00,
                '%owner', now())
        """);
    tenantFlyway().target(MigrationVersion.fromVersion(MIGRATION_VERSION)).load().migrate();
  }

  @AfterAll
  void dropScratch() throws Exception {
    exec("DROP SCHEMA IF EXISTS \"%s\" CASCADE");
  }

  @Test
  void lateEntriesIsAJsonbColumn_notNull_defaultEmpty_andAListStoredBeforeHasNone()
      throws Exception {
    assertThat(
            text(
                "SELECT data_type || '|' || is_nullable || '|' || column_default"
                    + " FROM information_schema.columns WHERE table_schema = '%s'"
                    + " AND table_name = 'trust_firm_monthly_lists'"
                    + " AND column_name = 'late_entries'"))
        .isEqualTo("jsonb|NO|'[]'::jsonb");
    assertThat(
            text(
                "SELECT late_entries::text FROM \"%s\".trust_firm_monthly_lists"
                    + " WHERE id = '%before'"))
        .isEqualTo("[]");
  }

  @Test
  void theBalancedCheckIsReplaced_byBalancedOrLateEntries() throws Exception {
    assertThat(
            texts(
                "SELECT c.conname FROM pg_constraint c JOIN pg_namespace n ON n.oid ="
                    + " c.connamespace WHERE n.nspname = '%s'"
                    + " AND c.conname = 'chk_trust_firm_monthly_list_balanced'"))
        .isEmpty();
    assertThat(constraintDef("chk_trust_firm_monthly_list_balanced_or_late"))
        .contains("difference = ")
        .contains("jsonb_array_length(late_entries) > 0");
  }

  @Test
  void aNonZeroDifference_isAcceptedOnlyWithLateEntries() throws Exception {
    // Totals that do not tie and no late entry: still refused (the backstop)
    assertRefused(list("2026-03-31", "-600.00", null), "balanced_or_late");
    assertRefused(list("2026-03-31", "-600.00", "[]"), "balanced_or_late");
    // With late entries: stored, whatever the locked lists' difference
    exec(list("2026-03-31", "-600.00", LATE_ENTRY));
    exec(list("2026-04-30", "0.00", LATE_ENTRY));
    // Tied with none: as before
    exec(list("2026-05-31", "0.00", null));
    assertThat(
            texts(
                "SELECT period_end || '|' || difference || '|' || jsonb_array_length(late_entries)"
                    + " FROM \"%s\".trust_firm_monthly_lists WHERE id <> '%before'"
                    + " ORDER BY period_end"))
        .containsExactly("2026-03-31|-600.00|1", "2026-04-30|0.00|1", "2026-05-31|0.00|0");
    exec("DELETE FROM \"%s\".trust_firm_monthly_lists WHERE id <> '%before'");
  }

  @Test
  void runningTheMigrationBodyTwice_isANoOp() throws Exception {
    var before = fingerprint();
    for (int run = 0; run < 2; run++) {
      runBody();
    }
    assertThat(fingerprint()).isEqualTo(before);
  }

  // --- helpers ---

  /** A firm-wide list row on {@code periodEnd}; {@code lateEntries} null: the column default. */
  private static String list(String periodEnd, String difference, String lateEntries) {
    var column = lateEntries == null ? "" : ", late_entries";
    var value = lateEntries == null ? "" : ", '" + lateEntries + "'::jsonb";
    return """
        INSERT INTO "%%s".trust_firm_monthly_lists (period_end, accounts, lines, creditor_total,
            bank_total, investment_account_total, difference, locked_by, locked_at%3$s)
        VALUES (DATE '%1$s', '[]'::jsonb, '[]'::jsonb, 100.00, 100.00, 0.00, %2$s, '%%owner',
                now()%4$s)
        """
        .formatted(periodEnd, difference, column, value);
  }

  private void assertRefused(String sql, String constraintFragment) {
    assertThatThrownBy(() -> exec(sql))
        .as("refused: %s", sql)
        .isInstanceOfSatisfying(
            SQLException.class,
            e -> {
              assertThat(e.getSQLState()).isEqualTo(CHECK_VIOLATION);
              assertThat(e.getMessage()).contains(constraintFragment);
            });
  }

  private void runBody() throws Exception {
    var body =
        new String(
            new ClassPathResource(MIGRATION_FILE).getInputStream().readAllBytes(),
            StandardCharsets.UTF_8);
    try (Connection c = migrationDataSource.getConnection()) {
      c.setAutoCommit(false);
      try (Statement s = c.createStatement()) {
        // SET LOCAL: the search_path reverts at commit, so the pooled connection is unaffected.
        s.execute("SET LOCAL search_path TO \"" + SCRATCH_SCHEMA + "\"");
        s.execute(body);
        c.commit();
      } catch (SQLException e) {
        c.rollback();
        throw e;
      } finally {
        c.setAutoCommit(true);
      }
    }
  }

  private String constraintDef(String name) throws Exception {
    return text(
        "SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c"
            + " JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname = '%s'"
            + " AND c.conname = '"
            + name
            + "'");
  }

  /** The table's columns, constraints and indexes, and its rows — what a second run must keep. */
  private List<String> fingerprint() throws Exception {
    var rows = new ArrayList<String>();
    rows.addAll(
        texts(
            "SELECT column_name || '|' || data_type || '|' || is_nullable || '|'"
                + " || COALESCE(column_default, '-') FROM information_schema.columns"
                + " WHERE table_schema = '%s' AND table_name = 'trust_firm_monthly_lists'"
                + " ORDER BY column_name"));
    rows.addAll(
        texts(
            "SELECT c.conname || '|' || pg_get_constraintdef(c.oid) FROM pg_constraint c"
                + " JOIN pg_namespace n ON n.oid = c.connamespace JOIN pg_class t"
                + " ON t.oid = c.conrelid WHERE n.nspname = '%s'"
                + " AND t.relname = 'trust_firm_monthly_lists' ORDER BY c.conname"));
    rows.addAll(
        texts(
            "SELECT id || '|' || late_entries::text FROM \"%s\".trust_firm_monthly_lists"
                + " ORDER BY id"));
    return rows;
  }

  private String text(String sql) throws Exception {
    var rows = texts(sql);
    assertThat(rows).as("one row from %s", sql).hasSize(1);
    return rows.getFirst();
  }

  /** Every row of {@code sql}, its columns joined with {@code |} (NULL as "NULL"). */
  private List<String> texts(String sql) throws Exception {
    var rows = new ArrayList<String>();
    try (Connection c = migrationDataSource.getConnection();
        Statement s = c.createStatement();
        ResultSet rs = s.executeQuery(resolve(sql))) {
      int columns = rs.getMetaData().getColumnCount();
      while (rs.next()) {
        var values = new ArrayList<String>();
        for (int i = 1; i <= columns; i++) {
          var value = rs.getString(i);
          values.add(value == null ? "NULL" : value);
        }
        rows.add(String.join("|", values));
      }
    }
    return rows;
  }

  private void exec(String sql) throws Exception {
    try (Connection c = migrationDataSource.getConnection();
        Statement s = c.createStatement()) {
      s.execute(resolve(sql));
    }
  }

  /** Replaces the id placeholders, then {@code %s} with the scratch schema. */
  private static String resolve(String sql) {
    var resolved = sql;
    for (var entry : IDS.entrySet()) {
      resolved = resolved.replace(entry.getKey(), entry.getValue());
    }
    return resolved.replace("%s", SCRATCH_SCHEMA);
  }

  private FluentConfiguration tenantFlyway() {
    // Same locations/config as TenantProvisioningService.runTenantMigrations.
    return Flyway.configure()
        .dataSource(migrationDataSource)
        .locations("classpath:db/migration/tenant")
        .schemas(SCRATCH_SCHEMA)
        .baselineOnMigrate(false);
  }
}
