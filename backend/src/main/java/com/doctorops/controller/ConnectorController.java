package com.doctorops.controller;

import com.doctorops.model.ConnectionType;
import com.doctorops.model.OpsConnection;
import com.doctorops.service.ConnectorService;
import com.doctorops.store.ConnectionStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/connectors")
public class ConnectorController {

    private final ConnectionStore store;
    private final ConnectorService connectors;

    public ConnectorController(ConnectionStore store, ConnectorService connectors) {
        this.store = store;
        this.connectors = connectors;
    }

    /**
     * GET /api/connectors/{type}/resources[?connectionId=...]
     * Without connectionId (or for a demo connection) seeded demo resources
     * are returned; with a real connectionId, live resources are fetched.
     * Type is case-insensitive: postgres, rabbitmq, jenkins, aws, mongodb.
     */
    @GetMapping("/{type}/resources")
    public Map<String, Object> resources(@PathVariable String type,
                                         @RequestParam(required = false) String connectionId) {
        ConnectionType connectionType;
        try {
            connectionType = ConnectionType.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown connector type '" + type
                    + "' (expected POSTGRES, RABBITMQ, JENKINS, AWS or MONGODB)");
        }
        OpsConnection connection = connectionId == null ? null : store.get(connectionId);
        return connectors.resources(connectionType, connection);
    }
}
