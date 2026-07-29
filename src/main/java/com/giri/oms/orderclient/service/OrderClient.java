package com.giri.oms.orderclient.service;

import com.giri.oms.orderclient.dto.OrderClientResponse;

/**
 * shipment-service's client to oms-main's order endpoint. Used only by
 * ShipmentServiceImpl.createShipment (the manual/REST creation path) as an
 * existence check before creating a shipment record — the event-triggered
 * path (ShipmentAutoCreationServiceImpl) doesn't call this at all, since the
 * OrderConfirmedEvent it reacts to already implies the order exists.
 */
public interface OrderClient {

    /**
     * @throws com.giri.oms.orderclient.exception.OrderNotFoundException oms-main
     *         returned 404 — the order genuinely doesn't exist. Never retried,
     *         never counted against the circuit breaker (see OrderClientImpl).
     * @throws com.giri.oms.orderclient.exception.OrderServiceUnavailableException
     *         oms-main's order endpoint could not be reached in time — a timeout,
     *         a 5xx, or the circuit breaker is currently open. Deliberately no
     *         fallback/stale-data return here — the caller (a shipment creation
     *         request) fails and must be retried later.
     */
    OrderClientResponse getOrder(Long orderId);
}
