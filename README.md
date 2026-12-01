# SpringBootDemo

SpringBootDemo is a Java 25 Spring Boot REST API sample with an opt-in Model Context Protocol (MCP) server. It exposes a small customer API backed by an in-memory H2 database, includes OpenAPI/Swagger UI for exploration, and ships with Docker and Kubernetes manifests for container-based deployment.

## Use Case

Use this project as a quick prototype to test data conversion logic locally, on-premises, or in the cloud. The in-memory H2 database lets you work with sample data without provisioning or connecting to an external backend database, keeping setup lightweight and experiments repeatable. Data is reset when the application restarts.

## Docs

- [Documentation index](docs/README.md)
- [REST and MCP API reference](docs/API.md)
- [Service architecture and data flow](docs/ARCHITECTURE.md)

## Stack

- **Java**: 25 (LTS)
- **Spring Boot**: 4.2.0 (WebMVC namespace)
- **MCP**: Spring AI 2.1.0 WebMVC server, Streamable HTTP transport
- **Servlet Container**: Spring Boot-managed Apache Tomcat 11 (Jakarta EE 11)
- **ORM**: Spring Boot-managed Hibernate (auto-detects H2 dialect)
- **JSON**: Jackson 3 + spring-boot-jackson2 shim (Jersey 4.0 compatibility)
- **Starter Libraries**:
  - spring-ai-starter-mcp-server-webmvc
  - spring-boot-starter-webmvc
  - spring-boot-starter-data-jpa
  - spring-boot-starter-actuator
  - springdoc-openapi-starter-webmvc-ui 3.2.1
- **Database**: Spring Boot-managed H2 in-memory
- **Deployment**: Docker, Kubernetes manifests

## What the App Does

The application starts an HTTP server on port 8080 by default and initializes an H2 database from SQL scripts during startup.

Available endpoints:

- `GET /` returns `Spring boot is running!`
- `GET /greeting` returns `Hello from Spring Boot`
- `GET /customers` returns all seeded and created customers
- `POST /create` creates a customer record
- `GET /actuator/health` returns service health

With the `mcp-local` profile enabled, `/mcp` also exposes two read-only MCP tools:
`list_customers` and `get_subscription`. MCP does not require a model provider or
an API key.

Developer endpoints:

- Swagger UI: `http://localhost:8080/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8080/api-docs`
- H2 console: `http://localhost:8080/h2-console`

## Data Model

The main table is `customer` with these fields:

- `id`
- `first_name`
- `last_name`
- `account_number`
- `createdAt`
- `updatedAt`

The app seeds two customers on startup:

- John Doe
- Jane Smith

## Prerequisites

- Java 25 (LTS)
- Maven 3.9+ or the included Maven wrapper
- Docker, if you want to build the container image
- A Kubernetes cluster, if you want to use the provided manifests

## Run Locally

Use the Maven wrapper from the project root:

```powershell
.\mvnw.cmd spring-boot:run
```

Or build the jar and run it:

```powershell
.\mvnw.cmd clean package
java -jar .\target\app.jar
```

The REST API will be available at `http://localhost:8080`. These commands do
**not** enable MCP; `/mcp` returns `404` unless MCP is explicitly enabled.

## Use as a Local MCP Server

MCP is **disabled by default**. Stop any existing app on port 8080 with
**Ctrl+C**, then enable the trusted-local-development profile:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=mcp-local"
```

Or build and run the JAR with the same profile:

```powershell
.\mvnw.cmd clean package
java -jar .\target\app.jar --spring.profiles.active=mcp-local
```

Confirm that the startup log lists `mcp-local` as an active profile. Running only
`java -jar .\target\app.jar` starts REST without MCP.

This profile binds the entire HTTP server, including REST, to `127.0.0.1`. The MCP
endpoint is `http://127.0.0.1:8080/mcp`, using Streamable HTTP through the Spring AI
2.1 WebMVC starter. No model provider or API key is needed.

Add this server entry to your VS Code MCP configuration:

```json
{
  "servers": {
    "springbootdemo": {
      "type": "http",
      "url": "http://127.0.0.1:8080/mcp"
    }
  }
}
```

Start the app, connect the server in VS Code, and discover these read-only tools:

| Tool | Arguments | Behavior |
| --- | --- | --- |
| `list_customers` | Optional zero-based `page` (default `0`) and `size` (default `20`, range `1..100`) | Returns customers ordered by ID, with page metadata; pagination happens in the database. |
| `get_subscription` | Required nonblank business `subscriptionId` | Returns one subscription, or an explicit tool error if not found. Subscriptions are not seeded. |

