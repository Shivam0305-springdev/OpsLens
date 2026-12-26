# DoctorOps Backend v0.1

Java 21 / Spring Boot 3.3 / Maven. In-memory connection store seeded with demo
connections (project **"Doctor Desk (demo)"**), so the API works out of the box.

## Run

```bash
mvn spring-boot:run          # http://localhost:8080
# or
docker build -t doctorops-backend . && docker run -p 8080:8080 doctorops-backend
```

Health: `GET /actuator/health`

## API

| Method | Path | Notes |
|---|---|---|
| GET | `/api/connections` | List (passwords never returned; `hasPassword` only) |
| GET | `/api/connections/{id}` | One connection |
| POST | `/api/connections` | Create (201). `readOnly` defaults to `true` |
| PUT | `/api/connections/{id}` | Update; blank `password` keeps the stored one |
| DELETE | `/api/connections/{id}` | 204 |
| POST | `/api/connections/test` | Test an unsaved payload, or a saved one via `{"id": "..."}` |
| POST | `/api/connections/{id}/query` | SQL for POSTGRES connections (see guard below) |
| GET | `/api/overview` | Seeded demo overview (Postgres/RabbitMQ/Jenkins/AWS/MongoDB) |
| GET | `/api/connectors/{type}/resources?connectionId=` | Demo resources without `connectionId`; live with a real connection |

Connection fields: `id, name, type (POSTGRES|RABBITMQ|JENKINS|AWS|MONGODB),
environment (DEV|STAGING|PROD), readOnly, host, port, database, username,
password (write-only), region, url, project, endpointUrl`.
`project` groups connections, e.g. `"Doctor Desk Prod"`.

### Read-only guard

`POST /api/connections/{id}/query` with `{"sql": "...", "confirmWrite": false}`.
INSERT/UPDATE/DELETE/DROP/ALTER/TRUNCATE (and CREATE/GRANT/REVOKE/MERGE/REPLACE,
`SELECT ... INTO`) are rejected with 403 unless the connection is **not**
read-only **and** `confirmWrite=true`. PROD connections therefore always need
explicit confirmation; read-only connections can never be written to.
Keywords inside string literals/comments don't trip the guard.

### Live connectors (all read-only)

- **PostgreSQL** – JDBC (`DriverManager`), tables from `pg_stat_user_tables`,
  ad-hoc SQL with row/timeout caps. Credentials from the connection, never logged.
- **RabbitMQ** – management HTTP API (`/api/queues`, default port 15672), Basic auth.
- **Jenkins** – HTTP API (`/api/json?tree=jobs[...]`); password may be an API token.
- **AWS** – SDK v2: RDS `describeDBInstances`, EKS `listClusters`/`describeCluster`,
  CloudWatch RDS `CPUUtilization`. Default credential chain; `region` per connection.
  (Live EKS pods need the Kubernetes API, not AWS — demo data includes sample pods.)
- **MongoDB** – Java driver, list collections (+ estimated counts), or databases
  when no `database` is set.

Demo connections (`demo-*` ids / `*.demo.local` hosts) always serve seeded data.

## Floci (local AWS emulator)

[Floci](https://floci.io) is a drop-in LocalStack replacement, usually at
`http://localhost:4566`. Point the AWS connector at it either per connection
(`"endpointUrl": "http://localhost:4566"`) or via env:

```bash
AWS_ENDPOINT_URL=http://localhost:4566 \
AWS_ACCESS_KEY_ID=test AWS_SECRET_ACCESS_KEY=test \
mvn spring-boot:run
```

`DOCTOROPS_AWS_ENDPOINT_URL` is also honoured and takes precedence over
`AWS_ENDPOINT_URL`; a connection's `endpointUrl` beats both. When an endpoint
override is set, clients use `endpointOverride(...)` with static credentials
(connection username/password, else env keys, else Floci's accepted
`test`/`test`) and any region (`us-east-1` default). With an endpoint override
configured, even the seeded `demo-aws` connection goes live against Floci:

```bash
curl 'http://localhost:8080/api/connectors/aws/resources?connectionId=demo-aws'
```

## Tests

```bash
mvn test
```

Covers the read-only guard, demo overview/resources, password masking,
and Floci endpoint/credential resolution.
