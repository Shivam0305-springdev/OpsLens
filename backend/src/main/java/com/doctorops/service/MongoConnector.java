package com.doctorops.service;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.doctorops.model.OpsConnection;
import org.bson.Document;
import org.springframework.stereotype.Service;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * MongoDB via the official Java driver. The connection string (which embeds
 * the password) is never logged or returned.
 */
@Service
public class MongoConnector {

    private MongoClient open(OpsConnection connection) {
        String connectionString;
        if (connection.getUrl() != null
                && (connection.getUrl().startsWith("mongodb://")
                || connection.getUrl().startsWith("mongodb+srv://"))) {
            connectionString = connection.getUrl();
        } else {
            String host = connection.getHost() == null ? "localhost" : connection.getHost();
            int port = connection.getPort() == null ? 27017 : connection.getPort();
            StringBuilder sb = new StringBuilder("mongodb://");
            if (connection.getUsername() != null) {
                sb.append(encode(connection.getUsername()));
                if (connection.getPassword() != null) {
                    sb.append(':').append(encode(connection.getPassword()));
                }
                sb.append('@');
            }
            sb.append(host).append(':').append(port).append('/');
            if (connection.getDatabase() != null) {
                sb.append(connection.getDatabase());
            }
            sb.append("?authSource=admin");
            connectionString = sb.toString();
        }
        MongoClientSettings settings = MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(connectionString))
                .applyToClusterSettings(builder ->
                        builder.serverSelectionTimeout(5, TimeUnit.SECONDS))
                .applyToSocketSettings(builder ->
                        builder.connectTimeout(5, TimeUnit.SECONDS)
                                .readTimeout(10, TimeUnit.SECONDS))
                .build();
        return MongoClients.create(settings);
    }

    private String encode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
                    .replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    public void test(OpsConnection connection) {
        try (MongoClient client = open(connection)) {
            String database = connection.getDatabase() == null
                    ? "admin" : connection.getDatabase();
            client.getDatabase(database).runCommand(new Document("ping", 1));
        }
    }

    public List<Map<String, Object>> listCollections(OpsConnection connection) {
        List<Map<String, Object>> resources = new ArrayList<>();
        try (MongoClient client = open(connection)) {
            if (connection.getDatabase() == null || connection.getDatabase().isBlank()) {
                for (String database : client.listDatabaseNames()) {
                    Map<String, Object> resource = new LinkedHashMap<>();
                    resource.put("kind", "DATABASE");
                    resource.put("name", database);
                    resources.add(resource);
                }
                return resources;
            }
            MongoDatabase database = client.getDatabase(connection.getDatabase());
            for (String name : database.listCollectionNames()) {
                Map<String, Object> resource = new LinkedHashMap<>();
                resource.put("kind", "COLLECTION");
                resource.put("database", connection.getDatabase());
                resource.put("name", name);
                try {
                    resource.put("estimatedCount",
                            database.getCollection(name).estimatedDocumentCount());
                } catch (RuntimeException e) {
                    resource.put("estimatedCount", null);
                }
                resources.add(resource);
            }
        }
        return resources;
    }
}