Existing REST endpoints, including customer creation, remain available. No writes
are exposed through MCP. See [tool contracts](docs/API.md#mcp-tools).

**Security:** this is unauthenticated local development access, not a remote MCP
deployment. Customer results include account numbers; subscription results include
owner and email fields. Only connect trusted clients and use appropriate test data.
Remote use requires authentication, authorization, HTTPS, and a separate deployment
review. Existing container/Kubernetes deployments keep MCP disabled.

## Example Requests

Get all customers:

```powershell
Invoke-RestMethod http://localhost:8080/customers
```

Create a customer:

```powershell
$body = @{
  firstName = "Alice"
  lastName = "Walker"
  accountNumber = "A100200"
} | ConvertTo-Json

Invoke-RestMethod -Method Post `
  -Uri http://localhost:8080/create `
  -ContentType 'application/json' `
  -Body $body
```

## Database Notes

The application uses an in-memory H2 database configured in `src/main/resources/application.properties`.

- JDBC URL: `jdbc:h2:mem:dcbapp`
- Username: `sa`
- Password: `DBp@ssword`
- SQL init mode: enabled

Because the database is in memory, data is reset whenever the application restarts.

## Build a Docker Image

The included Dockerfile uses a multi-stage build:

```powershell
docker build -t springbootdemo:local .
docker run --rm -p 8080:8080 springbootdemo:local
```

## Deploy with Kubernetes Manifests

This repository includes:

- `deployment.yaml` for the application deployment
- `javademo-service.yaml` for a `LoadBalancer` service

Apply them with:

```powershell
kubectl apply -f deployment.yaml
kubectl apply -f javademo-service.yaml
```

Notes:

- The deployment references the image `ptdevregistry.azurecr.io/springbootdemo:latest`
- The container exposes port 8080
- The liveness and startup probes use `GET /actuator/health`
- The service maps port 80 to container port 8080

## Project Layout

```text
src/main/java/com/pt/springdemo/
  Controller.java
  CustomerService.java
  DemoApplication.java
  McpTools.java
  SubscriptionService.java
  entity/
  repo/

src/main/resources/
  application.properties
  application-mcp-local.properties
  schema.sql
  import.sql

src/test/java/com/pt/springdemo/
  ControllerTest.java
  McpToolsTest.java
  McpIntegrationTest.java
  McpDisabledIntegrationTest.java

test.ps1
```

## Development Notes

- Maven explicitly configures Lombok annotation processing, required by Java 25
- The application is configured for local testing on port 8080
- In App Service scenarios, the configured port may be overridden by the hosting environment

## Testing

### Automated Tests

Run all Java tests, or just the MCP tests:

```powershell
.\mvnw.cmd test
.\mvnw.cmd "-Dtest=McpToolsTest,McpIntegrationTest,McpDisabledIntegrationTest" test
```

On Linux/macOS, use `./mvnw` instead of `.\mvnw.cmd`.

The MCP tests cover discovery, schemas, pagination boundaries, empty results,
invalid arguments, safe database errors, and compatibility with the REST API.
Integration tests use isolated H2 databases and random loopback ports; no running
app or external MCP client is required. They also verify that MCP is disabled by
default.

On Windows, the Maven integration tests execute the PowerShell script against an
isolated test server, checking successful lookup, explicit skip, failure exit
codes, and session cleanup. This uses a process-only `RemoteSigned` policy without
changing saved execution-policy settings.

### Manual REST and MCP Smoke Tests

Start the app with the `mcp-local` profile in one terminal:

```powershell
java -jar .\target\app.jar --spring.profiles.active=mcp-local
```

After startup completes, run the script in a **second terminal**:

```powershell
.\test.ps1
# Optional custom URL and an existing subscription business identifier:
.\test.ps1 -BaseUrl http://127.0.0.1:8080 -SubscriptionId YOUR_EXISTING_ID
```

| Cases | Checks |
| --- | --- |
| 1-5 | REST customer listing/creation, home, greeting, and health endpoints |
| 6 | MCP initialization and initialized notification |
| 7 | Exactly the two approved tools, read-only hints, and input/output schemas |
| 8-9 | Default page size 20, sizes 1 and 100, totals, ascending IDs, non-overlapping pages, and beyond-end empty pages |
| 10 | Invalid customer pagination and argument types produce tool errors |
| 11 | Missing, blank, unknown, and wrong-type subscription identifiers produce tool errors |
| 12 | Successful subscription lookup when `-SubscriptionId` is provided |
| 13 | Read customers through MCP `tools/call`, validate customer fields, and print the returned page |

Expected output ends with `=== All executed tests passed ===` and exit code `0`.
Negative test cases pass when the server returns the expected tool error.
Case 12 reports `SKIP` unless an existing subscription business identifier is
provided; this is expected because subscriptions are not seeded.

The script accepts JSON or SSE responses, preserves the negotiated MCP session
and protocol version, and closes the session in cleanup. A request, assertion,
or cleanup failure produces exit code `1`. Each run creates one customer through
REST; those records remain until the in-memory database is reset on app restart.

If local script execution is disabled, use a process-only policy (no saved
execution-policy change):

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\test.ps1
```

## How to enable MCP

MCP is disabled by default. Enable it by starting the application with the
`mcp-local` profile.

### 1. Build the application

From the project root, package the application using Java 25:

```powershell
.\mvnw.cmd clean package
```

### 2. Start the MCP-enabled application

If the app is already running on port 8080, stop it with **Ctrl+C** first. Then run:

```powershell
java -jar .\target\app.jar --spring.profiles.active=mcp-local
```

Confirm that the startup log lists `mcp-local` as an active profile. This profile
binds both REST and MCP to `127.0.0.1`, with the MCP Streamable HTTP endpoint at
`http://127.0.0.1:8080/mcp`.

### 3. Verify MCP and connect a client

After startup completes, open a second terminal and run:

```powershell
.\test.ps1
```

The script initializes an MCP session, discovers the read-only tools, and tests
their behavior. Successful execution ends with `=== All executed tests passed ===`.
The optional successful subscription lookup is skipped unless an existing
`-SubscriptionId` is supplied.

Configure your MCP client to use HTTP with the URL
`http://127.0.0.1:8080/mcp` to access `list_customers` and `get_subscription`.