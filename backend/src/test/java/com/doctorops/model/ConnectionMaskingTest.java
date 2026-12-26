package com.doctorops.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.doctorops.store.ConnectionStore;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectionMaskingTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void passwordIsNeverSerialisedInConnectionResponse() throws Exception {
        OpsConnection connection = new OpsConnection("c1", "prod-db", ConnectionType.POSTGRES,
                Environment.PROD, true, "db.example.com", 5432, "app",
                "doctorops", "super-secret-value", null, null,
                "Doctor Desk Prod", null);
        String json = objectMapper.writeValueAsString(ConnectionResponse.from(connection));
        assertFalse(json.contains("super-secret-value"), json);
        assertFalse(json.contains("\"password\""), json);
        assertTrue(json.contains("\"hasPassword\":true"), json);
        assertTrue(json.contains("\"project\":\"Doctor Desk Prod\""), json);
    }

    @Test
    void blankPasswordOnUpdateKeepsStoredPassword() {
        ConnectionStore store = new ConnectionStore();
        ConnectionRequest create = new ConnectionRequest();
        create.setName("prod-db");
        create.setType(ConnectionType.POSTGRES);
        create.setProject("Doctor Desk Prod");
        create.setPassword("super-secret-value");
        OpsConnection created = store.create(create.toConnection(null));
        assertTrue(created.isReadOnly(), "readOnly defaults to true");

        ConnectionRequest update = new ConnectionRequest();
        update.setName("prod-db-renamed");
        update.setPassword("");
        OpsConnection updated = store.update(created.getId(),
                update.toConnection(store.get(created.getId())));
        assertEquals("super-secret-value", updated.getPassword());
        assertEquals("Doctor Desk Prod", updated.getProject());
    }

    @Test
    void seededDemoConnectionsBelongToDoctorDeskDemoProject() {
        ConnectionStore store = new ConnectionStore();
        assertEquals(5, store.list().size());
        assertTrue(store.list().stream()
                .allMatch(c -> "Doctor Desk (demo)".equals(c.getProject())));
        assertTrue(store.list().stream().allMatch(OpsConnection::isReadOnly));
    }
}
