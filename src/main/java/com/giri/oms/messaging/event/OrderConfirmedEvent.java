package com.giri.oms.messaging.event;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The shape this service reads off oms-main's order-events topic — not a
 * shared class with oms-main's own OrderConfirmedEvent (that would be a
 * compile-time coupling between two separately deployed services). Trimmed
 * to the two fields OrderConfirmedShipmentConsumer/ShipmentAutoCreationServiceImpl
 * actually use.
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
        LocalDateTime occurredAt
) {
}
