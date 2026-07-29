package com.giri.oms.messaging.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Unlike product-service/customer-service's KafkaConfig (topic declarations
 * only, no @KafkaListener in that service at all), this one also declares
 * order-events — a topic this service doesn't own (oms-main does) but reads
 * from as its own independent consumer group. Declaring it here too is
 * idempotent/defensive: if this service's Kafka admin client starts before
 * oms-main's ever has, the topic still needs to exist for the consumer to
 * subscribe to. Same partition/replica settings as oms-main's own
 * orderEventsTopic bean, since a topic's config isn't owned per-declarer.
 */
@Configuration
public class KafkaConfig {

    @Bean
    NewTopic orderEventsTopic(KafkaAppProperties kafkaAppProperties) {
        return TopicBuilder.name(kafkaAppProperties.topics().orderEvents())
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    NewTopic shipmentEventsTopic(KafkaAppProperties kafkaAppProperties) {
        return TopicBuilder.name(kafkaAppProperties.topics().shipmentEvents())
                .partitions(3)
                .replicas(1)
                .build();
    }

    // Same partition count as the source topic (not required to match, but keeps
    // things simple) — receives whatever the DefaultErrorHandler below gives up on.
    @Bean
    NewTopic shipmentEventsDeadLetterTopic(KafkaAppProperties kafkaAppProperties) {
        return TopicBuilder.name(kafkaAppProperties.topics().shipmentEvents() + ".DLT")
                .partitions(3)
                .replicas(1)
                .build();
    }

    /**
     * Applies to the one @KafkaListener in this app
     * (OrderConfirmedShipmentConsumer) — mirrors oms-main's own
     * kafkaErrorHandler bean exactly. Retries a failure 3 times, 2 seconds
     * apart, to ride out a brief DB blip without holding up the partition
     * for too long; if still failing after that, republishes the raw record
     * to "oms.order.events.DLT" instead of blocking the partition forever or
     * silently dropping the message.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate);
        return new DefaultErrorHandler(recoverer, new FixedBackOff(2000L, 3L));
    }
}
