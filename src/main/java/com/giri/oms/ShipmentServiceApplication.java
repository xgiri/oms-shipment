package com.giri.oms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Extracting Shipment out of oms-main (see the microservices-prep plan,
 * Phase 4). This is a standalone deployable — its own database, its own
 * Kafka producer AND consumer (see messaging.config.KafkaConfig — unlike
 * product-service/customer-service, this service both publishes its own
 * events and consumes OrderConfirmedEvent from oms-main), its own JWT
 * verification against the monolith's JWKS endpoint (see
 * security.SecurityConfig) — not a module inside oms-main anymore.
 * <p>
 * Unlike Product/Customer, nothing in oms-main calls INTO this service
 * synchronously — the only synchronous coupling runs the other way: this
 * service's own orderclient.OrderClient calls OUT to oms-main's order
 * endpoint, as an existence check on the manual/REST shipment-creation path
 * only (see ShipmentServiceImpl.createShipment). The event-triggered
 * auto-creation path (ShipmentAutoCreationServiceImpl) makes no synchronous
 * call at all, trusting the OrderConfirmedEvent it was triggered by instead.
 */
@SpringBootApplication
public class ShipmentServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ShipmentServiceApplication.class, args);
    }
}
