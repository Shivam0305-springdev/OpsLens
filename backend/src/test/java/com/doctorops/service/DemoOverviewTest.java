package com.doctorops.service;

import com.doctorops.model.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoOverviewTest {

    private final DemoDataService demoData = new DemoDataService();

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> sectionList(Map<String, Object> overview,
                                                  String section, String key) {
        Map<String, Object> sectionMap = (Map<String, Object>) overview.get(section);
        return (List<Map<String, Object>>) sectionMap.get(key);
    }

    @Test
    void overviewHasSeededDemoDataForEverySystem() {
        Map<String, Object> overview = demoData.overview();
        assertEquals("demo", overview.get("mode"));

        assertFalse(sectionList(overview, "postgres", "tables").isEmpty());
        assertTrue(sectionList(overview, "postgres", "tables").stream()
                .anyMatch(t -> "orders".equals(t.get("name"))));

        @SuppressWarnings("unchecked")
        Map<String, Object> postgres = (Map<String, Object>) overview.get("postgres");
        @SuppressWarnings("unchecked")
        Map<String, Object> orders = (Map<String, Object>) postgres.get("orders");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> orderRows = (List<Map<String, Object>>) orders.get("rows");
        assertFalse(orderRows.isEmpty());
        assertTrue(orderRows.get(0).containsKey("status"));

        assertFalse(sectionList(overview, "rabbitmq", "queues").isEmpty());
        assertFalse(sectionList(overview, "jenkins", "builds").isEmpty());
        assertFalse(sectionList(overview, "aws", "rdsInstances").isEmpty());
        assertFalse(sectionList(overview, "aws", "eksClusters").isEmpty());
        assertFalse(sectionList(overview, "aws", "pods").isEmpty());
        assertFalse(sectionList(overview, "mongodb", "collections").isEmpty());
    }

    @Test
    void demoResourcesExistForEveryConnectorType() {
        for (ConnectionType type : ConnectionType.values()) {
            assertFalse(demoData.resources(type).isEmpty(), type.name());
        }
    }
}
