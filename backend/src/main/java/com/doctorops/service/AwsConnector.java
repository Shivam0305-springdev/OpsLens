package com.doctorops.service;

import com.doctorops.model.OpsConnection;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.cloudwatch.model.Datapoint;
import software.amazon.awssdk.cloudwatch.model.Dimension;
import software.amazon.awssdk.cloudwatch.model.GetMetricStatisticsRequest;
import software.amazon.awssdk.cloudwatch.model.Statistic;
import software.amazon.awssdk.eks.EksClient;
import software.amazon.awssdk.eks.model.Cluster;
import software.amazon.awssdk.eks.model.DescribeClusterRequest;
import software.amazon.awssdk.eks.model.ListClustersRequest;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.rds.RdsClient;
import software.amazon.awssdk.rds.model.DBInstance;
import software.amazon.awssdk.rds.model.DescribeDbInstancesRequest;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AWS via SDK v2, strictly read-only: RDS describe, EKS list/describe and
 * CloudWatch metric reads. Credentials/region normally come from the
 * default credential chain, with the region overridable per connection.
 *
 * Floci compatibility: Floci is a local AWS emulator (drop-in LocalStack
 * replacement) usually at http://localhost:4566. When an endpoint override
 * is set — connection.endpointUrl first, then env DOCTOROPS_AWS_ENDPOINT_URL,
 * then env AWS_ENDPOINT_URL — every client is built with
 * endpointOverride(...). Credentials then resolve as: connection
 * username/password (access key / secret) if set, else env
 * AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY, else the non-empty test
 * credentials Floci accepts ("test"/"test"). Region likewise falls back to
 * any region (us-east-1) when only an emulator is targeted.
 *
 * Note: EKS pods are not listed live — that needs the Kubernetes API /
 * kubeconfig, not the AWS API. Demo data includes sample pods.
 */
@Service
public class AwsConnector {

    /** Endpoint override for this connection, or null for real AWS. */
    public String resolveEndpoint(OpsConnection connection) {
        return resolveEndpoint(connection.getEndpointUrl(), System.getenv());
    }

    static String resolveEndpoint(String connectionEndpointUrl, Map<String, String> env) {
        if (connectionEndpointUrl != null && !connectionEndpointUrl.isBlank()) {
            return connectionEndpointUrl.trim();
        }
        String fromEnv = firstNonBlank(env.get("DOCTOROPS_AWS_ENDPOINT_URL"),
                env.get("OPSLENS_AWS_ENDPOINT_URL"), // legacy alias (pre-rename)
                env.get("AWS_ENDPOINT_URL"));
        return fromEnv == null ? null : fromEnv.trim();
    }

