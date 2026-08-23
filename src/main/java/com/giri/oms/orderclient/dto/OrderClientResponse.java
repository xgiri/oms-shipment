package com.giri.oms.orderclient.dto;

/**
 * Deliberately NOT a reuse of oms-main's own {@code OrderResponse} — sharing
 * that class would be a compile-time coupling between two separately
 * deployed, separately versioned services. This carries only the fields the
 * call sites actually use (see ShipmentServiceImpl.createShipment) — not
 * oms-main's full order shape (status, totalAmount, items, ... are left
 * out; add them here only if and when a caller actually needs one).
 * <p>
 * {@code customerId} was added specifically so createShipment (the manual
 * REST path) can populate {@code Shipment#customerId} the same way
 * ShipmentAutoCreationServiceImpl already does from OrderConfirmedEvent —
 * without it, a human/API-caller-created shipment would have no way to
 * capture who to notify short of adding a redundant field to
 * ShipmentRequest that the caller would have to already know and supply.
 */
public record OrderClientResponse(
        Long id,
        Long customerId
) {
}
