package com.giri.oms.messaging.event;

/**
 * Trimmed to this service's own event types, same reasoning as
 * product-service/customer-service's EventType — no business reason to know
 * ORDER_CREATED, PAYMENT_CONFIRMED, etc. exist. ORDER_CONFIRMED is the one
 * exception: unlike product-service/customer-service (pure producers), this
 * service is also a Kafka CONSUMER of oms-main's order-events topic (see
 * shipment.consumer.OrderConfirmedShipmentConsumer) — it still needs to
 * recognize that one event type to auto-create a shipment, exactly as it did
 * inside oms-main.
 */
public final class EventType {

    // Consumed, not produced by this service — see OrderConfirmedEvent and
    // OrderConfirmedShipmentConsumer. Value unchanged from oms-main's own
    // EventType: this is the same wire contract, just read from a different
    // deployable now.
    public static final String ORDER_CONFIRMED = "OrderConfirmed";

    public static final String SHIPMENT_CREATED = "ShipmentCreated";
    public static final String SHIPMENT_SHIPPED = "ShipmentShipped";
    public static final String SHIPMENT_IN_TRANSIT = "ShipmentInTransit";
    public static final String SHIPMENT_DELIVERED = "ShipmentDelivered";
    public static final String SHIPMENT_RETURNED = "ShipmentReturned";

    private EventType() {
    }
}
