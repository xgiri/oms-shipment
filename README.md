# customer-service

Stage 1 of extracting **Customer** out of `oms-main` — see the microservices-prep
plan, Phase 4. Customer follows the same playbook Product's extraction (`product-service`)
already proved out, with a few decisions that had no direct Product precedent (see below).

## What Stage 1 is

A self-contained, runnable Spring Boot application — own database, own Kafka
producer, own JWT verification. No network calls in or out of the monolith yet.
Boots, owns its data, and publishes its own events correctly on its own.

**Not in Stage 1** (unchanged from the plan): no `CustomerClient`/HTTP contract
(Stage 2), no data migration or cutover (Stage 3), no changes to
`OrderServiceImpl` in the monolith (Stage 4). `oms-main`'s `customer` package
is untouched and still running — nothing removed yet (Stage 5).

## Decisions made here without direct Product precedent

Product's Stage 1 could lean entirely on Phase 1 prep work already done in the
monolith (domain events, an outbox, soft-delete). That prep was never done for
Customer, so Stage 1 here had to make a few calls rather than just "carry over
as-is." Flagging them explicitly rather than letting them pass silently:

1. **Customer domain events are new, not carried over.** `oms-main` never had
   `CustomerCreated/Updated/Deleted` events or an outbox for Customer. This
   service defines them fresh (`messaging/event/Customer*Event.java`,
   `CustomerEventFactory`) and publishes to a **new** Kafka topic,
   `oms.customer.events`. Unlike `oms.product.events`, there is no existing
   monolith consumer analogous to `ProductEventInventoryConsumer` listening on
   it — publishing starts from zero. If any part of the monolith should
   eventually consume Customer events, that consumer doesn't exist yet and
   isn't scoped here.

2. **`deleteCustomer` stays a hard delete.** `oms-main`'s `CustomerServiceImpl.deleteCustomer`
   does an actual `DELETE`, not a status flip — carried over as-is per the
   "carry over domain code as-is" instruction, rather than converting it to
   the soft-delete pattern Product uses (Product got that conversion in Phase 1,
   ahead of its own extraction; Customer didn't). Worth a decision before
   Stage 3 (data cutover): a hard-deleted customer disappears entirely, which
   has different implications for e.g. historical order lookups than a
   discontinued product does. `CustomerDeletedEvent` is still published on
   delete and is naturally non-repeatable (a second delete on the same id
   404s via `CustomerNotFoundException` before the event would ever be
   enqueued again), but nothing here backfills a "deleted customer" read
   model anywhere.

3. **No caching.** `oms-main`'s `CustomerServiceImpl` was never annotated with
   `@Cacheable`/`@CacheEvict` the way `ProductServiceImpl` is — there's no
   existing caching behavior to carry over. This service ships without Redis
   or Spring Cache entirely (see `pom.xml`), rather than adding a cache that
   didn't exist in the monolith. Revisit if `getCustomerById` read volume ever
   calls for one.

Everything else — entity shape, DTOs, mapper, controller, repository queries
(including the Postgres full-text search), validation, pagination/sorting,
error codes (`ECU100`, `ECU101` unchanged) — is a direct carry-over from
`oms-main`'s `customer` package, with the `oms_customer.` schema qualifier
dropped since this service now owns its database outright (same reasoning as
`product-service`'s `Product` entity/repository).

## Action items completed

- New Spring Boot project skeleton (own `pom.xml`, own `application.properties`)
- Customer domain code carried over: entity, `CustomerStatus`, repository
  (full-text search intact, unqualified), service/impl, controller, mapper,
  exceptions
- Own outbox: `OutboxEvent`, `OutboxEventRepository`, `OutboxPublisher`,
  `OutboxService`, plus the new `CustomerEventFactory`
- Own Flyway history: fresh `V1__create_customers_table.sql` (seeded from the
  current shape of `oms_customer.customers`, `version` included from the
  start) + `V2__create_outbox_events_table.sql`
- Kafka producer config for the new `oms.customer.events` topic
- `Dockerfile` + `docker-compose.snippet.yml` so it's runnable standalone
- Tests carried over and adapted: `CustomerServiceImplTest`,
  `CustomerRepositoryTest`, `CustomerControllerTest`

## Running locally

Fold `docker-compose.snippet.yml`'s `customer-db` / `customer-service` blocks
into `oms-main`'s existing `docker-compose.yml`, then:

```
docker compose up customer-db customer-service
```

Ports: app `8083`, actuator/management `8092`, Postgres `5434` — chosen to
not collide with `product-service`'s `8082`/`8091`/`5433`.

## Distributed tracing

Ported from `product-service`'s own Stage 2 retrofit — see that repo's README
for the original writeup. `pom.xml` and `application.properties` were updated
the same way: `micrometer-tracing-bridge-otel` + `spring-boot-starter-opentelemetry`,
`traceId`/`spanId` added to the console log pattern, and
`management.otlp.tracing.endpoint` pointed at oms-main's Tempo instance
(`OTLP_TRACING_ENDPOINT` in the compose snippet).

One difference from product-service: there is no `CustomerClient` in
`oms-main` yet (Customer's own Stage 2 hasn't happened), so unlike
product-service — which started continuing a real trace from
`ProductClientConfig`'s `traceparent` header the moment it was retrofitted —
this service has nothing upstream to link to today. It's wired up
proactively so every inbound request already gets its own server span in the
same Tempo instance, and the moment a `CustomerClient` exists and calls in
with a `traceparent` header, this service will start joining that trace
automatically — no further changes needed here.

**Same known gap as product-service, inherited rather than newly introduced:**
this service's own outbox (`OutboxEvent`/`OutboxPublisher`) doesn't carry
trace context either — no `trace_id`/`span_id` columns, no
`OutboxTraceLinking` equivalent (see `oms-main`'s `V21__add_trace_context_to_outbox_events.sql`
and that class's Javadoc for why the outbox pattern needs it). A
`CustomerCreated`/`Updated`/`Deleted` event published from here won't carry a
span link back to the request that caused it. Same fix, same scope,
presumably worth doing for both services together whenever it happens.
