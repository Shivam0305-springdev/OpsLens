package com.doctorops.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.doctorops.model.OpsConnection;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/**
 * Shared JSON-over-HTTP helper for the RabbitMQ management API and the
 * Jenkins API. Uses HTTP Basic auth from the connection config; the
 * password is only placed in the Authorization header, never logged.
 */
@Component
public class HttpConnectorClient {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** Base URL from connection.url, else http://host:port with the given default port. */
    public String baseUrl(OpsConnection connection, int defaultPort) {
        String base;
        if (connection.getUrl() != null && !connection.getUrl().isBlank()) {
            base = connection.getUrl().trim();
        } else {
            String host = connection.getHost() == null ? "localhost" : connection.getHost();
            int port = connection.getPort() == null ? defaultPort : connection.getPort();
            base = "http://" + host + ":" + port;
        }
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            base = "http://" + base;
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    public JsonNode getJson(OpsConnection connection, String url)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .GET();
        if (connection.getUsername() != null) {
            String credentials = connection.getUsername() + ":"
                    + (connection.getPassword() == null ? "" : connection.getPassword());
            builder.header("Authorization", "Basic " + Base64.getEncoder()
                    .encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
        }
        HttpResponse<String> response =
                httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("HTTP " + response.statusCode() + " from " + url);
        }
        return objectMapper.readTree(response.body());
    }

    static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    static long longValue(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? 0L : value.asLong();
    }

    static double doubleValue(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? 0.0 : value.asDouble();
    }
}
