package com.doctorops.service;

import com.doctorops.model.ConnectionType;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Seeded demo data for /api/overview and for demo connections, so the UI is
 * fully explorable before any real system is connected.
 */
@Service
public class DemoDataService {

    private static Map<String, Object> map(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return map;
    }

    public Map<String, Object> overview() {
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("generatedAt", Instant.now().toString());
        overview.put("mode", "demo");
        overview.put("project", "Doctor Desk (demo)");
        overview.put("summary", map(
                "postgresTables", postgresTables().size(),
                "ordersLast24h", 1284,
                "rabbitQueues", rabbitQueues().size(),
                "rabbitMessagesReady", 342,
                "jenkinsBuilds", jenkinsBuilds().size(),
                "jenkinsFailing", 1,
                "rdsInstances", rdsInstances().size(),
                "eksClusters", eksClusters().size(),
                "eksPodsRunning", 27,
                "eksPodsTotal", 29));
        overview.put("postgres", map(
                "database", "doctorops_demo",
                "tables", postgresTables(),
                "orders", map("rowCount", 98412, "rows", orderRows())));
        overview.put("rabbitmq", map("queues", rabbitQueues()));
        overview.put("jenkins", map("builds", jenkinsBuilds()));
        overview.put("aws", map(
                "region", "ap-south-1",
                "rdsInstances", rdsInstances(),
                "eksClusters", eksClusters(),
                "pods", eksPods()));
        overview.put("mongodb", map(
                "database", "doctorops_demo",
                "collections", mongoCollections()));
        return overview;
    }

    public List<Map<String, Object>> resources(ConnectionType type) {
        switch (type) {
            case POSTGRES:
                return postgresTables();
            case RABBITMQ:
                return rabbitQueues();
            case JENKINS:
                return jenkinsBuilds();
            case AWS: {
                List<Map<String, Object>> all = new ArrayList<>();
                all.addAll(rdsInstances());
                all.addAll(eksClusters());
                all.addAll(eksPods());
                return all;
            }
            case MONGODB:
                return mongoCollections();
            default:
                return List.of();
        }
    }

    public List<Map<String, Object>> postgresTables() {
        return List.of(
                map("kind", "TABLE", "schema", "public", "name", "orders",
                        "rowEstimate", 98412L, "sizeBytes", 73400320L, "size", "70 MB"),
                map("kind", "TABLE", "schema", "public", "name", "users",
                        "rowEstimate", 15230L, "sizeBytes", 12582912L, "size", "12 MB"),
                map("kind", "TABLE", "schema", "public", "name", "payments",
                        "rowEstimate", 87104L, "sizeBytes", 52428800L, "size", "50 MB"),
                map("kind", "TABLE", "schema", "public", "name", "inventory",
                        "rowEstimate", 4210L, "sizeBytes", 4194304L, "size", "4 MB"),
                map("kind", "TABLE", "schema", "public", "name", "audit_log",
                        "rowEstimate", 412908L, "sizeBytes", 157286400L, "size", "150 MB"));
    }

    public List<Map<String, Object>> orderRows() {
        return List.of(
                map("id", 98412L, "customer", "Aarav Mehta", "status", "PAID",
                        "total", 2499.00, "currency", "INR", "created_at", "2026-12-25T18:42:11Z"),
                map("id", 98411L, "customer", "Priya Nair", "status", "SHIPPED",
                        "total", 1299.50, "currency", "INR", "created_at", "2026-12-25T18:31:02Z"),
                map("id", 98410L, "customer", "Rohan Shah", "status", "PENDING",
                        "total", 499.00, "currency", "INR", "created_at", "2026-12-25T18:12:47Z"),
                map("id", 98409L, "customer", "Sneha Iyer", "status", "PAID",
                        "total", 8999.00, "currency", "INR", "created_at", "2026-12-25T17:58:20Z"),
                map("id", 98408L, "customer", "Vikram Rao", "status", "CANCELLED",
                        "total", 749.25, "currency", "INR", "created_at", "2026-12-25T17:44:09Z"));
    }

    public List<Map<String, Object>> rabbitQueues() {
        return List.of(
                map("kind", "QUEUE", "name", "orders.created", "vhost", "/",
                        "state", "running", "messages", 128L, "messagesReady", 121L,
                        "messagesUnacknowledged", 7L, "consumers", 3, "publishRatePerSec", 4.2),
                map("kind", "QUEUE", "name", "payments.process", "vhost", "/",
                        "state", "running", "messages", 42L, "messagesReady", 40L,
                        "messagesUnacknowledged", 2L, "consumers", 2, "publishRatePerSec", 1.8),
                map("kind", "QUEUE", "name", "notifications.email", "vhost", "/",
                        "state", "running", "messages", 181L, "messagesReady", 181L,
                        "messagesUnacknowledged", 0L, "consumers", 1, "publishRatePerSec", 0.6),
                map("kind", "QUEUE", "name", "orders.dead-letter", "vhost", "/",
                        "state", "running", "messages", 9L, "messagesReady", 9L,
                        "messagesUnacknowledged", 0L, "consumers", 0, "publishRatePerSec", 0.0));
    }

