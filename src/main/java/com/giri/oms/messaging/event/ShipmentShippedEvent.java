package com.giri.oms.messaging.event;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Published on the PENDING -> SHIPPED transition (see ShipmentServiceImpl.updateShipmentStatus).
 * <p>
 * {@code customerId} added to close the "customerId gap" flagged repeatedly
 * in notification-service's own plan-status doc: this field was
 * orderId-only, so notification-service's ShipmentNotificationConsumer had
 * to make a synchronous OrderClient round trip per event just to resolve
 * who to notify. Sourced from {@code Shipment#customerId}, itself populated
 * either from OrderConfirmedEvent (auto-creation path) or OrderClientResponse
 * (manual REST path) at shipment-creation time — see
 * V3__add_customer_id_to_shipments.sql. Can be {@code null} for any
 * shipment created before that migration (never backfilled) — a consumer
 * relying on this should treat a null the same way it already treats an
 * absent phone/push-token: no address on file for this channel, not an
 * error.
 */
public record ShipmentShippedEvent(
        UUID eventId,
        Long shipmentId,
        Long orderId,
        Long customerId,
        String trackingNumber,
        LocalDateTime shippedAt,
        LocalDateTime occurredAt
) {
}
