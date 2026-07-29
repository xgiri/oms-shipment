package com.giri.oms.shipment.consumer;

import com.giri.oms.common.correlation.MdcCorrelation;
import com.giri.oms.messaging.event.EventType;
import com.giri.oms.messaging.event.OrderConfirmedEvent;
import com.giri.oms.shipment.service.ShipmentAutoCreationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Auto-creates a shipment once an order is confirmed. Reads oms-main's
 * order-events topic (same topic name/contract, unchanged by the
 * extraction) as this service's own dedicated consumer group — unlike
 * oms-main, where this ran alongside the inventory and order-saga groups on
 * the same shared topic, this is now the ONLY consumer group in this
 * deployable, so it uses the plain {@code spring.kafka.consumer.group-id}
 * property directly rather than oms-main's multi-group indirection scheme
 * (that scheme exists there specifically because oms-main hosts several
 * independent consumer groups at once).
 *
 * <p>Guarded by app.process.role (see application.properties) — only active
 * on a "worker" process, or on any process at all if the property is unset.
 * Set app.process.role=web on an instance to keep it API-only.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.process.role", havingValue = "worker", matchIfMissing = true)
@RequiredArgsConstructor
public class OrderConfirmedShipmentConsumer {

    private final ShipmentAutoCreationService shipmentAutoCreationService;
    private final JsonMapper objectMapper;

    @KafkaListener(
            topics = "${app.kafka.topics.order-events}",
            groupId = "${spring.kafka.consumer.group-id}")
    public void onMessage(
            ConsumerRecord<String, String> record,
            @Header(name = "eventType", required = false) String eventType,
            @Header(name = "correlationId", required = false) String correlationId) {
        MdcCorrelation.runWithCorrelationId(correlationId, () -> handle(record, eventType));
    }

    private void handle(ConsumerRecord<String, String> record, String eventType) {
        if (!EventType.ORDER_CONFIRMED.equals(eventType)) {
            log.debug("Ignoring event of type {} on order-events topic (key={})", eventType, record.key());
            return;
        }

        OrderConfirmedEvent event = readEvent(record.value(), OrderConfirmedEvent.class);
        log.debug("Received OrderConfirmed event id={} for order id={}", event.eventId(), event.orderId());

        shipmentAutoCreationService.createForConfirmedOrder(event);
    }

    /**
     * Deserializes one event payload, tolerating unknown JSON properties —
     * see docs/event-schema-versioning.md. Deliberately overridden per-read via
     * {@code ObjectReader.without(...)} rather than on a separate globally
     * injected JsonMapper bean: the app's default {@code JsonMapper} (used for
     * REST request/response bodies) stays at Jackson's normal strict default,
     * and this override only ever applies to this one readValue call.
     */
    private <T> T readEvent(String json, Class<T> eventClass) {
        return objectMapper.readerFor(eventClass)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .readValue(json);
    }
}
