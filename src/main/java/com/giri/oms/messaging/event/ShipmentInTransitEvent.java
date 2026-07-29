package com.giri.oms.messaging.event;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Published on the SHIPPED -> IN_TRANSIT transition (see
 * ShipmentServiceImpl.updateShipmentStatus). No dedicated "in-transit at"
 * column on the Shipment entity (unlike shippedAt/deliveredAt) — occurredAt
 * is this transition's only timestamp, since nothing has needed to query it
 * as a persisted field yet. Add a column + carry it here if that changes.
 */
public record ShipmentInTransitEvent(
        UUID eventId,
        Long shipmentId,
        Long orderId,
        LocalDateTime occurredAt
) {
}
