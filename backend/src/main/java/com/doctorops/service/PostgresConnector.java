package com.doctorops.service;

import com.doctorops.model.OpsConnection;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * PostgreSQL via plain JDBC. Credentials come from the connection config
 * and are never logged or included in error messages.
 */
@Service
public class PostgresConnector {

    private static final int MAX_ROWS = 500;
    private static final int QUERY_TIMEOUT_SECONDS = 15;

    private Connection open(OpsConnection connection) throws SQLException {
        String jdbcUrl;
        if (connection.getUrl() != null && connection.getUrl().startsWith("jdbc:")) {
            jdbcUrl = connection.getUrl();
        } else {
            String host = connection.getHost() == null ? "localhost" : connection.getHost();
            int port = connection.getPort() == null ? 5432 : connection.getPort();
            String database = connection.getDatabase() == null ? "postgres" : connection.getDatabase();
            jdbcUrl = "jdbc:postgresql://" + host + ":" + port + "/" + database;
        }
        Properties props = new Properties();
        if (connection.getUsername() != null) {
            props.setProperty("user", connection.getUsername());
        }
        if (connection.getPassword() != null) {
            props.setProperty("password", connection.getPassword());
        }
        props.setProperty("connectTimeout", "5");
        props.setProperty("socketTimeout", "20");
        props.setProperty("ApplicationName", "doctorops");
        return DriverManager.getConnection(jdbcUrl, props);
    }

    public void test(OpsConnection connection) throws SQLException {
        try (Connection jdbc = open(connection)) {
            if (!jdbc.isValid(5)) {
                throw new SQLException("PostgreSQL connection is not valid");
            }
        }
    }

    public List<Map<String, Object>> listTables(OpsConnection connection) throws SQLException {
        String sql = "SELECT schemaname, relname, n_live_tup, "
                + "pg_total_relation_size(relid) AS size_bytes "
                + "FROM pg_stat_user_tables ORDER BY n_live_tup DESC LIMIT 200";
        List<Map<String, Object>> tables = new ArrayList<>();
        try (Connection jdbc = open(connection)) {
            jdbc.setReadOnly(true);
            try (PreparedStatement statement = jdbc.prepareStatement(sql);
                 ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> table = new LinkedHashMap<>();
                    table.put("kind", "TABLE");
                    table.put("schema", rs.getString("schemaname"));
                    table.put("name", rs.getString("relname"));
                    table.put("rowEstimate", rs.getLong("n_live_tup"));
                    table.put("sizeBytes", rs.getLong("size_bytes"));
                    tables.add(table);
                }
            }
        }
        return tables;
    }

    /**
     * Executes already-guarded SQL. {@code write} is decided by
     * {@link ReadOnlyGuard}; read executions run in a read-only transaction.
     */
    public Map<String, Object> execute(OpsConnection connection, String sql, boolean write)
            throws SQLException {
        long started = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        try (Connection jdbc = open(connection)) {
            jdbc.setReadOnly(!write);
            try (Statement statement = jdbc.createStatement()) {
                statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
                statement.setMaxRows(MAX_ROWS);
                boolean hasResultSet = statement.execute(sql);
                if (hasResultSet) {
                    try (ResultSet rs = statement.getResultSet()) {
                        ResultSetMetaData meta = rs.getMetaData();
                        List<String> columns = new ArrayList<>();
                        for (int i = 1; i <= meta.getColumnCount(); i++) {
                            columns.add(meta.getColumnLabel(i));
                        }
                        List<Map<String, Object>> rows = new ArrayList<>();
                        while (rs.next()) {
                            Map<String, Object> row = new LinkedHashMap<>();
                            for (int i = 1; i <= meta.getColumnCount(); i++) {
                                row.put(columns.get(i - 1), normalise(rs.getObject(i)));
                            }
                            rows.add(row);
                        }
                        result.put("columns", columns);
                        result.put("rows", rows);
                        result.put("rowCount", rows.size());
                        result.put("affectedRows", null);
                    }
                } else {
                    result.put("columns", List.of());
                    result.put("rows", List.of());
                    result.put("rowCount", 0);
                    result.put("affectedRows", statement.getUpdateCount());
                }
            }
        }
        result.put("executionMs", System.currentTimeMillis() - started);
        return result;
    }

    private Object normalise(Object value) {
        if (value == null || value instanceof Number || value instanceof Boolean
                || value instanceof String) {
            return value;
        }
        if (value instanceof byte[] bytes) {
            return "bytea(" + bytes.length + " bytes)";
        }
        if (value instanceof java.sql.Array array) {
            try {
                return String.valueOf(array.getArray());
            } catch (SQLException e) {
                return String.valueOf(value);
            }
        }
        return String.valueOf(value);
    }
}
