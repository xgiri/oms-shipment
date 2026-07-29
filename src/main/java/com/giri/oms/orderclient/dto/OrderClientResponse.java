package com.giri.oms.orderclient.dto;

/**
 * Deliberately NOT a reuse of oms-main's own {@code OrderResponse} — sharing
 * that class would be a compile-time coupling between two separately
 * deployed, separately versioned services. This carries only the field the
 * one call site actually uses (see ShipmentServiceImpl.createShipment,
 * which only checks that the order exists and never reads anything else off
 * the response) — not oms-main's full order shape (customerId, status,
 * totalAmount, items, ... are all left out; add them here only if and when
 * a caller actually needs one).
 */
public record OrderClientResponse(
        Long id
) {
}
