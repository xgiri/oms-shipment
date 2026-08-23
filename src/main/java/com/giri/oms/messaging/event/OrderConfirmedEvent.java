package com.giri.oms.messaging.event;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The shape this service reads off oms-main's order-events topic — not a
 * shared class with oms-main's own OrderConfirmedEvent (that would be a
 * compile-time coupling between two separately deployed services). Trimmed
 * to the fields OrderConfirmedShipmentConsumer/ShipmentAutoCreationServiceImpl
 * actually use.
 * <p>
 * {@code customerId} was added here once oms-main added it to its own
 * OrderConfirmedEvent (additive, per oms-main's own
 * docs/event-schema-versioning.md — no schemaVersion bump needed) — closes
 * the same "customerId gap" this service's own outbound Shipment*Event
 * types had before V3__add_customer_id_to_shipments.sql. See
 * ShipmentAutoCreationServiceImpl#createForConfirmedOrder, which persists
 * this straight onto the new Shipment row.
 * <p>
 * Deliberately does NOT model oms-main's {@code schemaVersion} field — this
 * consumer reads via a tolerant JsonMapper reader (see
 * OrderConfirmedShipmentConsumer.readEvent), so an extra field on the
 * incoming JSON that isn't declared here is simply ignored, exactly per
 * oms-main's docs/event-schema-versioning.md policy (additive fields are
 * safe for a consumer that doesn't know about them yet). Add it here if this
 * service ever needs to branch on it.
 */
public record OrderConfirmedEvent(
        UUID eventId,
        Long orderId,
        Long customerId,
        LocalDateTime occurredAt
) {
}
