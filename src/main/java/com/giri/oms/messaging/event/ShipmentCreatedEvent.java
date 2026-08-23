package com.giri.oms.messaging.event;

import com.giri.oms.shipment.entity.ShippingCarrier;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Published on shipment creation — both the manual/REST path
 * (ShipmentServiceImpl.createShipment) and the event-triggered auto-creation
 * path (ShipmentAutoCreationServiceImpl.createForConfirmedOrder). This is the
 * first event this service has ever published — before this, Shipment was a
 * pure consumer/data-sink with no outbound events at all.
 * <p>
 * {@code customerId} added alongside the other 4 Shipment lifecycle events —
 * see ShipmentShippedEvent's own Javadoc for the shared "customerId gap"
 * reasoning. Included here too even though nothing currently consumes it
 * for this specific event type, for schema consistency across the whole
 * lifecycle rather than fixing it per-event-type as each gets a real
 * consumer.
 */
public record ShipmentCreatedEvent(
        UUID eventId,
        Long shipmentId,
        Long orderId,
        Long customerId,
        ShippingCarrier carrier,
        LocalDateTime occurredAt
) {
}
