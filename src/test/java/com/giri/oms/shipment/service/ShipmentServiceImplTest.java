package com.giri.oms.shipment.service;

import com.giri.oms.common.dto.PagedResponse;
import com.giri.oms.common.exception.InvalidSortFieldException;
import com.giri.oms.messaging.event.EventType;
import com.giri.oms.messaging.event.ShipmentCreatedEvent;
import com.giri.oms.messaging.event.ShipmentDeliveredEvent;
import com.giri.oms.messaging.event.ShipmentEventFactory;
import com.giri.oms.messaging.event.ShipmentInTransitEvent;
import com.giri.oms.messaging.event.ShipmentReturnedEvent;
import com.giri.oms.messaging.event.ShipmentShippedEvent;
import com.giri.oms.messaging.outbox.OutboxService;
import com.giri.oms.orderclient.dto.OrderClientResponse;
import com.giri.oms.orderclient.exception.OrderNotFoundException;
import com.giri.oms.orderclient.exception.OrderServiceUnavailableException;
import com.giri.oms.orderclient.service.OrderClient;
import com.giri.oms.shipment.dto.ShipmentRequest;
import com.giri.oms.shipment.dto.ShipmentResponse;
import com.giri.oms.shipment.entity.Shipment;
import com.giri.oms.shipment.entity.ShipmentStatus;
import com.giri.oms.shipment.entity.ShippingCarrier;
import com.giri.oms.shipment.exception.IllegalShipmentStateException;
import com.giri.oms.shipment.exception.ShipmentNotFoundException;
import com.giri.oms.shipment.mapper.ShipmentMapper;
import com.giri.oms.shipment.repository.ShipmentRepository;
import com.giri.oms.shipment.service.impl.ShipmentServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pure unit tests — no Spring context, no DB. Repository, mapper, OrderClient,
 * ShipmentEventFactory, and OutboxService are all mocked so these run in
 * milliseconds and only exercise ShipmentServiceImpl's own logic — same
 * shape as ProductServiceImplTest/CustomerServiceImplTest in the sibling
 * services.
 * <p>
 * Fixed {@link Clock} rather than the real system clock, since
 * updateShipmentStatus stamps shippedAt/deliveredAt off it — an assertion
 * like {@code shippedAt equals FIXED_INSTANT} would be flaky against
 * {@code Clock.systemDefaultZone()}.
 */
@ExtendWith(MockitoExtension.class)
class ShipmentServiceImplTest {

    @Mock
    private ShipmentRepository shipmentRepository;

    @Mock
    private OrderClient orderClient;

    @Mock
    private ShipmentMapper shipmentMapper;

    @Mock
    private ShipmentEventFactory shipmentEventFactory;

    @Mock
    private OutboxService outboxService;

    private Clock clock;

    private ShipmentServiceImpl shipmentService;

    private static final Long SHIPMENT_ID = 1L;
    private static final Long ORDER_ID = 100L;
    private static final Long CUSTOMER_ID = 7L;
    private static final Instant FIXED_INSTANT = Instant.parse("2026-07-15T12:00:00Z");

    private Shipment shipment;
    private ShipmentResponse shipmentResponse;

    @BeforeEach
    void setUp() {
        // Fixed instant, not fixed(..., ZoneOffset.UTC) reused across a whole
        // test class as a static constant — each test that needs "now" reads
        // through this clock, keeping shippedAt/deliveredAt assertions exact
        // rather than "close to now".
        clock = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

        // Constructed manually (not @InjectMocks) because Clock isn't a
        // Mockito @Mock here — a mocked Clock would need every method
        // stubbed individually for LocalDateTime.now(clock) to work at all,
        // whereas a real fixed Clock just works.
        shipmentService = new ShipmentServiceImpl(
                shipmentRepository, orderClient, shipmentMapper, clock, shipmentEventFactory, outboxService);

        shipment = new Shipment();
        shipment.setId(SHIPMENT_ID);
        shipment.setOrderId(ORDER_ID);
        shipment.setCustomerId(CUSTOMER_ID);
        shipment.setCarrier(ShippingCarrier.UPS);
        shipment.setStatus(ShipmentStatus.PENDING);

        shipmentResponse = new ShipmentResponse(
                SHIPMENT_ID, ORDER_ID, CUSTOMER_ID, ShippingCarrier.UPS, ShipmentStatus.PENDING,
                null, null, null, LocalDateTime.now(clock), LocalDateTime.now(clock));
    }

    @Nested
    class CreateShipment {

