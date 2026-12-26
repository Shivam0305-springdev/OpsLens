package com.doctorops.model;

/**
 * Create / update / test payload. Password is write-only: accepted here,
 * never echoed back (see {@link ConnectionResponse}).
 * On update (and on test of a saved connection) a blank password means
 * "keep the stored one".
 */
public class ConnectionRequest {

    private String id;
    private String name;
    private ConnectionType type;
    private Environment environment;
    private Boolean readOnly;
    private String host;
    private Integer port;
    private String database;
    private String username;
    private String password;
    private String region;
    private String url;
    private String project;
    /** AWS only: endpoint override, e.g. Floci at http://localhost:4566. */
    private String endpointUrl;

    public void validateForCreate() {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        if (type == null) {
            throw new IllegalArgumentException("type is required (POSTGRES, RABBITMQ, JENKINS, AWS, MONGODB)");
        }
        if (port != null && (port < 1 || port > 65535)) {
            throw new IllegalArgumentException("port must be between 1 and 65535");
        }
    }

    /** Build a connection from this request, optionally inheriting from an existing one. */
    public OpsConnection toConnection(OpsConnection existing) {
        OpsConnection c = existing == null ? new OpsConnection() : existing.copy();
        if (id != null && !id.isBlank()) {
            c.setId(id);
        }
        if (name != null) {
            c.setName(name.trim());
        }
        if (type != null) {
            c.setType(type);
        }
        if (environment != null) {
            c.setEnvironment(environment);
        } else if (existing == null) {
            c.setEnvironment(Environment.DEV);
        }
        if (readOnly != null) {
            c.setReadOnly(readOnly);
        } else if (existing == null) {
            c.setReadOnly(true);
        }
        if (host != null) {
            c.setHost(blankToNull(host));
        }
        if (port != null) {
            c.setPort(port);
        }
        if (database != null) {
            c.setDatabase(blankToNull(database));
        }
        if (username != null) {
            c.setUsername(blankToNull(username));
        }
        if (password != null && !password.isBlank()) {
            c.setPassword(password);
        }
        if (region != null) {
            c.setRegion(blankToNull(region));
        }
        if (url != null) {
            c.setUrl(blankToNull(url));
        }
        if (project != null) {
            c.setProject(blankToNull(project));
        }
        if (endpointUrl != null) {
            c.setEndpointUrl(blankToNull(endpointUrl));
        }
        return c;
    }

    private static String blankToNull(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public ConnectionType getType() { return type; }
    public void setType(ConnectionType type) { this.type = type; }

    public Environment getEnvironment() { return environment; }
    public void setEnvironment(Environment environment) { this.environment = environment; }

    public Boolean getReadOnly() { return readOnly; }
    public void setReadOnly(Boolean readOnly) { this.readOnly = readOnly; }

    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }

    public Integer getPort() { return port; }
    public void setPort(Integer port) { this.port = port; }

    public String getDatabase() { return database; }
    public void setDatabase(String database) { this.database = database; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }

    public String getProject() { return project; }
    public void setProject(String project) { this.project = project; }

    public String getEndpointUrl() { return endpointUrl; }
    public void setEndpointUrl(String endpointUrl) { this.endpointUrl = endpointUrl; }
}
