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
 */
public record ShipmentCreatedEvent(
        UUID eventId,
        Long shipmentId,
        Long orderId,
        ShippingCarrier carrier,
        LocalDateTime occurredAt
) {
}
