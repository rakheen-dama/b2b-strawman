package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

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
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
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
 * Phase 95 slice 678A (task 678.4, ADR-404, §20.7.2): tenant {@code V40} clears the primary flags
 * the old index allowed — a closed account's, an investment account's, and every ACTIVE banking
 * primary but the earliest opened — then makes one primary per firm a database rule. Two scratch
 * schemas are walked from V39 (the old index holds one GENERAL primary per schema, closed or not,
 * so the closed-GENERAL and the active-GENERAL cases cannot share one), pinned to V40.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class V40DataFixIntegrationTest {

  private static final String BEFORE = "39";
  private static final String VERSION = "40";
  private static final String MIGRATION_FILE =
      "db/migration/tenant/V40__phase95_trust_primary_active_banking.sql";
  private static final String CHECK_VIOLATION = "23514";
  private static final String UNIQUE_VIOLATION = "23505";

  // Never provisioned or mapped — they only name the scratch schemas.
  private static final String CLOSED_AND_INVESTMENT =
      SchemaNameGenerator.generateSchemaName("org_v40_closed_and_investment_scratch");
  private static final String TWO_ACTIVE =
      SchemaNameGenerator.generateSchemaName("org_v40_two_active_scratch");
  private static final String SAME_DATE =
      SchemaNameGenerator.generateSchemaName("org_v40_same_date_scratch");
  private static final List<String> SCHEMAS = List.of(CLOSED_AND_INVESTMENT, TWO_ACTIVE, SAME_DATE);

  private final DataSource migrationDataSource;

  @Autowired
  V40DataFixIntegrationTest(@Qualifier("migrationDataSource") DataSource migrationDataSource) {
    this.migrationDataSource = migrationDataSource;
  }

  @BeforeAll
  void migrateScratchSchemasFromV39() throws Exception {
    for (var schema : SCHEMAS) {
      exec("DROP SCHEMA IF EXISTS \"%s\" CASCADE".formatted(schema));
      exec("CREATE SCHEMA \"%s\"".formatted(schema));
      flyway(schema, BEFORE).migrate();
    }
    // 1. A closed GENERAL primary, an investment primary, and an open account that is not primary
    exec(
        """
        INSERT INTO "%s".trust_accounts (id, account_name, bank_name, branch_code, account_number,
            account_type, is_primary, status, opened_date, closed_date, investment_basis)
        VALUES ('00000000-0000-0000-0000-0000000000a1', 'Closed primary', 'FNB', '250655', '62000000001',
                'GENERAL', true, 'CLOSED', DATE '2024-01-01', DATE '2025-06-30', NULL),
               ('00000000-0000-0000-0000-0000000000a2', 'Investment primary', 'FNB', '250655',
                '62000000002', 'INVESTMENT', true, 'ACTIVE', DATE '2024-01-01', NULL,
                'FIRM_DISCRETION'),
               ('00000000-0000-0000-0000-0000000000a3', 'Open, not primary', 'FNB', '250655',
                '62000000003', 'GENERAL', false, 'ACTIVE', DATE '2025-07-01', NULL, NULL)
        """
            .formatted(CLOSED_AND_INVESTMENT));
    // 2. Two ACTIVE banking primaries: the old index ignores SECTION_86
    exec(
        """
        INSERT INTO "%s".trust_accounts (id, account_name, bank_name, branch_code, account_number,
            account_type, is_primary, status, opened_date)
        VALUES ('00000000-0000-0000-0000-0000000000b1', 'General, opened later', 'FNB', '250655',
                '62000000011', 'GENERAL', true, 'ACTIVE', DATE '2025-03-01'),
               ('00000000-0000-0000-0000-0000000000b2', 'Section 86, opened first', 'FNB', '250655',
                '62000000012', 'SECTION_86', true, 'ACTIVE', DATE '2025-01-01')
        """
            .formatted(TWO_ACTIVE));
    // 3. Two SECTION_86 primaries opened on one day: the lower id is kept
    exec(
        """
        INSERT INTO "%s".trust_accounts (id, account_name, bank_name, branch_code, account_number,
            account_type, is_primary, status, opened_date)
        VALUES ('00000000-0000-0000-0000-0000000000c2', 'Same day, higher id', 'FNB', '250655',
                '62000000021', 'SECTION_86', true, 'ACTIVE', DATE '2025-01-01'),
               ('00000000-0000-0000-0000-0000000000c1', 'Same day, lower id', 'FNB', '250655',
                '62000000022', 'SECTION_86', true, 'ACTIVE', DATE '2025-01-01')
        """
            .formatted(SAME_DATE));
    for (var schema : SCHEMAS) {
      flyway(schema, VERSION).migrate();
    }
  }

  @AfterAll
  void dropScratch() throws Exception {
    for (var schema : SCHEMAS) {
      exec("DROP SCHEMA IF EXISTS \"%s\" CASCADE".formatted(schema));
    }
  }

  @Test
  void closedAndInvestmentPrimaries_areCleared_andNobodyIsPromoted() throws Exception {
    assertThat(accounts(CLOSED_AND_INVESTMENT))
        .containsExactly(
            "Closed primary|f|CLOSED", "Investment primary|f|ACTIVE", "Open, not primary|f|ACTIVE");
  }

  @Test
  void ofTwoActiveBankingPrimaries_theEarliestOpenedIsKept() throws Exception {
    assertThat(accounts(TWO_ACTIVE))
        .containsExactly("General, opened later|f|ACTIVE", "Section 86, opened first|t|ACTIVE");
  }

  @Test
  void ofTwoOpenedOnOneDay_theLowerIdIsKept() throws Exception {
    assertThat(accounts(SAME_DATE))
        .containsExactly("Same day, higher id|f|ACTIVE", "Same day, lower id|t|ACTIVE");
  }

  @Test
  void theDefaultIsFalse_andTheOldIndexIsReplaced() throws Exception {
    for (var schema : SCHEMAS) {
      assertThat(
              texts(
                  ("SELECT column_default FROM information_schema.columns WHERE table_schema = '%s'"
                          + " AND table_name = 'trust_accounts' AND column_name = 'is_primary'")
                      .formatted(schema)))
          .containsExactly("false");
      assertThat(
              texts(
                  ("SELECT indexname FROM pg_indexes WHERE schemaname = '%s' AND indexname IN"
                          + " ('idx_trust_accounts_primary_general',"
                          + " 'uq_trust_accounts_one_primary')")
                      .formatted(schema)))
          .containsExactly("uq_trust_accounts_one_primary");
    }
  }

  @Test
  void theDatabaseRefusesAnInvestmentOrClosedPrimary_andASecondPrimary() {
    var insert =
        "INSERT INTO \""
            + TWO_ACTIVE
            + "\".trust_accounts (account_name, bank_name, branch_code, account_number,"
            + " account_type, is_primary, status, opened_date, investment_basis)"
            + " VALUES ('Refused', 'FNB', '250655', '62000000099', %s)";
    assertRefused(
        insert.formatted("'INVESTMENT', true, 'ACTIVE', DATE '2025-01-01', 'FIRM_DISCRETION'"),
        CHECK_VIOLATION,
        "chk_trust_account_primary_banking");
    assertRefused(
        insert.formatted("'GENERAL', true, 'CLOSED', DATE '2025-01-01', NULL"),
        CHECK_VIOLATION,
        "chk_trust_account_primary_banking");
    assertRefused(
        insert.formatted("'GENERAL', true, 'ACTIVE', DATE '2025-01-01', NULL"),
        UNIQUE_VIOLATION,
        "uq_trust_accounts_one_primary");
  }

  @Test
  void runningTheMigrationBodyTwice_isANoOp() throws Exception {
    var body =
        new String(
            new ClassPathResource(MIGRATION_FILE).getInputStream().readAllBytes(),
            StandardCharsets.UTF_8);
    for (var schema : SCHEMAS) {
      var before = fingerprint(schema);
      try (Connection c = migrationDataSource.getConnection()) {
        c.setAutoCommit(false);
        try (Statement s = c.createStatement()) {
          // SET LOCAL: the search_path reverts at commit, so the pooled connection is unaffected.
          s.execute("SET LOCAL search_path TO \"" + schema + "\"");
          s.execute(body);
          c.commit();
        } catch (SQLException e) {
          c.rollback();
          throw e;
        } finally {
          c.setAutoCommit(true);
        }
      }
      assertThat(fingerprint(schema)).isEqualTo(before);
    }
  }

  // --- helpers ---

  private List<String> accounts(String schema) throws Exception {
    return texts(
        ("SELECT account_name, is_primary, status FROM \"%s\".trust_accounts"
                + " ORDER BY account_name COLLATE \"C\"")
            .formatted(schema));
  }

  /** Every account row, and the table's indexes and constraints — what a second run must keep. */
  private List<String> fingerprint(String schema) throws Exception {
    var rows =
        new ArrayList<>(
            texts(
                "SELECT id, is_primary, status, updated_at FROM \"%s\".trust_accounts ORDER BY id"
                    .formatted(schema)));
    rows.addAll(
        texts(
            ("SELECT indexdef FROM pg_indexes WHERE schemaname = '%s'"
                    + " AND tablename = 'trust_accounts' ORDER BY indexname")
                .formatted(schema)));
    rows.addAll(
        texts(
            ("SELECT c.conname FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace"
                    + " WHERE n.nspname = '%s' AND c.conname LIKE 'chk_trust_account%%'"
                    + " ORDER BY c.conname")
                .formatted(schema)));
    return rows;
  }

  private void assertRefused(String sql, String sqlState, String constraint) {
    assertThatThrownBy(() -> exec(sql))
        .as("refused: %s", sql)
        .isInstanceOfSatisfying(
            SQLException.class,
            e -> {
              assertThat(e.getSQLState()).isEqualTo(sqlState);
              assertThat(e.getMessage()).contains(constraint);
            });
  }

  /** Every row of {@code sql}, its columns joined with {@code |}. */
  private List<String> texts(String sql) throws Exception {
    var rows = new ArrayList<String>();
    try (Connection c = migrationDataSource.getConnection();
        Statement s = c.createStatement();
        ResultSet rs = s.executeQuery(sql)) {
      int columns = rs.getMetaData().getColumnCount();
      while (rs.next()) {
        var values = new ArrayList<String>();
        for (int i = 1; i <= columns; i++) {
          values.add(String.valueOf(rs.getString(i)));
        }
        rows.add(String.join("|", values));
      }
    }
    return rows;
  }

  private void exec(String sql) throws Exception {
    try (Connection c = migrationDataSource.getConnection();
        Statement s = c.createStatement()) {
      s.execute(sql);
    }
  }

  private Flyway flyway(String schema, String target) {
    // Same locations/config as TenantProvisioningService.runTenantMigrations.
    return Flyway.configure()
        .dataSource(migrationDataSource)
        .locations("classpath:db/migration/tenant")
        .schemas(schema)
        .baselineOnMigrate(false)
        .target(MigrationVersion.fromVersion(target))
        .load();
  }
}