    public List<Map<String, Object>> jenkinsBuilds() {
        return List.of(
                map("kind", "JOB", "name", "doctorops-backend", "status", "SUCCESS",
                        "lastBuildNumber", 214, "building", false, "durationMs", 184000L,
                        "url", "http://jenkins.demo.local:8080/job/doctorops-backend/"),
                map("kind", "JOB", "name", "doctorops-frontend", "status", "SUCCESS",
                        "lastBuildNumber", 167, "building", false, "durationMs", 132000L,
                        "url", "http://jenkins.demo.local:8080/job/doctorops-frontend/"),
                map("kind", "JOB", "name", "payments-service", "status", "FAILURE",
                        "lastBuildNumber", 89, "building", false, "durationMs", 96000L,
                        "url", "http://jenkins.demo.local:8080/job/payments-service/"),
                map("kind", "JOB", "name", "nightly-integration", "status", "RUNNING",
                        "lastBuildNumber", 45, "building", true, "durationMs", 0L,
                        "url", "http://jenkins.demo.local:8080/job/nightly-integration/"));
    }

    public List<Map<String, Object>> rdsInstances() {
        return List.of(
                map("kind", "RDS_INSTANCE", "id", "doctorops-prod-pg", "status", "available",
                        "engine", "postgres", "engineVersion", "15.4",
                        "instanceClass", "db.r6g.large", "region", "ap-south-1",
                        "availabilityZone", "ap-south-1a", "allocatedStorageGb", 100,
                        "cpuUtilizationPercent", 37.5,
                        "endpoint", "doctorops-prod-pg.demo.local", "port", 5432),
                map("kind", "RDS_INSTANCE", "id", "doctorops-staging-pg", "status", "available",
                        "engine", "postgres", "engineVersion", "15.4",
                        "instanceClass", "db.t4g.medium", "region", "ap-south-1",
                        "availabilityZone", "ap-south-1b", "allocatedStorageGb", 50,
                        "cpuUtilizationPercent", 12.1,
                        "endpoint", "doctorops-staging-pg.demo.local", "port", 5432));
    }

    public List<Map<String, Object>> eksClusters() {
        return List.of(
                map("kind", "EKS_CLUSTER", "name", "doctorops-prod", "status", "ACTIVE",
                        "version", "1.29", "region", "ap-south-1", "nodeCount", 6,
                        "endpoint", "https://demo.eks.ap-south-1.amazonaws.com"),
                map("kind", "EKS_CLUSTER", "name", "doctorops-staging", "status", "ACTIVE",
                        "version", "1.29", "region", "ap-south-1", "nodeCount", 3,
                        "endpoint", "https://demo-staging.eks.ap-south-1.amazonaws.com"));
    }

    public List<Map<String, Object>> eksPods() {
        return List.of(
                map("kind", "POD", "cluster", "doctorops-prod", "namespace", "default",
                        "name", "doctorops-backend-7d9f4c6b5-x2kqp", "status", "Running",
                        "ready", "1/1", "restarts", 0, "node", "ip-10-0-1-42"),
                map("kind", "POD", "cluster", "doctorops-prod", "namespace", "default",
                        "name", "doctorops-frontend-5c8b7d9f4-m7vzn", "status", "Running",
                        "ready", "1/1", "restarts", 1, "node", "ip-10-0-2-17"),
                map("kind", "POD", "cluster", "doctorops-prod", "namespace", "payments",
                        "name", "payments-service-6f5d4c3b2-q9wrt", "status", "CrashLoopBackOff",
                        "ready", "0/1", "restarts", 14, "node", "ip-10-0-1-88"),
                map("kind", "POD", "cluster", "doctorops-prod", "namespace", "kube-system",
                        "name", "coredns-7db6d8ff4d-ab12c", "status", "Running",
                        "ready", "1/1", "restarts", 0, "node", "ip-10-0-3-05"));
    }

    public List<Map<String, Object>> mongoCollections() {
        return List.of(
                map("kind", "COLLECTION", "database", "doctorops_demo", "name", "events",
                        "estimatedCount", 1284902L),
                map("kind", "COLLECTION", "database", "doctorops_demo", "name", "sessions",
                        "estimatedCount", 8421L),
                map("kind", "COLLECTION", "database", "doctorops_demo", "name", "feature_flags",
                        "estimatedCount", 63L));
    }
}
