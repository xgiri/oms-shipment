package com.giri.oms.messaging.event;

import java.time.LocalDateTime;
import java.util.UUID;

/** Published on the IN_TRANSIT -> DELIVERED transition (see ShipmentServiceImpl.updateShipmentStatus). */
public record ShipmentDeliveredEvent(
        UUID eventId,
        Long shipmentId,
        Long orderId,
        LocalDateTime deliveredAt,
        LocalDateTime occurredAt
) {
}