    static AwsCredentialsProvider credentialsProvider(OpsConnection connection,
                                                      String endpoint,
                                                      Map<String, String> env) {
        if (connection.getUsername() != null && connection.getPassword() != null) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(
                    connection.getUsername(), connection.getPassword()));
        }
        String accessKey = env.get("AWS_ACCESS_KEY_ID");
        String secretKey = env.get("AWS_SECRET_ACCESS_KEY");
        if (accessKey != null && !accessKey.isBlank()
                && secretKey != null && !secretKey.isBlank()) {
            // Explicit env credentials (e.g. Floci test credentials). Using a
            // static provider also avoids the SDK probing IMDS on a laptop.
            return StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(accessKey, secretKey));
        }
        if (endpoint != null) {
            // Local emulator (Floci): any non-empty test credentials work.
            return StaticCredentialsProvider.create(
                    AwsBasicCredentials.create("test", "test"));
        }
        return DefaultCredentialsProvider.create();
    }

    static String resolveRegion(OpsConnection connection, String endpoint,
                                Map<String, String> env) {
        String region = firstNonBlank(connection.getRegion(),
                env.get("AWS_REGION"), env.get("AWS_DEFAULT_REGION"));
        if (region != null) {
            return region;
        }
        // Floci accepts any region; real AWS falls through to the SDK's
        // default region provider chain when this returns null.
        return endpoint == null ? null : "us-east-1";
    }

    private <B extends AwsClientBuilder<B, C>, C> C buildClient(B builder,
                                                                 OpsConnection connection) {
        String endpoint = resolveEndpoint(connection);
        builder.credentialsProvider(
                credentialsProvider(connection, endpoint, System.getenv()));
        String region = resolveRegion(connection, endpoint, System.getenv());
        if (region != null) {
            builder.region(Region.of(region));
        }
        if (endpoint != null) {
            builder.endpointOverride(URI.create(endpoint));
        }
        return builder.build();
    }

    public void test(OpsConnection connection) {
        try (RdsClient rds = buildClient(RdsClient.builder(), connection)) {
            rds.describeDBInstances(
                    DescribeDbInstancesRequest.builder().maxRecords(20).build());
        }
    }

    public List<Map<String, Object>> listResources(OpsConnection connection) {
        List<Map<String, Object>> resources = new ArrayList<>();
        String endpoint = resolveEndpoint(connection);
        String region = resolveRegion(connection, endpoint, System.getenv());

        List<DBInstance> instances;
        try (RdsClient rds = buildClient(RdsClient.builder(), connection)) {
            instances = rds.describeDBInstances(
                    DescribeDbInstancesRequest.builder().maxRecords(100).build()).dbInstances();
        }

        try (CloudWatchClient cloudWatch =
                     buildClient(CloudWatchClient.builder(), connection)) {
            for (DBInstance instance : instances) {
                Map<String, Object> resource = new LinkedHashMap<>();
                resource.put("kind", "RDS_INSTANCE");
                resource.put("id", instance.dbInstanceIdentifier());
                resource.put("status", instance.dbInstanceStatus());
                resource.put("engine", instance.engine());
                resource.put("engineVersion", instance.engineVersion());
                resource.put("instanceClass", instance.dbInstanceClass());
                resource.put("region", region);
                resource.put("availabilityZone", instance.availabilityZone());
                resource.put("allocatedStorageGb", instance.allocatedStorage());
                resource.put("endpoint", instance.endpoint() == null
                        ? null : instance.endpoint().address());
                resource.put("port", instance.endpoint() == null
                        ? null : instance.endpoint().port());
                resource.put("cpuUtilizationPercent",
                        latestCpuPercent(cloudWatch, instance.dbInstanceIdentifier()));
                resources.add(resource);
            }
        }

        // EKS is best-effort: a local emulator (Floci) or a restricted IAM
        // role may not serve it, and that should not hide RDS resources.
        try (EksClient eks = buildClient(EksClient.builder(), connection)) {
            List<String> clusterNames = eks.listClusters(
                    ListClustersRequest.builder().maxResults(100).build()).clusters();
            for (String name : clusterNames) {
                Cluster cluster = eks.describeCluster(
                        DescribeClusterRequest.builder().name(name).build()).cluster();
                Map<String, Object> resource = new LinkedHashMap<>();
                resource.put("kind", "EKS_CLUSTER");
                resource.put("name", cluster.name());
                resource.put("status", cluster.status() == null
                        ? null : cluster.status().toString());
                resource.put("version", cluster.version());
                resource.put("platformVersion", cluster.platformVersion());
                resource.put("region", region);
                resource.put("endpoint", cluster.endpoint());
                resource.put("arn", cluster.arn());
                resources.add(resource);
            }
        } catch (RuntimeException e) {
            Map<String, Object> note = new LinkedHashMap<>();
            note.put("kind", "NOTE");
            note.put("service", "EKS");
            note.put("message", "EKS clusters unavailable: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            resources.add(note);
        }
        return resources;
    }

    /** Latest average RDS CPU % over the last hour; null if unavailable (e.g. emulator). */
    private Double latestCpuPercent(CloudWatchClient cloudWatch, String instanceId) {
        try {
            Instant end = Instant.now();
            List<Datapoint> datapoints = cloudWatch.getMetricStatistics(
                    GetMetricStatisticsRequest.builder()
                            .namespace("AWS/RDS")
                            .metricName("CPUUtilization")
                            .dimensions(Dimension.builder()
                                    .name("DBInstanceIdentifier")
                                    .value(instanceId)
                                    .build())
                            .startTime(end.minus(1, ChronoUnit.HOURS))
                            .endTime(end)
                            .period(300)
                            .statistics(Statistic.AVERAGE)
                            .build()).datapoints();
            return datapoints.stream()
                    .max(Comparator.comparing(Datapoint::timestamp))
                    .map(Datapoint::average)
                    .orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
