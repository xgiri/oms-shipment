package com.giri.oms.messaging.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Carries both topics this service touches: orderEvents (consumed —
 * oms-main's existing topic/contract, unchanged) and shipmentEvents
 * (produced — new, this service's own outbox target). Unlike
 * product-service/customer-service's KafkaAppProperties (producer-only,
 * one topic each), this service is both a producer and a consumer.
 */
@ConfigurationProperties(prefix = "app.kafka")
public record KafkaAppProperties(Topics topics, Outbox outbox) {

    public record Topics(String orderEvents, String shipmentEvents) {
    }

    public record Outbox(long pollIntervalMs, int batchSize) {
    }
}
