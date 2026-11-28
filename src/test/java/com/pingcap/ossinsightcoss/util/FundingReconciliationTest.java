package com.pingcap.ossinsightcoss.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "COSS_RECONCILE_TEST_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/test[?].*")
class FundingReconciliationTest {
    @TempDir Path files;
    final String catalog = "reconcile_test_" + UUID.randomUUID().toString().replace("-", "");
    final String url = System.getenv("COSS_RECONCILE_TEST_URL");

    @BeforeEach
    void createFixture() throws Exception {
        try (var db = DriverManager.getConnection(url, "root", ""); var sql = db.createStatement()) {
            sql.execute("CREATE DATABASE " + catalog);
            sql.execute("CREATE TABLE " + catalog + ".coss_invest(id INT PRIMARY KEY, company VARCHAR(255), repository VARCHAR(255), "
                    + "stage ENUM('Seed','A'), round_size DECIMAL(10,2), `year` YEAR, `month` INT, "
                    + "lead_investor VARCHAR(255), has_repo TINYINT(1), has_github TINYINT(1), "
                    + "github_name VARCHAR(255), `date` DATETIME, link VARCHAR(1024))");
        }
    }

    @AfterEach
    void removeFixture() throws Exception {
        try (var db = DriverManager.getConnection(url, "root", ""); var sql = db.createStatement()) {
            sql.execute("DROP DATABASE IF EXISTS " + catalog);
        }
    }

    Connection connection() throws SQLException {
        return DriverManager.getConnection(url.replace("/test?", "/" + catalog + "?"), "root", "");
    }

    Map<Integer, List<?>> dataset(String... companies) throws Exception {
        var csv = files.resolve(UUID.randomUUID() + ".csv");
        var data = new StringBuilder("id,company,repository,stage,round_size,year,month,lead_investor,has_repo,has_github,github_name,date,link\n");
        for (int i = 0; i < companies.length; i++) {
            if (companies[i] != null) data.append(i + 1).append(',').append(companies[i])
                    .append(",sample/repo,Seed,1.00,2025,1,investor,1,1,sample/repo,2025-01-02 08:15:00,https://example.org\n");
        }
        Files.writeString(csv, data.toString());
        return FundingReconciliation.load(csv);
    }

    Map<Integer, String> run(Map<Integer, List<?>> before, Map<Integer, List<?>> after, boolean apply) throws Exception {
        try (var db = connection()) {
            return FundingReconciliation.reconcile(db, before, after, apply);
        }
    }

    @Test
    void plansCorrectsWithdrawsAndRetriesWithoutChangingUnmanagedRows() throws Exception {
        var before = dataset("A", "B", "C");
        var after = dataset("A", "Corrected", null, "New");
        run(Map.of(), before, true);
        try (var db = connection(); var sql = db.createStatement()) {
            sql.executeUpdate("INSERT INTO coss_invest(id, company) VALUES (99, 'separate source')");
        }
        var changes = Map.of(2, "correct", 3, "withdraw", 4, "insert");
        assertEquals(changes, run(before, after, false));
        assertEquals(changes, run(before, after, true));
        assertTrue(run(before, after, true).isEmpty());
        try (var db = connection(); var sql = db.createStatement();
                var rows = sql.executeQuery("SELECT id, company FROM coss_invest ORDER BY id")) {
            Map<Integer, String> actual = new TreeMap<>();
            while (rows.next()) actual.put(rows.getInt(1), rows.getString(2));
            assertEquals(Map.of(1, "A", 2, "Corrected", 4, "New", 99, "separate source"), actual);
        }
        assertEquals(Map.of(2, "correct", 3, "insert", 4, "withdraw"), run(after, before, true));
    }

    @Test
    void conflictRollsBackEarlierCorrectionAndProtectsCollidingId() throws Exception {
        var before = dataset("A", "B");
        var after = dataset("Updated", "B", "Incoming");
        run(Map.of(), before, true);
        try (var db = connection(); var sql = db.createStatement()) {
            sql.executeUpdate("INSERT INTO coss_invest(id, company) VALUES (3, 'unmanaged')");
        }
        assertThrows(SQLException.class, () -> run(before, after, true));
        try (var db = connection(); var sql = db.createStatement();
                var rows = sql.executeQuery("SELECT company FROM coss_invest WHERE id=1")) {
            assertTrue(rows.next());
            assertEquals("A", rows.getString(1));
        }
        assertThrows(SQLException.class, () -> run(before, after, false));
    }
}
