package com.doctorops.service;

import com.doctorops.model.ConnectionType;
import com.doctorops.model.OpsConnection;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dispatches test / resources / query calls to the right live connector,
 * or serves seeded demo data for demo connections.
 *
 * Exception: a demo AWS connection still goes live when a Floci/local
 * endpoint override is configured (connection.endpointUrl or env
 * AWS_ENDPOINT_URL / DOCTOROPS_AWS_ENDPOINT_URL), so a local emulator can be
 * exercised without first creating a connection.
 */
@Service
public class ConnectorService {

    private final DemoDataService demoData;
    private final ReadOnlyGuard readOnlyGuard;
    private final PostgresConnector postgres;
    private final RabbitMqConnector rabbitMq;
    private final JenkinsConnector jenkins;
    private final AwsConnector aws;
    private final MongoConnector mongo;

    public ConnectorService(DemoDataService demoData, ReadOnlyGuard readOnlyGuard,
                            PostgresConnector postgres, RabbitMqConnector rabbitMq,
                            JenkinsConnector jenkins, AwsConnector aws,
                            MongoConnector mongo) {
        this.demoData = demoData;
        this.readOnlyGuard = readOnlyGuard;
        this.postgres = postgres;
        this.rabbitMq = rabbitMq;
        this.jenkins = jenkins;
        this.aws = aws;
        this.mongo = mongo;
    }

    public boolean isDemoMode(OpsConnection connection) {
        if (!connection.isDemo()) {
            return false;
        }
        if (connection.getType() == ConnectionType.AWS
                && aws.resolveEndpoint(connection) != null) {
            return false; // Floci / local emulator configured: go live.
        }
        return true;
    }

    public Map<String, Object> test(OpsConnection connection) {
        long started = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", connection.getType());
        result.put("connectionId", connection.getId());
        result.put("demo", isDemoMode(connection));
        if (connection.getType() == ConnectionType.AWS
                && aws.resolveEndpoint(connection) != null) {
            result.put("endpointUrl", aws.resolveEndpoint(connection));
        }
        try {
            if (isDemoMode(connection)) {
                result.put("success", true);
                result.put("message", "Demo connection: seeded data, no live system contacted");
            } else {
                switch (connection.getType()) {
                    case POSTGRES -> postgres.test(connection);
                    case RABBITMQ -> rabbitMq.test(connection);
                    case JENKINS -> jenkins.test(connection);
                    case AWS -> aws.test(connection);
                    case MONGODB -> mongo.test(connection);
                }
                result.put("success", true);
                result.put("message", "Connection OK");
            }
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", sanitise(e, connection));
        }
        result.put("latencyMs", System.currentTimeMillis() - started);
        return result;
    }

    /**
     * Resources for a connector type. With a connectionId, live data is
     * fetched from that connection (demo connections return demo data);
     * without one, demo data is returned.
     */
    public Map<String, Object> resources(ConnectionType type, OpsConnection connection) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put("fetchedAt", Instant.now().toString());
        if (connection == null || isDemoMode(connection)) {
            result.put("mode", "demo");
            result.put("connectionId", connection == null ? null : connection.getId());
            result.put("resources", demoData.resources(type));
            return result;
        }
        if (connection.getType() != type) {
            throw new IllegalArgumentException("Connection " + connection.getId()
                    + " is " + connection.getType() + ", not " + type);
        }
        try {
            List<Map<String, Object>> resources = switch (type) {
                case POSTGRES -> postgres.listTables(connection);
                case RABBITMQ -> rabbitMq.listQueues(connection);
                case JENKINS -> jenkins.listJobs(connection);
                case AWS -> aws.listResources(connection);
                case MONGODB -> mongo.listCollections(connection);
            };
            result.put("mode", "live");
            result.put("connectionId", connection.getId());
            if (type == ConnectionType.AWS && aws.resolveEndpoint(connection) != null) {
                result.put("endpointUrl", aws.resolveEndpoint(connection));
            }
            result.put("resources", resources);
            return result;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Live " + type + " connector failed: " + sanitise(e, connection));
        }
    }

    public Map<String, Object> query(OpsConnection connection, String sql,
                                     boolean confirmWrite) {
        if (connection.getType() != ConnectionType.POSTGRES) {
            throw new IllegalArgumentException(
                    "SQL query is only supported for POSTGRES connections, not "
                            + connection.getType());
        }
        String statementType = readOnlyGuard.validate(sql, connection, confirmWrite);
        boolean write = readOnlyGuard.isWrite(sql);
        long started = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("connectionId", connection.getId());
        result.put("statementType", statementType);
        result.put("write", write);
        if (isDemoMode(connection)) {
            result.put("mode", "demo");
            if (write) {
                result.put("columns", List.of());
                result.put("rows", List.of());
                result.put("rowCount", 0);
                result.put("affectedRows", 1);
                result.put("message", "Demo mode: write simulated, no database changed");
            } else if (sql.toLowerCase().contains("orders")) {
                List<Map<String, Object>> rows = demoData.orderRows();
                result.put("columns", List.copyOf(rows.get(0).keySet()));
                result.put("rows", rows);
                result.put("rowCount", rows.size());
                result.put("affectedRows", null);
            } else {
                List<Map<String, Object>> rows = demoData.postgresTables();
                result.put("columns", List.copyOf(rows.get(0).keySet()));
                result.put("rows", rows);
                result.put("rowCount", rows.size());
                result.put("affectedRows", null);
            }
            result.put("executionMs", System.currentTimeMillis() - started);
            return result;
        }
        try {
            result.put("mode", "live");
            result.putAll(postgres.execute(connection, sql, write));
            return result;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Query failed: " + sanitise(e, connection));
        }
    }

    /** Error text with the connection password stripped out, just in case. */
    private String sanitise(Exception e, OpsConnection connection) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            message = e.getClass().getSimpleName();
        }
        if (connection.getPassword() != null && !connection.getPassword().isBlank()) {
            message = message.replace(connection.getPassword(), "***");
        }
        return message;
    }
}