        @Test
        void savesAndReturnsMappedResponse_whenOrderExists() {
            ShipmentRequest request = new ShipmentRequest(ORDER_ID, ShippingCarrier.UPS);
            when(orderClient.getOrder(ORDER_ID)).thenReturn(new OrderClientResponse(ORDER_ID, CUSTOMER_ID));
            when(shipmentRepository.save(any(Shipment.class))).thenReturn(shipment);
            when(shipmentMapper.mapToShipmentResponse(shipment)).thenReturn(shipmentResponse);
            when(shipmentEventFactory.created(any(), any(), any(), any(), any()))
                    .thenReturn(new ShipmentCreatedEvent(UUID.randomUUID(), SHIPMENT_ID, ORDER_ID, CUSTOMER_ID, ShippingCarrier.UPS, LocalDateTime.now(clock)));
            when(shipmentEventFactory.aggregateType()).thenReturn("Shipment");
            when(shipmentEventFactory.aggregateId(any())).thenReturn(SHIPMENT_ID.toString());
            when(shipmentEventFactory.topic()).thenReturn("oms.shipment.events");
            when(shipmentEventFactory.partitionKey(any())).thenReturn(SHIPMENT_ID.toString());

            ShipmentResponse result = shipmentService.createShipment(request);

            assertThat(result).isEqualTo(shipmentResponse);

            ArgumentCaptor<Shipment> savedCaptor = ArgumentCaptor.forClass(Shipment.class);
            verify(shipmentRepository).save(savedCaptor.capture());
            assertThat(savedCaptor.getValue().getOrderId()).isEqualTo(ORDER_ID);
            assertThat(savedCaptor.getValue().getCarrier()).isEqualTo(ShippingCarrier.UPS);
            assertThat(savedCaptor.getValue().getStatus()).isEqualTo(ShipmentStatus.PENDING);

            verify(outboxService).enqueue(
                    any(), eq("Shipment"), eq(SHIPMENT_ID.toString()), eq(EventType.SHIPMENT_CREATED),
                    eq("oms.shipment.events"), eq(SHIPMENT_ID.toString()), any(ShipmentCreatedEvent.class));
        }

        @Test
        void propagatesOrderNotFoundException_andNeverCreatesAShipment() {
            ShipmentRequest request = new ShipmentRequest(999L, ShippingCarrier.UPS);
            when(orderClient.getOrder(999L)).thenThrow(new OrderNotFoundException(999L));

            assertThatThrownBy(() -> shipmentService.createShipment(request))
                    .isInstanceOf(OrderNotFoundException.class);

            verify(shipmentRepository, never()).save(any());
            verifyNoInteractions(outboxService);
        }

        @Test
        void propagatesOrderServiceUnavailableException_andNeverCreatesAShipment() {
            // The order might well exist — oms-main just couldn't be reached in
            // time (timeout/5xx/open circuit breaker). Same "fail the request,
            // don't guess" reasoning as OrderClientImpl's own Javadoc: no
            // shipment gets created against an unconfirmed existence check.
            ShipmentRequest request = new ShipmentRequest(ORDER_ID, ShippingCarrier.UPS);
            when(orderClient.getOrder(ORDER_ID))
                    .thenThrow(new OrderServiceUnavailableException(ORDER_ID, new RuntimeException("timeout")));

            assertThatThrownBy(() -> shipmentService.createShipment(request))
                    .isInstanceOf(OrderServiceUnavailableException.class);

            verify(shipmentRepository, never()).save(any());
            verifyNoInteractions(outboxService);
        }
    }

    @Nested
    class GetShipmentById {

        @Test
        void returnsMappedResponse_whenShipmentExists() {
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));
            when(shipmentMapper.mapToShipmentResponse(shipment)).thenReturn(shipmentResponse);

            ShipmentResponse result = shipmentService.getShipmentById(SHIPMENT_ID);

