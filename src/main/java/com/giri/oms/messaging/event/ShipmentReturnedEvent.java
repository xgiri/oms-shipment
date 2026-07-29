package com.giri.oms.messaging.event;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Published on the SHIPPED/IN_TRANSIT -> RETURNED transition (see
 * ShipmentServiceImpl.updateShipmentStatus). No dedicated "returned at"
 * column on the Shipment entity — same reasoning as ShipmentInTransitEvent's
 * javadoc; occurredAt is this transition's only timestamp for now.
 */
public record ShipmentReturnedEvent(
        UUID eventId,
        Long shipmentId,
        Long orderId,
        LocalDateTime occurredAt
) {
}
