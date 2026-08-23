package com.giri.oms.shipment.repository;

import com.giri.oms.common.AbstractIntegrationTest;
import com.giri.oms.shipment.entity.Shipment;
import com.giri.oms.shipment.entity.ShipmentStatus;
import com.giri.oms.shipment.entity.ShippingCarrier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @DataJpaTest boots only the JPA slice (repositories, entity manager) — much
 * faster than a full @SpringBootTest, while still running against a real
 * Postgres container so native/Postgres-specific queries are validated for real.
 * <p>
 * Unlike the pre-extraction version of this test, there's no
 * Order/Customer/Product setup here at all — this service's own database has
 * no orders/customers/products tables to satisfy (order_id is a plain Long
 * column, no FK — see Shipment.java and V1__create_shipments_table.sql on
 * why). Plain hardcoded order ids stand in for what used to be real,
 * FK-backed Order rows.
 *
 * @AutoConfigureTestDatabase(replace = NONE) is required — otherwise @DataJpaTest
 * tries to swap in an embedded database, which isn't even on this project's
 * classpath, instead of using the Testcontainers-provided Postgres.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ShipmentRepositoryTest extends AbstractIntegrationTest {

    @Autowired
    private ShipmentRepository shipmentRepository;

    private static final Long ORDER_1_ID = 1L;
    private static final Long ORDER_2_ID = 2L;

    @BeforeEach
    void setUp() {
        shipmentRepository.deleteAll();

        shipmentRepository.save(shipment(ORDER_1_ID, ShippingCarrier.UPS, ShipmentStatus.PENDING));
        shipmentRepository.save(shipment(ORDER_1_ID, ShippingCarrier.FEDEX, ShipmentStatus.RETURNED));
        shipmentRepository.save(shipment(ORDER_2_ID, ShippingCarrier.USPS, ShipmentStatus.DELIVERED));
    }

    private Shipment shipment(Long orderId, ShippingCarrier carrier, ShipmentStatus status) {
        Shipment shipment = new Shipment();
        shipment.setOrderId(orderId);
        shipment.setCarrier(carrier);
        shipment.setStatus(status);
        return shipment;
    }

    @Test
    void findByOrderId_returnsAllShipmentsForThatOrder() {
        List<Shipment> results = shipmentRepository.findByOrderId(ORDER_1_ID);

        assertThat(results).hasSize(2);
    }

    @Test
    void findByStatus_returnsAllShipmentsWithThatStatus() {
        List<Shipment> results = shipmentRepository.findByStatus(ShipmentStatus.DELIVERED);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getOrderId()).isEqualTo(ORDER_2_ID);
    }

    @Test
    void searchShipments_filtersOnAllProvidedCriteria() {
        Page<Shipment> results = shipmentRepository.searchShipments(
                ORDER_1_ID, ShipmentStatus.PENDING, null, PageRequest.of(0, 10));

        assertThat(results.getContent()).hasSize(1);
        assertThat(results.getContent().get(0).getStatus()).isEqualTo(ShipmentStatus.PENDING);
    }

    @Test
    void searchShipments_filtersByCarrier() {
        Page<Shipment> results = shipmentRepository.searchShipments(
                null, null, ShippingCarrier.USPS, PageRequest.of(0, 10));

        assertThat(results.getContent()).hasSize(1);
        assertThat(results.getContent().get(0).getCarrier()).isEqualTo(ShippingCarrier.USPS);
    }

    @Test
    void searchShipments_withAllNullFilters_returnsEverything() {
        Page<Shipment> results = shipmentRepository.searchShipments(
                null, null, null, PageRequest.of(0, 10));

        assertThat(results.getTotalElements()).isEqualTo(3);
    }

    @Test
    void customerId_isNullByDefault_andPersistsCorrectlyWhenSet() {
        // Exercises the real V3__add_customer_id_to_shipments.sql migration
        // against real Postgres — none of the mocked service/controller
        // tests can verify the column actually exists with the right
        // nullability/type.
        Shipment saved = shipmentRepository.save(shipment(999L, ShippingCarrier.DHL, ShipmentStatus.PENDING));
        assertThat(saved.getCustomerId()).isNull();

        saved.setCustomerId(42L);
        Shipment updated = shipmentRepository.save(saved);

        Shipment reloaded = shipmentRepository.findById(updated.getId()).orElseThrow();
        assertThat(reloaded.getCustomerId()).isEqualTo(42L);
    }
}
