# Architecture and Data Flow

## Overview

SpringBootDemo is a layered Spring Boot REST service:

- `Controller` handles HTTP requests.
- `CustomerService` contains business logic and orchestration.
- `CustomerRepo` (Spring Data JPA) handles persistence.
- `Customer` entity maps to the `customer` table in H2.

## Optional MCP Read Path

The Spring AI 2.1 WebMVC MCP server shares the application's HTTP listener and
provides Streamable HTTP at `/mcp`. It is disabled by default; the `mcp-local`
profile enables it and binds the entire listener to `127.0.0.1`.

- `McpTools.listCustomers` calls a separate read-only `CustomerService.findPage`
  method and a Spring Data pageable query, ordered by ID. The default page size is
  20 and the maximum is 100; the existing REST `findAll` path is unchanged.
- `McpTools.getSubscription` calls `SubscriptionService`, which reuses
  `SubscriptionRepo.findBySubscriptionId`. There is no new subscription REST API.
- Response records define explicit JSON shapes rather than exposing persistence
  or pagination implementation details. The SDK generates input/output schemas
  and converts validation/execution exceptions to MCP tool errors.
- Persistence errors are logged server-side and replaced with safe client-facing
  messages. Only the two approved read-only tools are registered, with no MCP
  writes, resources, prompts, model provider, or downstream MCP client.

The profile is for trusted local development only and adds no authentication.
Responses include customer account numbers and subscription contact fields.
Existing deployment manifests are unchanged; remote MCP use requires a separate
authentication, authorization, and HTTPS design.

## Request Flow

1. Client calls endpoint in `Controller`.
2. Controller invokes `CustomerService`.
3. Service calls `CustomerRepo` (`findAll`, `save`).
4. JPA/Hibernate maps entity objects to SQL operations.
5. Response is serialized to JSON.

## Data Model

Main table: `customer`

Columns from `schema.sql`:

- `id` (auto increment primary key)
- `first_name`
- `last_name`
- `account_number`
- `createdAt`
- `updatedAt`

The application seeds sample rows from `import.sql` at startup.

## Configuration

Key configuration file: `src/main/resources/application.properties`

- `server.port=8080`
- In-memory H2 datasource (`jdbc:h2:mem:dcbapp`)
- SQL init enabled (`spring.sql.init.mode=always`)
- H2 console enabled
- OpenAPI docs path (`/api-docs`)
- Actuator endpoints exposed

## Deployment Artifacts

- `Dockerfile`: multi-stage container build.
- `deployment.yaml`: Kubernetes deployment.
- `javademo-service.yaml`: Kubernetes service.

## Runtime Notes

- Database is in-memory, so data is reset on restart.
- Health checks are available at `/actuator/health`.
- Swagger UI is available for endpoint exploration.
