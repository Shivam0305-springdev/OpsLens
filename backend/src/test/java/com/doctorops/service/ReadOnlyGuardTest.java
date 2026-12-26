package com.doctorops.service;

import com.doctorops.model.ConnectionType;
import com.doctorops.model.Environment;
import com.doctorops.model.OpsConnection;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReadOnlyGuardTest {

    private final ReadOnlyGuard guard = new ReadOnlyGuard();

    private OpsConnection connection(Environment environment, boolean readOnly) {
        return new OpsConnection("c1", "test-db", ConnectionType.POSTGRES, environment,
                readOnly, "db.example.com", 5432, "app", "user", "secret", null, null);
    }

    @Test
    void selectIsAllowedOnReadOnlyProd() {
        String type = guard.validate("SELECT * FROM orders LIMIT 10",
                connection(Environment.PROD, true), false);
        assertEquals("SELECT", type);
    }

    @Test
    void writesAreRejectedOnReadOnlyConnectionEvenWithConfirmation() {
        for (String sql : new String[]{
                "INSERT INTO orders (id) VALUES (1)",
                "UPDATE orders SET status = 'PAID'",
                "DELETE FROM orders WHERE id = 1",
                "DROP TABLE orders",
                "ALTER TABLE orders ADD COLUMN note text",
                "TRUNCATE orders"}) {
            assertThrows(ResponseStatusException.class,
                    () -> guard.validate(sql, connection(Environment.DEV, true), true),
                    sql);
        }
    }

    @Test
    void prodWriteRequiresConfirmWrite() {
        OpsConnection prodWritable = connection(Environment.PROD, false);
        assertThrows(ResponseStatusException.class,
                () -> guard.validate("DELETE FROM orders WHERE id = 1", prodWritable, false));
        assertEquals("DELETE",
                guard.validate("DELETE FROM orders WHERE id = 1", prodWritable, true));
    }

    @Test
    void writeAllowedOnlyWhenNotReadOnlyAndConfirmed() {
        OpsConnection devWritable = connection(Environment.DEV, false);
        assertThrows(ResponseStatusException.class,
                () -> guard.validate("INSERT INTO orders (id) VALUES (1)", devWritable, false));
        assertEquals("INSERT",
                guard.validate("INSERT INTO orders (id) VALUES (1)", devWritable, true));
    }

    @Test
    void keywordsInsideStringLiteralsAndCommentsDoNotTripGuard() {
        assertFalse(guard.isWrite("SELECT * FROM orders WHERE note = 'delete me'"));
        assertFalse(guard.isWrite("-- update the report\nSELECT count(*) FROM orders"));
        assertFalse(guard.isWrite("SELECT * FROM orders /* drop later */ WHERE id = 1"));
        guard.validate("SELECT * FROM orders WHERE note = 'it''s an update'",
                connection(Environment.PROD, true), false);
    }

    @Test
    void writeHiddenBehindCteOrCommentIsStillDetected() {
        assertTrue(guard.isWrite("WITH doomed AS (SELECT id FROM orders) DELETE FROM orders"));
        assertTrue(guard.isWrite("/* harmless */ DROP TABLE orders"));
        assertTrue(guard.isWrite("SELECT * INTO orders_backup FROM orders"));
    }

    @Test
    void blankSqlIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> guard.validate("  ", connection(Environment.DEV, true), false));
    }
}
