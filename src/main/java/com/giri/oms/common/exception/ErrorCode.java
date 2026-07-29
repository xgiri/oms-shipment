package com.giri.oms.common.exception;

import org.springframework.http.HttpStatus;

import java.util.HashSet;
import java.util.Set;

/**
 * Trimmed from oms-main's ErrorCode: only the common/platform (CM) codes and
 * Shipment's own (SH) codes are here — CU/PR/PY/IN/AU all belonged to
 * modules that don't exist in this codebase. Values/wire format for every
 * code kept below are UNCHANGED from oms-main (SHIPMENT_NOT_FOUND is still
 * "ESH100", ILLEGAL_SHIPMENT_STATE is still "ESH101") — this is a
 * client-facing contract, so a client already handling that code needs no
 * change post-extraction.
 * <p>
 * ORDER_NOT_FOUND ("EOR100") is also carried over unchanged from oms-main —
 * OrderClient (see that package) reuses it for a 404 from oms-main's order
 * endpoint, since it's the same fact ("this order id doesn't exist"), just
 * observed over HTTP instead of in-process. ORDER_SERVICE_UNAVAILABLE
 * ("EOR500") is new: oms-main has no equivalent, since nothing there calls
 * Order as a remote service the way this one does — same reasoning as
 * PRODUCT_SERVICE_UNAVAILABLE/CUSTOMER_SERVICE_UNAVAILABLE in oms-main's own
 * ErrorCode (deliberately not reused for a 404, a different failure mode).
 * <p>
 * See oms-main's ErrorCode for the full format/stability-contract Javadoc —
 * not repeated here to avoid drift between two copies of the same prose;
 * the contract itself (append-only, code:meaning is permanent) still applies.
 */
public enum ErrorCode {

    // ---- Common / platform (CM) ----
    VALIDATION_FAILED("E", "CM", "001", HttpStatus.BAD_REQUEST,
            "One or more fields failed validation"),
    INVALID_SORT_FIELD("E", "CM", "002", HttpStatus.BAD_REQUEST,
            "Invalid sort field: %s"),
    UNAUTHENTICATED("E", "CM", "003", HttpStatus.UNAUTHORIZED,
            "A valid Bearer token is required to access this resource"),
    ACCESS_DENIED("E", "CM", "101", HttpStatus.FORBIDDEN,
            "You do not have permission to perform this action"),
    OPTIMISTIC_LOCK_CONFLICT("E", "CM", "103", HttpStatus.CONFLICT,
            "This record was modified by someone else in the meantime — please refresh and try again."),
    RESOURCE_CONFLICT("E", "CM", "105", HttpStatus.CONFLICT,
            "This request conflicts with an existing record — please check for a duplicate and try again."),
    INTERNAL_ERROR("E", "CM", "500", HttpStatus.INTERNAL_SERVER_ERROR,
            "An unexpected error occurred. Please try again later."),

    // ---- Order (OR) — OrderClient only; Order itself lives in oms-main ----
    ORDER_NOT_FOUND("E", "OR", "100", HttpStatus.NOT_FOUND,
            "Order not found with id: %d"),
    // Thrown by OrderClientImpl for a timeout, a 5xx, or an open circuit
    // breaker calling oms-main's order endpoint — see
    // OrderServiceUnavailableException. Deliberately NOT reused for a 404
    // (that's ORDER_NOT_FOUND above).
    ORDER_SERVICE_UNAVAILABLE("E", "OR", "500", HttpStatus.SERVICE_UNAVAILABLE,
            "Order service is currently unavailable (order id: %d) — please try again shortly"),

    // ---- Shipment (SH) ----
    SHIPMENT_NOT_FOUND("E", "SH", "100", HttpStatus.NOT_FOUND,
            "Shipment not found with id: %d"),
    // See ORDER_NOT_FOUND-adjacent notes elsewhere in oms-main — same
    // situation for shipments. Representative description only.
    ILLEGAL_SHIPMENT_STATE("E", "SH", "101", HttpStatus.CONFLICT,
            "Operation conflicts with the shipment's current status");

    private final String prefix;
    private final String componentId;
    private final String errorId;
    private final HttpStatus httpStatus;
    private final String messageTemplate;

    ErrorCode(String prefix, String componentId, String errorId, HttpStatus httpStatus, String messageTemplate) {
        this.prefix = prefix;
        this.componentId = componentId;
        this.errorId = errorId;
        this.httpStatus = httpStatus;
        this.messageTemplate = messageTemplate;
    }

    public String code() {
        return prefix + componentId + errorId;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String formatMessage(Object... args) {
        return String.format(messageTemplate, args);
    }

    public String sampleMessage() {
        return messageTemplate
                .replace("%d", "123")
                .replace("%s", "example");
    }

    static {
        Set<String> seen = new HashSet<>();
        for (ErrorCode value : values()) {
            if (!seen.add(value.code())) {
                throw new ExceptionInInitializerError(
                        "Duplicate ErrorCode.code() value: " + value.code() + " (on " + value.name() + ")");
            }
        }
    }
}
