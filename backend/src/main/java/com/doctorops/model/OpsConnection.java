package com.doctorops.model;

/**
 * Internal connection record. Never serialised directly to clients:
 * use {@link ConnectionResponse} so the password can never leak.
 */
public class OpsConnection {

    private String id;
    private String name;
    private ConnectionType type;
    private Environment environment = Environment.DEV;
    private boolean readOnly = true;
    private String host;
    private Integer port;
    private String database;
    private String username;
    private String password;
    private String region;
    private String url;
    /** Logical grouping, e.g. "Doctor Desk Prod". A project has many connections. */
    private String project;
    /**
     * Optional AWS endpoint override, e.g. Floci (local AWS emulator,
     * drop-in LocalStack replacement) at http://localhost:4566.
     * Falls back to env AWS_ENDPOINT_URL / DOCTOROPS_AWS_ENDPOINT_URL.
     */
    private String endpointUrl;

    public OpsConnection() {
    }

    public OpsConnection(String id, String name, ConnectionType type, Environment environment,
                         boolean readOnly, String host, Integer port, String database,
                         String username, String password, String region, String url) {
        this(id, name, type, environment, readOnly, host, port, database,
                username, password, region, url, null, null);
    }

    public OpsConnection(String id, String name, ConnectionType type, Environment environment,
                         boolean readOnly, String host, Integer port, String database,
                         String username, String password, String region, String url,
                         String project, String endpointUrl) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.environment = environment == null ? Environment.DEV : environment;
        this.readOnly = readOnly;
        this.host = host;
        this.port = port;
        this.database = database;
        this.username = username;
        this.password = password;
        this.region = region;
        this.url = url;
        this.project = project;
        this.endpointUrl = endpointUrl;
    }

    public OpsConnection copy() {
        return new OpsConnection(id, name, type, environment, readOnly, host, port,
                database, username, password, region, url, project, endpointUrl);
    }

    /** Seeded / placeholder connections serve demo data instead of dialling out. */
    public boolean isDemo() {
        if (id != null && id.startsWith("demo-")) {
            return true;
        }
        if (host != null && (host.equals("demo") || host.endsWith(".demo.local"))) {
            return true;
        }
        return url != null && url.contains("demo.local");
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public ConnectionType getType() { return type; }
    public void setType(ConnectionType type) { this.type = type; }

    public Environment getEnvironment() { return environment; }
    public void setEnvironment(Environment environment) { this.environment = environment; }

    public boolean isReadOnly() { return readOnly; }
    public void setReadOnly(boolean readOnly) { this.readOnly = readOnly; }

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
