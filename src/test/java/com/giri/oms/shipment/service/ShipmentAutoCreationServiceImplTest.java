package com.giri.oms.shipment.service;

import com.giri.oms.messaging.event.EventType;
import com.giri.oms.messaging.event.OrderConfirmedEvent;
import com.giri.oms.messaging.event.ShipmentCreatedEvent;
import com.giri.oms.messaging.event.ShipmentEventFactory;
import com.giri.oms.messaging.outbox.OutboxService;
import com.giri.oms.shipment.entity.Shipment;
import com.giri.oms.shipment.entity.ShipmentStatus;
import com.giri.oms.shipment.entity.ShippingCarrier;
import com.giri.oms.shipment.repository.ShipmentRepository;
import com.giri.oms.shipment.service.impl.ShipmentAutoCreationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pure unit tests — no Spring context, no DB. ShipmentRepository,
 * ShipmentEventFactory, and OutboxService are mocked so these run in
 * milliseconds and only exercise ShipmentAutoCreationServiceImpl's own logic.
 * <p>
 * Unlike the pre-extraction version of this test, there's no OrderService/
 * OrderClient mock here at all — this class makes no synchronous call to
 * validate the order exists (see the class's own javadoc on why: the
 * OrderConfirmedEvent it's reacting to already implies the order exists),
 * so the "order not found" test case that used to exist here is gone too —
 * there's nothing left in this class that could throw it.
 * <p>
 * defaultCarrier is a @Value field, not a constructor argument, so it isn't
 * populated by @InjectMocks and has to be set manually — same reason
 * InventoryReservationServiceImplTest doesn't need this (its @Value fields are
 * only read by the mocked DistributedLockService, never by the code under test
 * directly).
 */
@ExtendWith(MockitoExtension.class)
class ShipmentAutoCreationServiceImplTest {

    @Mock
    private ShipmentRepository shipmentRepository;

    @Mock
    private ShipmentEventFactory shipmentEventFactory;

    @Mock
    private OutboxService outboxService;

    @InjectMocks
    private ShipmentAutoCreationServiceImpl shipmentAutoCreationService;

    private static final Long ORDER_ID = 1L;
    private static final Long CUSTOMER_ID = 7L;
    private static final ShippingCarrier DEFAULT_CARRIER = ShippingCarrier.OTHER;

    private OrderConfirmedEvent event;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(shipmentAutoCreationService, "defaultCarrier", DEFAULT_CARRIER);

        event = new OrderConfirmedEvent(UUID.randomUUID(), ORDER_ID, CUSTOMER_ID, LocalDateTime.now());
    }

    @Test
    void createsShipmentWithDefaultCarrierAndPendingStatus_whenNoneExistsYet() {
        when(shipmentRepository.findByOrderId(ORDER_ID)).thenReturn(List.of());
        when(shipmentRepository.save(any(Shipment.class))).thenAnswer(invocation -> {
            Shipment saved = invocation.getArgument(0);
            saved.setId(99L);
            return saved;
        });
        when(shipmentEventFactory.created(anyLong(), any(), any(), any(), any()))
                .thenReturn(new ShipmentCreatedEvent(UUID.randomUUID(), 99L, ORDER_ID, CUSTOMER_ID, DEFAULT_CARRIER, LocalDateTime.now()));
        when(shipmentEventFactory.aggregateType()).thenReturn("Shipment");
        when(shipmentEventFactory.aggregateId(any())).thenReturn("99");
        when(shipmentEventFactory.topic()).thenReturn("oms.shipment.events");
        when(shipmentEventFactory.partitionKey(any())).thenReturn("99");

        shipmentAutoCreationService.createForConfirmedOrder(event);

        ArgumentCaptor<Shipment> savedShipment = ArgumentCaptor.forClass(Shipment.class);
        verify(shipmentRepository).save(savedShipment.capture());
        assertThat(savedShipment.getValue().getOrderId()).isEqualTo(ORDER_ID);
        assertThat(savedShipment.getValue().getCustomerId()).isEqualTo(CUSTOMER_ID);
        assertThat(savedShipment.getValue().getCarrier()).isEqualTo(DEFAULT_CARRIER);
        assertThat(savedShipment.getValue().getStatus()).isEqualTo(ShipmentStatus.PENDING);

        verify(outboxService).enqueue(
                any(UUID.class),
                eq("Shipment"),
                eq("99"),
                eq(EventType.SHIPMENT_CREATED),
                eq("oms.shipment.events"),
                eq("99"),
                any(ShipmentCreatedEvent.class));
    }

    @Test
    void skipsCreation_whenAShipmentAlreadyExistsForTheOrder() {
        Shipment existing = new Shipment();
        existing.setId(50L);
        when(shipmentRepository.findByOrderId(ORDER_ID)).thenReturn(List.of(existing));

        shipmentAutoCreationService.createForConfirmedOrder(event);

        verify(shipmentRepository, never()).save(any());
        verify(outboxService, never()).enqueue(any(), any(), any(), any(), any(), any(), any());
    }
}
