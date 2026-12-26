package com.doctorops.service;

import com.doctorops.model.ConnectionType;
import com.doctorops.model.Environment;
import com.doctorops.model.OpsConnection;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AwsFlociEndpointTest {

    private OpsConnection awsConnection(String endpointUrl) {
        OpsConnection connection = new OpsConnection("aws1", "aws", ConnectionType.AWS,
                Environment.DEV, true, null, null, null, null, null, null, null);
        connection.setEndpointUrl(endpointUrl);
        return connection;
    }

    @Test
    void connectionEndpointUrlWinsOverEnv() {
        String endpoint = AwsConnector.resolveEndpoint("http://localhost:4566",
                Map.of("AWS_ENDPOINT_URL", "http://localhost:9999"));
        assertEquals("http://localhost:4566", endpoint);
    }

    @Test
    void envEndpointUrlIsUsedForFloci() {
        assertEquals("http://localhost:4566",
                AwsConnector.resolveEndpoint(null,
                        Map.of("AWS_ENDPOINT_URL", "http://localhost:4566")));
        assertEquals("http://localhost:4566",
                AwsConnector.resolveEndpoint("",
                        Map.of("DOCTOROPS_AWS_ENDPOINT_URL", "http://localhost:4566",
                                "AWS_ENDPOINT_URL", "http://localhost:9999")));
        assertNull(AwsConnector.resolveEndpoint(null, Map.of()));
    }

    @Test
    void flociGetsTestCredentialsAndAnyRegionWhenEnvHasNone() {
        OpsConnection connection = awsConnection("http://localhost:4566");
        AwsCredentialsProvider provider = AwsConnector.credentialsProvider(
                connection, "http://localhost:4566", Map.of());
        assertEquals("test", provider.resolveCredentials().accessKeyId());
        assertEquals("test", provider.resolveCredentials().secretAccessKey());
        assertEquals("us-east-1",
                AwsConnector.resolveRegion(connection, "http://localhost:4566", Map.of()));
    }

    @Test
    void envCredentialsAreUsedWhenProvided() {
        OpsConnection connection = awsConnection("http://localhost:4566");
        AwsCredentialsProvider provider = AwsConnector.credentialsProvider(
                connection, "http://localhost:4566",
                Map.of("AWS_ACCESS_KEY_ID", "floci-key",
                        "AWS_SECRET_ACCESS_KEY", "floci-secret"));
        assertEquals("floci-key", provider.resolveCredentials().accessKeyId());
        assertEquals("floci-secret", provider.resolveCredentials().secretAccessKey());
    }
}
