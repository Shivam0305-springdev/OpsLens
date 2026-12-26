package com.doctorops.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.doctorops.model.OpsConnection;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** RabbitMQ management HTTP API (default port 15672), read-only. */
@Service
public class RabbitMqConnector {

    private final HttpConnectorClient http;

    public RabbitMqConnector(HttpConnectorClient http) {
        this.http = http;
    }

    public void test(OpsConnection connection) throws IOException, InterruptedException {
        http.getJson(connection, http.baseUrl(connection, 15672) + "/api/overview");
    }

    public List<Map<String, Object>> listQueues(OpsConnection connection)
            throws IOException, InterruptedException {
        JsonNode queues = http.getJson(connection,
                http.baseUrl(connection, 15672) + "/api/queues");
        List<Map<String, Object>> resources = new ArrayList<>();
        if (queues.isArray()) {
            for (JsonNode queue : queues) {
                Map<String, Object> resource = new LinkedHashMap<>();
                resource.put("kind", "QUEUE");
                resource.put("name", HttpConnectorClient.text(queue, "name"));
                resource.put("vhost", HttpConnectorClient.text(queue, "vhost"));
                resource.put("state", HttpConnectorClient.text(queue, "state"));
                resource.put("messages", HttpConnectorClient.longValue(queue, "messages"));
                resource.put("messagesReady", HttpConnectorClient.longValue(queue, "messages_ready"));
                resource.put("messagesUnacknowledged",
                        HttpConnectorClient.longValue(queue, "messages_unacknowledged"));
                resource.put("consumers", HttpConnectorClient.longValue(queue, "consumers"));
                JsonNode stats = queue.get("message_stats");
                JsonNode publishDetails = stats == null ? null : stats.get("publish_details");
                resource.put("publishRatePerSec",
                        publishDetails == null ? 0.0
                                : HttpConnectorClient.doubleValue(publishDetails, "rate"));
                resources.add(resource);
            }
        }
        return resources;
    }
}
