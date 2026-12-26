package com.doctorops.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.doctorops.model.OpsConnection;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Jenkins HTTP API (default port 8080), read-only. Password may be an API token. */
@Service
public class JenkinsConnector {

    private final HttpConnectorClient http;

    public JenkinsConnector(HttpConnectorClient http) {
        this.http = http;
    }

    public void test(OpsConnection connection) throws IOException, InterruptedException {
        http.getJson(connection, http.baseUrl(connection, 8080) + "/api/json");
    }

    public List<Map<String, Object>> listJobs(OpsConnection connection)
            throws IOException, InterruptedException {
        String tree = "jobs[name,url,color,lastBuild[number,result,building,timestamp,duration]]";
        String url = http.baseUrl(connection, 8080) + "/api/json?tree="
                + URLEncoder.encode(tree, StandardCharsets.UTF_8);
        JsonNode root = http.getJson(connection, url);
        List<Map<String, Object>> resources = new ArrayList<>();
        JsonNode jobs = root.get("jobs");
        if (jobs != null && jobs.isArray()) {
            for (JsonNode job : jobs) {
                JsonNode lastBuild = job.get("lastBuild");
                boolean building = lastBuild != null && lastBuild.path("building").asBoolean(false);
                String result = lastBuild == null
                        ? null : HttpConnectorClient.text(lastBuild, "result");
                Map<String, Object> resource = new LinkedHashMap<>();
                resource.put("kind", "JOB");
                resource.put("name", HttpConnectorClient.text(job, "name"));
                resource.put("url", HttpConnectorClient.text(job, "url"));
                resource.put("color", HttpConnectorClient.text(job, "color"));
                resource.put("status", building ? "RUNNING" : (result == null ? "UNKNOWN" : result));
                resource.put("building", building);
                resource.put("lastBuildNumber", lastBuild == null
                        ? null : HttpConnectorClient.longValue(lastBuild, "number"));
                resource.put("durationMs", lastBuild == null
                        ? null : HttpConnectorClient.longValue(lastBuild, "duration"));
                resource.put("lastBuildTimestamp", lastBuild == null
                        ? null : HttpConnectorClient.longValue(lastBuild, "timestamp"));
                resources.add(resource);
            }
        }
        return resources;
    }
}
