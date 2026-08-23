# shipment-service

Manages the shipment lifecycle for orders in the OMS: creating a shipment for
an order, tracking it through carrier hand-off and delivery, and recording
carrier/tracking-number details along the way. Shipments are created either
automatically (as soon as an order is confirmed) or manually via the REST
API, and every status change publishes a domain event other services can
react to.

Extracted out of `oms-main` as part of the microservices-prep plan (Phase 4)
— see [Extraction context](#extraction-context) below for how this repo
relates to `oms-main`, `product-service`, and `customer-service`.

## What it does

- **Owns the `Shipment` entity**: order it belongs to, carrier, status,
  tracking number, and the timestamps a shipment picks up along the way
  (`shippedAt`, `deliveredAt`).
- **Enforces the shipment lifecycle.** A shipment starts `PENDING` and can
  only move forward along one path:
  `PENDING → SHIPPED → IN_TRANSIT → DELIVERED`, with `RETURNED` reachable
  from either `SHIPPED` or `IN_TRANSIT`. `DELIVERED` and `RETURNED` are
  terminal. Any other transition is rejected with a 409
  (`ILLEGAL_SHIPMENT_STATE`). `shippedAt`/`deliveredAt` are stamped
  automatically the first time a shipment reaches `SHIPPED`/`DELIVERED`.
- **Creates shipments two ways:**
  - **Automatically**, the moment an order is confirmed — `OrderConfirmedShipmentConsumer`
    listens for `OrderConfirmed` events and hands off to
    `ShipmentAutoCreationServiceImpl`, which trusts the event (if it was
    published, the order demonstrably exists) rather than re-validating
    synchronously.
  - **Manually**, via `POST /shipments` — this path doesn't have an event to
    trust, so it validates the order exists first by calling out to oms-main's
    order endpoint (`OrderClient`); an unknown `orderId` returns a 404.
- **Publishes its own domain events** (`ShipmentCreated`, `ShipmentShipped`,
  `ShipmentInTransit`, `ShipmentDelivered`, `ShipmentReturned`) via a
  transactional outbox, so other services can react to shipment state changes
  without polling this one.
- **Supports carriers** UPS, FedEx, USPS, DHL, or Other.

## API

All endpoints are under `/api/v1`. Interactive docs at `/docs` (springdoc/Swagger UI).

| Method | Path | Description | Auth |
|---|---|---|---|
| `POST` | `/shipments` | Create a shipment for an existing order. Starts `PENDING`. | authenticated |
| `GET` | `/shipments/{id}` | Fetch a shipment by ID. | authenticated |
| `GET` | `/shipments` | List shipments, paginated. `sortBy` is allow-listed (`id`, `status`, `carrier`, `shippedAt`, `deliveredAt`, `createdAt`, `updatedAt`); anything else is a 400. | authenticated |
| `PATCH` | `/shipments/{id}/status` | Transition status; optional `trackingNumber` recorded alongside the move. | authenticated |
| `DELETE` | `/shipments/{id}` | Delete a shipment. Only allowed while `PENDING` or `RETURNED` — in-flight/delivered shipments are kept for the audit trail. | `ADMIN` |
| `GET` | `/shipments/search` | Filter by `orderId`/`status`/`carrier` (all optional, exact match). JPQL implementation. | authenticated |
| `GET` | `/shipments/search/advanced` | Same filters, implemented with `JpaSpecificationExecutor` instead — kept alongside `/search` for comparison. | authenticated |

Auth is JWT bearer-token verification only (no issuing) — see
[Security](#security) below.

## Architecture

- **REST API** (`shipment.controller/service/repository`) — standard
  Spring MVC + Spring Data JPA stack over its own Postgres database
  (`shipment_service`, Flyway-managed).
- **Kafka consumer** (`OrderConfirmedShipmentConsumer`) — its own consumer
  group (`oms-shipment-service`) on `oms.order.events`, driving automatic
  shipment creation.
- **Kafka producer** (`OutboxPublisher` + `ShipmentEventFactory`) — publishes
  to `oms.shipment.events` via a transactional outbox, so an event is never
  lost or double-published relative to the DB write that triggered it.
- **Outbound HTTP client** (`OrderClient`) — calls back into oms-main's order
  endpoint to validate an order exists before a manual shipment creation.
  Guarded by resilience4j: retries only on timeout/5xx (2 attempts, 200ms
  apart, never on a 404 `OrderNotFoundException` — that's a genuine
  rejection, not a transient failure), and a circuit breaker that opens at a
  50% failure rate over the last 10 calls (10s open, 3 trial calls to close).
- **Web/worker split**: the REST API, `OutboxPublisher`, and
  `OrderConfirmedShipmentConsumer` are independently gated by
  `app.process.role`, so a deployment can run API-only (`web`) and
  worker-only (`worker`) instances, or both in one process (the default,
  when the property is unset).

## customerId on Shipment and its outbound events

`Shipment` gained a `customer_id` column
(`V3__add_customer_id_to_shipments.sql`), now carried on all five
`Shipment*Event` records (`Created`/`Shipped`/`InTransit`/`Delivered`/
`Returned`) and exposed on `ShipmentResponse`. This closes the "customerId
gap" flagged repeatedly in notification-service's own plan-status doc:
before this, every `Shipment*Event` was `orderId`-only, forcing
notification-service's `ShipmentNotificationConsumer` into a synchronous
`OrderClient` round trip per event just to resolve who to notify.

Populated two ways, matching this service's two shipment-creation paths:

- **Auto-creation** (`ShipmentAutoCreationServiceImpl`, triggered by
  `OrderConfirmedEvent`) — reads `customerId` directly off that event.
  oms-main added it there (additive, no `schemaVersion` bump — see
  `OrderConfirmedEvent`'s own Javadoc) specifically to make this possible.
- **Manual REST creation** (`ShipmentServiceImpl.createShipment`) — reads
  it off `OrderClientResponse`, the same `OrderClient.getOrder(...)` call
  this path already makes to validate the order exists. `ShipmentRequest`
  itself does NOT carry `customerId` — an API caller creating a shipment
  manually shouldn't need to already know and supply it when it's fully
  derivable from the order.

`customer_id` is nullable and **not backfilled** — every shipment created
from this migration forward gets it populated, but any shipment that
already existed keeps a `null` value unless someone runs a one-off backfill
against oms-main/customer-service. A consumer relying on this field should
treat `null` the same way it already treats an absent phone/push-token: no
data on file, not an error.

## Security

JWT *verification* only — no signing/issuing here (`spring-boot-starter-oauth2-resource-server`).
Tokens are checked against oms-main's JWKS endpoint
(`spring.security.oauth2.resourceserver.jwt.jwk-set-uri`). Outbound calls to
oms-main via `OrderClient` forward the inbound request's own
already-verified `Authorization` header unchanged (`AuthHeaderForwardingInterceptor`)
rather than using a separate service-identity credential — this only works
on a thread handling an inbound servlet request, which is true of the one
call site that exists today (`ShipmentServiceImpl.createShipment`).

## Error codes

| Code | Meaning | HTTP status |
|---|---|---|
| `ESH100` | Shipment not found | 404 |
| `ESH101` | Illegal shipment status transition | 409 |
| `EOR100` | Referenced order not found | 404 |
| `EOR500` | Order service (oms-main) unreachable/unavailable | 503 |

`ESH100`/`ESH101`/`EOR100` are unchanged from oms-main; `EOR500` is new,
covering `OrderClient` failures the circuit breaker or timeout surface as
something other than a clean 404.

## Running locally

Fold `docker-compose.snippet.yml`'s `shipment-db` / `shipment-service` blocks
into `oms-main`'s existing `docker-compose.yml`, then:

```
docker compose up shipment-db shipment-service
```

Ports: app `8084`, actuator/management `8094`, Postgres `5435` — chosen to
not collide with `product-service`'s `8082`/`8091`/`5433` or
`customer-service`'s `8083`/`8092`/`5434`.

As of Stage 7 (Phase 4 of the microservices-prep plan), this is already
folded into `oms-main`'s own `docker-compose.yml` (its `shipment-db` /
`shipment-service` blocks) — the snippet above is what to copy if you're
setting up a fresh checkout of `oms-main` that doesn't have it yet, not a
step you need to repeat if you already have an up-to-date `oms-main`.

## Deployment (Kubernetes)

`k8s/` mirrors `oms-main`'s own `k8s/` directory: the same web/worker
`Deployment` split (`APP_PROCESS_ROLE`), a `Service` + HPA for web, a KEDA
`ScaledObject` for worker (Kafka consumer lag on `oms-shipment-service` +
this service's own outbox depth), and a `PodDisruptionBudget` for both. See
`k8s/README.md` for the full file list and how to apply it.

Two things worth knowing before treating it as done:

- **No Vault integration yet** — `DB_USERNAME`/`DB_PASSWORD` are a plain
  Kubernetes `Secret` (see `k8s/01-secret.example.yaml`), unlike `oms-main`'s
  own manifests, which resolve those from Vault. Revisit alongside
  `oms-main`'s Vault setup if this service's real deployment needs it.
- **No Ingress at all** — this service was never externally reachable in
  the first place (`oms-gateway` is the only caller, routing here
  in-cluster), so there's nothing superseded to keep around the way
  `oms-main`'s own (commented-out) `04-ingress.yaml` is.

Metrics are scraped into `oms-main`'s existing shared Prometheus instance —
this service doesn't provision its own (see `k8s/README.md`'s "Metrics —
shared Prometheus, dedicated dashboard" section). Dashboarding is its own
file, not a row bolted onto `oms-main`'s: `shipment-service-overview.json`
in `oms-main`'s `monitoring/grafana/dashboards/`, matching the pattern
`product-service-overview.json` already established there rather than the
row-in-the-shared-dashboard approach this service briefly used before. A
standalone file needs no shared-JSON surgery to add or change, and it's
ready to move if this dashboard ever travels with this repo instead of
oms-main's — a row baked into `oms-overview.json` wasn't.

## Distributed tracing

`micrometer-tracing-bridge-otel` + `spring-boot-starter-opentelemetry`,
`traceId`/`spanId` in the console log pattern, spans exported to oms-main's
Tempo instance (`OTLP_TRACING_ENDPOINT`/`management.opentelemetry.tracing.export.otlp.endpoint`).

`OrderClient`'s outbound calls to oms-main carry the current `traceparent`,
so a manual shipment creation shows up as one connected trace spanning both
services. There's nothing calling *into* this service with a `traceparent`
yet (no `ShipmentClient` in oms-main), so inbound requests still start a
fresh trace here.

**Known gap, shared with product-service/customer-service:** this service's
own outbox (`OutboxEvent`/`OutboxPublisher`) doesn't carry trace context —
no `trace_id`/`span_id` columns, no `OutboxTraceLinking` equivalent (see
oms-main's `V21__add_trace_context_to_outbox_events.sql` and that class's
Javadoc for why the outbox pattern needs it). A `ShipmentCreated`/`Shipped`/
etc. event published from here won't carry a span link back to whatever
caused it — neither the manual REST path nor the Kafka auto-creation path.

## Extraction context

This is the third of `oms-main`'s modules extracted this way, and the
furthest along:

- Product's and Customer's own extractions stopped at "self-contained,
  runnable service, no HTTP client yet" for their first stage — any client
  call was added later, if at all.
- Shipment's extraction shipped its HTTP client (`OrderClient`, Stage 2) from
  the start, since a manual shipment creation genuinely needs to confirm the
  order exists and there's no local `Order` table to check against anymore.
- `oms-main`'s side of the cutover has already happened too: the data
  migration (see `docs/stage3-data-cutover-runbook-shipment.md` in
  `oms-main`) and the removal of the monolith's own `shipment` package and
  `oms_shipment` schema (`V22__drop_oms_shipment_schema.sql`).

Everything domain-specific — entity shape, status/carrier enums, the
transition rules, DTOs, mapper, both search implementations, pagination/
sorting, `ESH100`/`ESH101`/`EOR100` — is a direct carry-over from oms-main's
`shipment` package. `EOR500` and the whole `OrderClient`/resilience4j/
`AuthHeaderForwardingInterceptor` stack are new to this extraction, since
oms-main's in-process `OrderService` call became an out-of-process HTTP call.

### Action items completed

- New Spring Boot project skeleton (own `pom.xml`, own `application.properties`)
- Shipment domain code carried over: entity, `ShipmentStatus`,
  `ShippingCarrier`, repository, specification, service/impl, controller,
  mapper, exceptions, status-transition validation
- `ShipmentAutoCreationServiceImpl` + `OrderConfirmedShipmentConsumer` for the
  Kafka-driven auto-creation path
- `OrderClient` + `OrderClientConfig` + `AuthHeaderForwardingInterceptor` for
  the manual-creation validation path, with resilience4j retry/circuit-breaker
- Own outbox: `OutboxEvent`, `OutboxEventRepository`, `OutboxPublisher`,
  `OutboxService`, plus `ShipmentEventFactory`
- Own Flyway history: `V1__create_shipments_table.sql` +
  `V2__create_outbox_events_table.sql`
- Kafka producer config for `oms.shipment.events` and consumer config for
  `oms.order.events`
- `Dockerfile` + `docker-compose.snippet.yml` so it's runnable standalone,
  now folded into `oms-main`'s own `docker-compose.yml` too (Stage 7)
- `k8s/` — full web/worker Deployment split, Service, HPA, KEDA
  ScaledObject, PodDisruptionBudget, ServiceAccount (Stage 7); scraped into
  `oms-main`'s shared Prometheus/Grafana rather than provisioning a
  separate monitoring stack
- Tests carried over and adapted: `ShipmentAutoCreationServiceImplTest`,
  `ShipmentRepositoryTest`, `ShipmentControllerTest`
- Tests added fresh (Stage 6, none of these existed even pre-extraction):
  `ShipmentServiceImplTest` (core service logic — every status transition,
  create/delete/search), `OrderClientContractTest` (WireMock-backed —
  confirms `OrderClient` actually speaks oms-main's real HTTP contract),
  `OrderClientResilienceTest` (WireMock-backed — retry, timeout, and
  circuit-breaker behavior under real failure conditions)
