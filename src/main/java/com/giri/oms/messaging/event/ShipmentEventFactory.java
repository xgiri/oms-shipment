package com.giri.oms.messaging.event;

import com.giri.oms.messaging.config.KafkaAppProperties;
import com.giri.oms.shipment.entity.ShippingCarrier;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Builds Shipment's five lifecycle events and their shared outbox routing
 * metadata. Bundled into one factory rather than five — same reasoning as
 * oms-main's ProductEventFactory: all five share the same aggregate type,
 * topic, and id/partition-key derivation, so five near-empty classes would
 * just repeat that metadata for no benefit.
 */
@Component
public class ShipmentEventFactory {

    private static final String SHIPMENT_AGGREGATE_TYPE = "Shipment";

    private final KafkaAppProperties kafkaAppProperties;
    private final Clock clock;

    public ShipmentEventFactory(KafkaAppProperties kafkaAppProperties, Clock clock) {
        this.kafkaAppProperties = kafkaAppProperties;
        this.clock = clock;
    }

    public ShipmentCreatedEvent created(Long shipmentId, Long orderId, Long customerId, ShippingCarrier carrier, UUID eventId) {
        return new ShipmentCreatedEvent(eventId, shipmentId, orderId, customerId, carrier, LocalDateTime.now(clock));
    }

    public ShipmentShippedEvent shipped(
            Long shipmentId, Long orderId, Long customerId, String trackingNumber, LocalDateTime shippedAt, UUID eventId) {
        return new ShipmentShippedEvent(eventId, shipmentId, orderId, customerId, trackingNumber, shippedAt, LocalDateTime.now(clock));
    }

    public ShipmentInTransitEvent inTransit(Long shipmentId, Long orderId, Long customerId, UUID eventId) {
        return new ShipmentInTransitEvent(eventId, shipmentId, orderId, customerId, LocalDateTime.now(clock));
    }

    public ShipmentDeliveredEvent delivered(Long shipmentId, Long orderId, Long customerId, LocalDateTime deliveredAt, UUID eventId) {
        return new ShipmentDeliveredEvent(eventId, shipmentId, orderId, customerId, deliveredAt, LocalDateTime.now(clock));
    }

    public ShipmentReturnedEvent returned(Long shipmentId, Long orderId, Long customerId, UUID eventId) {
        return new ShipmentReturnedEvent(eventId, shipmentId, orderId, customerId, LocalDateTime.now(clock));
    }

    public String aggregateType() {
        return SHIPMENT_AGGREGATE_TYPE;
    }

    public String aggregateId(Long shipmentId) {
        return shipmentId.toString();
    }

    public String partitionKey(Long shipmentId) {
        return shipmentId.toString();
    }

    public String topic() {
        return kafkaAppProperties.topics().shipmentEvents();
    }
}
