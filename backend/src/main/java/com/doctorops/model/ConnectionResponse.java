package com.doctorops.model;

/**
 * Client-facing view of a connection. Deliberately has no password field;
 * {@code hasPassword} only reports whether one is stored.
 */
public class ConnectionResponse {

    private String id;
    private String name;
    private ConnectionType type;
    private Environment environment;
    private boolean readOnly;
    private String host;
    private Integer port;
    private String database;
    private String username;
    private boolean hasPassword;
    private String region;
    private String url;
    private String project;
    private String endpointUrl;
    private boolean demo;

    public static ConnectionResponse from(OpsConnection c) {
        ConnectionResponse r = new ConnectionResponse();
        r.id = c.getId();
        r.name = c.getName();
        r.type = c.getType();
        r.environment = c.getEnvironment();
        r.readOnly = c.isReadOnly();
        r.host = c.getHost();
        r.port = c.getPort();
        r.database = c.getDatabase();
        r.username = c.getUsername();
        r.hasPassword = c.getPassword() != null && !c.getPassword().isBlank();
        r.region = c.getRegion();
        r.url = c.getUrl();
        r.project = c.getProject();
        r.endpointUrl = c.getEndpointUrl();
        r.demo = c.isDemo();
        return r;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public ConnectionType getType() { return type; }
    public Environment getEnvironment() { return environment; }
    public boolean isReadOnly() { return readOnly; }
    public String getHost() { return host; }
    public Integer getPort() { return port; }
    public String getDatabase() { return database; }
    public String getUsername() { return username; }
    public boolean isHasPassword() { return hasPassword; }
    public String getRegion() { return region; }
    public String getUrl() { return url; }
    public String getProject() { return project; }
    public String getEndpointUrl() { return endpointUrl; }
    public boolean isDemo() { return demo; }
}
