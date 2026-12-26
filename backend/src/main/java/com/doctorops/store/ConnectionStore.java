package com.doctorops.store;

import com.doctorops.model.ConnectionType;
import com.doctorops.model.Environment;
import com.doctorops.model.OpsConnection;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory connection store (v0.1). Seeded with one demo connection per type;
 * demo connections serve seeded data and never dial out.
 */
@Component
public class ConnectionStore {

    private final Map<String, OpsConnection> connections = new ConcurrentHashMap<>();

    public ConnectionStore() {
        seed(new OpsConnection("demo-postgres", "Demo PostgreSQL (prod)", ConnectionType.POSTGRES,
                Environment.PROD, true, "postgres.demo.local", 5432, "doctorops_demo",
                "doctorops_ro", null, null, null, "Doctor Desk (demo)", null));
        seed(new OpsConnection("demo-rabbitmq", "Demo RabbitMQ (prod)", ConnectionType.RABBITMQ,
                Environment.PROD, true, "rabbitmq.demo.local", 15672, null,
                "guest", null, null, "http://rabbitmq.demo.local:15672", "Doctor Desk (demo)", null));
        seed(new OpsConnection("demo-jenkins", "Demo Jenkins (staging)", ConnectionType.JENKINS,
                Environment.STAGING, true, "jenkins.demo.local", 8080, null,
                "ops", null, null, "http://jenkins.demo.local:8080", "Doctor Desk (demo)", null));
        seed(new OpsConnection("demo-aws", "Demo AWS (prod)", ConnectionType.AWS,
                Environment.PROD, true, null, null, null,
                null, null, "ap-south-1", null, "Doctor Desk (demo)", null));
        seed(new OpsConnection("demo-mongodb", "Demo MongoDB (dev)", ConnectionType.MONGODB,
                Environment.DEV, true, "mongo.demo.local", 27017, "doctorops_demo",
                "doctorops_ro", null, null, null, "Doctor Desk (demo)", null));
    }

    private void seed(OpsConnection connection) {
        connections.put(connection.getId(), connection);
    }

    public List<OpsConnection> list() {
        List<OpsConnection> all = new ArrayList<>(connections.values());
        all.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return all;
    }

    public OpsConnection get(String id) {
        OpsConnection connection = id == null ? null : connections.get(id);
        if (connection == null) {
            throw new NoSuchElementException("Connection not found: " + id);
        }
        return connection;
    }

    public boolean exists(String id) {
        return id != null && connections.containsKey(id);
    }

    public OpsConnection create(OpsConnection connection) {
        if (connection.getId() == null || connection.getId().isBlank()
                || connections.containsKey(connection.getId())) {
            connection.setId(UUID.randomUUID().toString());
        }
        connections.put(connection.getId(), connection);
        return connection;
    }

    public OpsConnection update(String id, OpsConnection connection) {
        get(id);
        connection.setId(id);
        connections.put(id, connection);
        return connection;
    }

    public void delete(String id) {
        if (connections.remove(id) == null) {
            throw new NoSuchElementException("Connection not found: " + id);
        }
    }
}
