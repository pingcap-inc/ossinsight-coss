package com.pingcap.ossinsightcoss.util;

import com.pingcap.ossinsightcoss.dao.COSSInvestBean;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

public final class FundingReconciliation {
    private static final String COLUMNS = "company, repository, stage, round_size, `year`, "
            + "`month`, lead_investor, has_repo, has_github, github_name, `date`, link";

    private FundingReconciliation() {}

    public static void run(String[] args) throws Exception {
        if (args.length != 4 || !(args[1].equals("plan") || args[1].equals("apply"))) {
            throw new IllegalArgumentException("Usage: reconcile-funding plan|apply BEFORE.csv AFTER.csv");
        }
        var before = load(Path.of(args[2]));
        var after = load(Path.of(args[3]));
        String database = required("COSS_DB_NAME");
        if (!database.matches("[A-Za-z0-9_]+")) {
            throw new IllegalArgumentException("Invalid database name");
        }
        int port = Integer.parseInt(System.getenv().getOrDefault("COSS_DB_PORT", "4000"));
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid database port");
        String url = "jdbc:" + new URI("mysql", null, required("COSS_DB_HOST"), port, "/" + database,
                null, null).toASCIIString();
        Properties properties = new Properties();
        properties.setProperty("sslMode", "VERIFY_IDENTITY");
        properties.setProperty("user", required("COSS_DB_USERNAME"));
        properties.setProperty("password", required("COSS_DB_PASSWORD"));
        try (Connection db = DriverManager.getConnection(url, properties)) {
            var changes = reconcile(db, before, after, args[1].equals("apply"));
            changes.forEach((id, action) -> System.out.printf("funding_reconciliation mode=%s action=%s id=%d%n",
                    args[1], action, id));
            System.out.printf("funding_reconciliation mode=%s changes=%d%n", args[1], changes.size());
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Set " + name);
        return value;
    }

    static Map<Integer, List<?>> load(Path source) throws IOException {
        Map<Integer, List<?>> rows = new TreeMap<>();
        try (var reader = Files.newBufferedReader(source, StandardCharsets.UTF_8)) {
            for (COSSInvestBean bean : ConvertUtil.parseDataset(reader)) {
                rows.put(bean.getId(), List.of(bean.getCompany(), bean.getRepository(), bean.getStage().name(),
                        bean.getRoundSize().setScale(2), bean.getYear().getValue(), bean.getMonth(),
                        bean.getLeadInvestor(), bean.getHasRepo() ? 1 : 0, bean.getHasGithub() ? 1 : 0,
                        bean.getGithubName(), LocalDateTime.ofInstant(bean.getDate().toInstant(), ZoneId.systemDefault()),
                        bean.getLink()));
            }
        }
        return rows;
    }

    // Use a fresh connection. A plan reads a snapshot. An apply locks changed IDs in order
    // and rolls the entire batch back if the live database disagrees with the reviewed source.
    static Map<Integer, String> reconcile(Connection db, Map<Integer, List<?>> before,
            Map<Integer, List<?>> after, boolean apply) throws SQLException {
        db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        db.setAutoCommit(false);
        var ids = new TreeSet<>(before.keySet());
        ids.addAll(after.keySet());
        Map<Integer, String> changes = new LinkedHashMap<>();
        try {
            for (int id : ids) {
                var old = before.get(id);
                var next = after.get(id);
                if (Objects.equals(old, next)) continue;
                var live = current(db, id, apply);
                if (Objects.equals(live, next)) continue;
                if (!Objects.equals(live, old)) {
                    throw new SQLException("Funding row differs from reviewed source at ID " + id);
                }
                String action = next == null ? "withdraw" : old == null ? "insert" : "correct";
                if (apply) write(db, id, action, next);
                changes.put(id, action);
            }
            if (apply) db.commit();
            else db.rollback();
            return changes;
        } catch (SQLException | RuntimeException e) {
            db.rollback();
            throw e;
        }
    }

    private static List<?> current(Connection db, int id, boolean lock) throws SQLException {
        String query = "SELECT " + COLUMNS + " FROM coss_invest WHERE id=?" + (lock ? " FOR UPDATE" : "");
        try (var statement = db.prepareStatement(query)) {
            statement.setInt(1, id);
            try (var row = statement.executeQuery()) {
                if (!row.next()) return null;
                return Arrays.asList(row.getString(1), row.getString(2), row.getString(3), row.getBigDecimal(4),
                        row.getObject(5, Integer.class), row.getObject(6, Integer.class), row.getString(7),
                        row.getObject(8, Integer.class), row.getObject(9, Integer.class), row.getString(10),
                        row.getObject(11, LocalDateTime.class), row.getString(12));
            }
        }
    }

    private static void write(Connection db, int id, String action, List<?> values) throws SQLException {
        String sql = switch (action) {
            case "withdraw" -> "DELETE FROM coss_invest WHERE id=?";
            case "insert" -> "INSERT INTO coss_invest (" + COLUMNS + ", id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)";
            case "correct" -> "UPDATE coss_invest SET company=?, repository=?, stage=?, round_size=?, "
                    + "`year`=?, `month`=?, lead_investor=?, has_repo=?, has_github=?, github_name=?, `date`=?, link=? WHERE id=?";
            default -> throw new IllegalArgumentException("Unknown reconciliation operation");
        };
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            int index = 1;
            if (values != null) {
                for (Object value : values) statement.setObject(index++, value);
            }
            statement.setInt(index, id);
            if (statement.executeUpdate() != 1) throw new SQLException("Unexpected affected count at ID " + id);
        }
    }
}
