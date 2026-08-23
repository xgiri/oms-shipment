package com.giri.oms.messaging.event;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Published on the IN_TRANSIT -> DELIVERED transition (see ShipmentServiceImpl.updateShipmentStatus).
 * <p>
 * {@code customerId} added alongside the other 4 Shipment lifecycle events —
 * see ShipmentShippedEvent's own Javadoc for the shared "customerId gap"
 * reasoning.
 */
public record ShipmentDeliveredEvent(
        UUID eventId,
        Long shipmentId,
        Long orderId,
        Long customerId,
        LocalDateTime deliveredAt,
        LocalDateTime occurredAt
) {
}
