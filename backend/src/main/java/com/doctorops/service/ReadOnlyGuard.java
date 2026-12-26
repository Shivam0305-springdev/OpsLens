package com.doctorops.service;

import com.doctorops.model.Environment;
import com.doctorops.model.OpsConnection;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces the read-only policy for SQL submitted to
 * POST /api/connections/{id}/query.
 *
 * Write statements (INSERT, UPDATE, DELETE, DROP, ALTER, TRUNCATE, and a few
 * close cousins) are rejected unless BOTH hold:
 *   - the connection is not read-only, and
 *   - the caller sent confirmWrite=true.
 * PROD connections therefore always require explicit confirmation, and a
 * read-only connection can never be written to through this API.
 */
@Component
public class ReadOnlyGuard {

    private static final Pattern WRITE_KEYWORD = Pattern.compile(
            "\\b(INSERT|UPDATE|DELETE|DROP|ALTER|TRUNCATE|CREATE|GRANT|REVOKE|MERGE|REPLACE)\\b");
    private static final Pattern SELECT_INTO = Pattern.compile("\\bSELECT\\b.*\\bINTO\\b", Pattern.DOTALL);
    private static final Pattern FIRST_KEYWORD = Pattern.compile("^\\s*\\(?\\s*([A-Za-z]+)");

    /** Returns the detected statement type, e.g. SELECT or UPDATE. */
    public String validate(String sql, OpsConnection connection, boolean confirmWrite) {
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("sql is required");
        }
        String type = statementType(sql);
        if (!isWrite(sql)) {
            return type;
        }
        if (connection.isReadOnly()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Connection '" + connection.getName() + "' is read-only; "
                            + type + " statements are rejected");
        }
        if (!confirmWrite) {
            String env = connection.getEnvironment() == Environment.PROD
                    ? "PROD connection requires confirmWrite=true for " + type + " statements"
                    : type + " statements require confirmWrite=true";
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, env);
        }
        return type;
    }

    public boolean isWrite(String sql) {
        String cleaned = stripLiteralsAndComments(sql).toUpperCase(Locale.ROOT);
        if (WRITE_KEYWORD.matcher(cleaned).find()) {
            return true;
        }
        return SELECT_INTO.matcher(cleaned).find();
    }

    public String statementType(String sql) {
        String cleaned = stripLiteralsAndComments(sql);
        Matcher matcher = FIRST_KEYWORD.matcher(cleaned);
        String first = matcher.find()
                ? matcher.group(1).toUpperCase(Locale.ROOT) : "UNKNOWN";
        if ("WITH".equals(first)) {
            Matcher write = WRITE_KEYWORD.matcher(
                    cleaned.toUpperCase(Locale.ROOT));
            if (write.find()) {
                return write.group(1);
            }
        }
        return first;
    }

    /**
     * Removes string literals and comments so keywords inside them
     * (e.g. WHERE note = 'delete me') do not trip the guard, and so a
     * write cannot hide behind a comment. Dollar-quoted bodies are not
     * parsed; the keyword scan still sees their contents, which fails safe.
     */
    static String stripLiteralsAndComments(String sql) {
        StringBuilder out = new StringBuilder(sql.length());
        int i = 0;
        while (i < sql.length()) {
            char c = sql.charAt(i);
            char next = i + 1 < sql.length() ? sql.charAt(i + 1) : '\0';
            if (c == '\'') {
                i++;
                while (i < sql.length()) {
                    if (sql.charAt(i) == '\'') {
                        if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                            i += 2; // escaped '' inside literal
                        } else {
                            i++;
                            break;
                        }
                    } else {
                        i++;
                    }
                }
                out.append("''");
            } else if (c == '-' && next == '-') {
                while (i < sql.length() && sql.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {
                i += 2;
                while (i + 1 < sql.length() && !(sql.charAt(i) == '*' && sql.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(i + 2, sql.length());
                out.append(' ');
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}
