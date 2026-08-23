package com.giri.oms.shipment.entity;

import com.giri.oms.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "shipments")
public class Shipment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Own dedicated database — not oms_shipment, no schema qualifier needed;
    // see the note in Product.java/ProductRepository.java (product-service)
    // on why the schema prefix from the monolith's Phase 3 schema split was
    // dropped here.
    //
    // Plain FK column, not a @ManyToOne to the order module's Order entity —
    // see ModularityTests. Existence is validated once, up front, via
    // OrderClient.getOrderById (see ShipmentServiceImpl) — the auto-creation
    // path (ShipmentAutoCreationServiceImpl) drops this check entirely,
    // trusting the OrderConfirmedEvent it was triggered by instead.
    @Column(name = "order_id", nullable = false)
    private Long orderId;

    // Added via V3 — closes the same "customerId gap" notification-service's
    // own plan-status doc flags: this service's outbound Shipment*Event
    // types were orderId-only, forcing any consumer that needs to know WHO
    // to notify (notification-service's ShipmentNotificationConsumer) into
    // an extra synchronous OrderClient hop per event. Nullable rather than
    // NOT NULL — a fresh ALTER TABLE on an already-populated table with no
    // backfill job (see V3's own comment): every shipment created from this
    // migration forward gets it populated (via OrderConfirmedEvent for the
    // auto-creation path, OrderClientResponse for the manual REST path —
    // see ShipmentAutoCreationServiceImpl/ShipmentServiceImpl), but any
    // shipment that already existed before this migration keeps a null
    // value forever unless someone runs a one-off backfill against
    // customer-service/oms-main.
    @Column(name = "customer_id")
    private Long customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ShippingCarrier carrier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ShipmentStatus status = ShipmentStatus.PENDING;

    // Carrier-assigned tracking number. Typically absent at creation time and
    // populated once the shipment actually goes out (transition to SHIPPED).
    @Column(name = "tracking_number", length = 100)
    private String trackingNumber;

    // Timestamp of the PENDING -> SHIPPED transition. Left null until then.
    @Column(name = "shipped_at")
    private LocalDateTime shippedAt;

    // Timestamp of the -> DELIVERED transition. Left null until then.
    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;
}