            assertThat(result).isEqualTo(shipmentResponse);
        }

        @Test
        void throwsShipmentNotFoundException_whenShipmentDoesNotExist() {
            when(shipmentRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> shipmentService.getShipmentById(99L))
                    .isInstanceOf(ShipmentNotFoundException.class)
                    .hasMessageContaining("99");

            verify(shipmentMapper, never()).mapToShipmentResponse(any());
        }
    }

    @Nested
    class GetAllShipments {

        @Test
        void returnsPagedResponse_whenSortFieldIsValid() {
            Page<Shipment> shipmentPage = new PageImpl<>(List.of(shipment));
            when(shipmentRepository.findAll(any(Pageable.class))).thenReturn(shipmentPage);
            when(shipmentMapper.mapToShipmentResponse(shipment)).thenReturn(shipmentResponse);

            PagedResponse<ShipmentResponse> result = shipmentService.getAllShipments(0, 10, "id", "asc");

            assertThat(result.getContent()).containsExactly(shipmentResponse);
            assertThat(result.getTotalElements()).isEqualTo(1);
        }

        @Test
        void throwsInvalidSortFieldException_whenSortFieldIsNotAllowed() {
            assertThatThrownBy(() -> shipmentService.getAllShipments(0, 10, "secretInternalField", "asc"))
                    .isInstanceOf(InvalidSortFieldException.class)
                    .hasMessageContaining("secretInternalField");

            verifyNoInteractions(shipmentRepository);
        }

        @Test
        void sortsDescending_whenSortDirIsDesc() {
            when(shipmentRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(shipment)));
            when(shipmentMapper.mapToShipmentResponse(any())).thenReturn(shipmentResponse);

            shipmentService.getAllShipments(0, 10, "status", "desc");

            ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
            verify(shipmentRepository).findAll(pageableCaptor.capture());
            assertThat(pageableCaptor.getValue().getSort().getOrderFor("status").isDescending()).isTrue();
        }
    }

    @Nested
    class UpdateShipmentStatus {

        // Deliberately no shared @BeforeEach stubbing save/mapper/event-factory
        // metadata here (there used to be one) — Mockito's strict stubs (the
        // MockitoExtension default) flag a stub as unnecessary if a given test
        // never reaches it, and the rejection/not-found tests below all throw
        // before ever calling save/mapper/enqueue. Each success-path test stubs
        // only what it actually exercises instead.

        @Test
        void pendingToShipped_stampsShippedAtAndPublishesShipmentShippedEvent() {
            shipment.setStatus(ShipmentStatus.PENDING);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));
            when(shipmentRepository.save(any(Shipment.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(shipmentEventFactory.shipped(any(), any(), any(), any(), any(), any()))
                    .thenReturn(new ShipmentShippedEvent(UUID.randomUUID(), SHIPMENT_ID, ORDER_ID, CUSTOMER_ID, "1Z999", LocalDateTime.now(clock), LocalDateTime.now(clock)));
            when(shipmentEventFactory.aggregateType()).thenReturn("Shipment");
            when(shipmentEventFactory.aggregateId(any())).thenReturn(SHIPMENT_ID.toString());
            when(shipmentEventFactory.topic()).thenReturn("oms.shipment.events");
            when(shipmentEventFactory.partitionKey(any())).thenReturn(SHIPMENT_ID.toString());

            shipmentService.updateShipmentStatus(SHIPMENT_ID, ShipmentStatus.SHIPPED, "1Z999");

            assertThat(shipment.getStatus()).isEqualTo(ShipmentStatus.SHIPPED);
            assertThat(shipment.getTrackingNumber()).isEqualTo("1Z999");
            assertThat(shipment.getShippedAt()).isEqualTo(LocalDateTime.now(clock));

            verify(outboxService).enqueue(
                    any(), eq("Shipment"), eq(SHIPMENT_ID.toString()), eq(EventType.SHIPMENT_SHIPPED),
                    eq("oms.shipment.events"), eq(SHIPMENT_ID.toString()), any(ShipmentShippedEvent.class));
        }

        @Test
        void shippedToInTransit_publishesShipmentInTransitEvent_andDoesNotRestampShippedAt() {
            LocalDateTime originalShippedAt = LocalDateTime.now(clock).minusDays(1);
            shipment.setStatus(ShipmentStatus.SHIPPED);
            shipment.setShippedAt(originalShippedAt);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));
            when(shipmentRepository.save(any(Shipment.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(shipmentEventFactory.inTransit(any(), any(), any(), any()))
                    .thenReturn(new ShipmentInTransitEvent(UUID.randomUUID(), SHIPMENT_ID, ORDER_ID, CUSTOMER_ID, LocalDateTime.now(clock)));

            shipmentService.updateShipmentStatus(SHIPMENT_ID, ShipmentStatus.IN_TRANSIT, null);

            assertThat(shipment.getStatus()).isEqualTo(ShipmentStatus.IN_TRANSIT);
            // shippedAt is only ever stamped on the PENDING -> SHIPPED transition
            // (see ShipmentServiceImpl) — a later transition must not clobber it.
            assertThat(shipment.getShippedAt()).isEqualTo(originalShippedAt);

            verify(outboxService).enqueue(
                    any(), any(), any(), eq(EventType.SHIPMENT_IN_TRANSIT), any(), any(), any(ShipmentInTransitEvent.class));
        }

        @Test
        void inTransitToDelivered_stampsDeliveredAtAndPublishesShipmentDeliveredEvent() {
            shipment.setStatus(ShipmentStatus.IN_TRANSIT);
            shipment.setShippedAt(LocalDateTime.now(clock).minusDays(2));
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));
            when(shipmentRepository.save(any(Shipment.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(shipmentEventFactory.delivered(any(), any(), any(), any(), any()))
                    .thenReturn(new ShipmentDeliveredEvent(UUID.randomUUID(), SHIPMENT_ID, ORDER_ID, CUSTOMER_ID, LocalDateTime.now(clock), LocalDateTime.now(clock)));

            shipmentService.updateShipmentStatus(SHIPMENT_ID, ShipmentStatus.DELIVERED, null);

            assertThat(shipment.getStatus()).isEqualTo(ShipmentStatus.DELIVERED);
            assertThat(shipment.getDeliveredAt()).isEqualTo(LocalDateTime.now(clock));

            verify(outboxService).enqueue(
                    any(), any(), any(), eq(EventType.SHIPMENT_DELIVERED), any(), any(), any(ShipmentDeliveredEvent.class));
        }

        @Test
        void shippedToReturned_publishesShipmentReturnedEvent() {
            shipment.setStatus(ShipmentStatus.SHIPPED);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));
            when(shipmentRepository.save(any(Shipment.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(shipmentEventFactory.returned(any(), any(), any(), any()))
                    .thenReturn(new ShipmentReturnedEvent(UUID.randomUUID(), SHIPMENT_ID, ORDER_ID, CUSTOMER_ID, LocalDateTime.now(clock)));

            shipmentService.updateShipmentStatus(SHIPMENT_ID, ShipmentStatus.RETURNED, null);

            assertThat(shipment.getStatus()).isEqualTo(ShipmentStatus.RETURNED);
            verify(outboxService).enqueue(
                    any(), any(), any(), eq(EventType.SHIPMENT_RETURNED), any(), any(), any(ShipmentReturnedEvent.class));
        }

        @Test
        void inTransitToReturned_alsoPublishesShipmentReturnedEvent() {
            // Same event shape regardless of which prior status RETURNED came
            // from — see ShipmentServiceImpl.enqueueTransitionEvent's Javadoc.
            shipment.setStatus(ShipmentStatus.IN_TRANSIT);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));
            when(shipmentRepository.save(any(Shipment.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(shipmentEventFactory.returned(any(), any(), any(), any()))
                    .thenReturn(new ShipmentReturnedEvent(UUID.randomUUID(), SHIPMENT_ID, ORDER_ID, CUSTOMER_ID, LocalDateTime.now(clock)));

            shipmentService.updateShipmentStatus(SHIPMENT_ID, ShipmentStatus.RETURNED, null);

            assertThat(shipment.getStatus()).isEqualTo(ShipmentStatus.RETURNED);
            verify(outboxService).enqueue(
                    any(), any(), any(), eq(EventType.SHIPMENT_RETURNED), any(), any(), any(ShipmentReturnedEvent.class));
        }

        @ParameterizedTest
        @EnumSource(value = ShipmentStatus.class, names = {"PENDING", "IN_TRANSIT", "DELIVERED", "RETURNED"})
        void rejectsIllegalTransition_fromPending(ShipmentStatus illegalTarget) {
            // From PENDING, only -> SHIPPED is legal — everything else in this
            // list (including staying PENDING) must be rejected.
            shipment.setStatus(ShipmentStatus.PENDING);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));

            assertThatThrownBy(() -> shipmentService.updateShipmentStatus(SHIPMENT_ID, illegalTarget, null))
                    .isInstanceOf(IllegalShipmentStateException.class);

            verify(shipmentRepository, never()).save(any());
            verifyNoInteractions(outboxService);
        }

        @Test
        void rejectsAnyTransition_fromDelivered_becauseItIsTerminal() {
            shipment.setStatus(ShipmentStatus.DELIVERED);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));

            assertThatThrownBy(() -> shipmentService.updateShipmentStatus(SHIPMENT_ID, ShipmentStatus.RETURNED, null))
                    .isInstanceOf(IllegalShipmentStateException.class);

            verify(shipmentRepository, never()).save(any());
            verifyNoInteractions(outboxService);
        }

        @Test
        void rejectsAnyTransition_fromReturned_becauseItIsTerminal() {
            shipment.setStatus(ShipmentStatus.RETURNED);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));

            assertThatThrownBy(() -> shipmentService.updateShipmentStatus(SHIPMENT_ID, ShipmentStatus.SHIPPED, null))
                    .isInstanceOf(IllegalShipmentStateException.class);

            verify(shipmentRepository, never()).save(any());
            verifyNoInteractions(outboxService);
        }

        @Test
        void throwsShipmentNotFoundException_whenShipmentDoesNotExist() {
            when(shipmentRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> shipmentService.updateShipmentStatus(99L, ShipmentStatus.SHIPPED, null))
                    .isInstanceOf(ShipmentNotFoundException.class);

            verify(shipmentRepository, never()).save(any());
            verifyNoInteractions(outboxService);
        }
    }

    @Nested
    class DeleteShipment {

        @Test
        void deletes_whenShipmentIsPending() {
            shipment.setStatus(ShipmentStatus.PENDING);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));

            shipmentService.deleteShipment(SHIPMENT_ID);

            verify(shipmentRepository).deleteById(SHIPMENT_ID);
        }

        @Test
        void deletes_whenShipmentIsReturned() {
            shipment.setStatus(ShipmentStatus.RETURNED);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));

            shipmentService.deleteShipment(SHIPMENT_ID);

            verify(shipmentRepository).deleteById(SHIPMENT_ID);
        }

        @ParameterizedTest
        @EnumSource(value = ShipmentStatus.class, names = {"SHIPPED", "IN_TRANSIT", "DELIVERED"})
        void rejectsDelete_whenShipmentIsInAnInFlightOrTerminalDeliveredStatus(ShipmentStatus status) {
            shipment.setStatus(status);
            when(shipmentRepository.findById(SHIPMENT_ID)).thenReturn(Optional.of(shipment));

            assertThatThrownBy(() -> shipmentService.deleteShipment(SHIPMENT_ID))
                    .isInstanceOf(IllegalShipmentStateException.class);

            verify(shipmentRepository, never()).deleteById(anyLong());
        }

        @Test
        void throwsShipmentNotFoundException_whenShipmentDoesNotExist_andNeverDeletes() {
            when(shipmentRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> shipmentService.deleteShipment(99L))
                    .isInstanceOf(ShipmentNotFoundException.class);

            verify(shipmentRepository, never()).deleteById(anyLong());
        }
    }

    @Nested
    class SearchShipments {

        @Test
        void delegatesToRepositoryAndMapsResults() {
            Page<Shipment> shipmentPage = new PageImpl<>(List.of(shipment));
            Pageable pageable = PageRequest.of(0, 10);

            when(shipmentRepository.searchShipments(ORDER_ID, ShipmentStatus.PENDING, ShippingCarrier.UPS, pageable))
                    .thenReturn(shipmentPage);
            when(shipmentMapper.mapToShipmentResponse(shipment)).thenReturn(shipmentResponse);

            Page<ShipmentResponse> result = shipmentService.searchShipments(
                    ORDER_ID, ShipmentStatus.PENDING, ShippingCarrier.UPS, pageable);

            assertThat(result.getContent()).containsExactly(shipmentResponse);
        }

        @Test
        void rejectsUnknownSortField_beforeReachingTheRepository() {
            Pageable pageable = PageRequest.of(0, 10, org.springframework.data.domain.Sort.by("secretInternalField"));

            assertThatThrownBy(() -> shipmentService.searchShipments(null, null, null, pageable))
                    .isInstanceOf(InvalidSortFieldException.class);

            verifyNoInteractions(shipmentRepository);
        }
    }

    @Nested
    class SearchShipmentsBySpecification {

        @Test
        void delegatesToRepositoryAndMapsResults() {
            Page<Shipment> shipmentPage = new PageImpl<>(List.of(shipment));
            Pageable pageable = PageRequest.of(0, 10);

            when(shipmentRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class), any(Pageable.class)))
                    .thenReturn(shipmentPage);
            when(shipmentMapper.mapToShipmentResponse(shipment)).thenReturn(shipmentResponse);

            Page<ShipmentResponse> result = shipmentService.searchShipmentsBySpecification(
                    ORDER_ID, null, null, pageable);

            assertThat(result.getContent()).containsExactly(shipmentResponse);
        }
    }
}
