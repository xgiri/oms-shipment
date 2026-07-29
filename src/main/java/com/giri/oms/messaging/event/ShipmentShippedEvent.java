package com.giri.oms.messaging.event;

import java.time.LocalDateTime;
import java.util.UUID;

/** Published on the PENDING -> SHIPPED transition (see ShipmentServiceImpl.updateShipmentStatus). */
public record ShipmentShippedEvent(
        UUID eventId,
        Long shipmentId,
        Long orderId,
        String trackingNumber,
        LocalDateTime shippedAt,
        LocalDateTime occurredAt
) {
}
