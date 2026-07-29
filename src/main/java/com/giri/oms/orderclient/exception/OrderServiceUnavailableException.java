package com.giri.oms.orderclient.exception;

import com.giri.oms.common.exception.ErrorCode;
import com.giri.oms.common.exception.ErrorCoded;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Thrown by OrderClientImpl for everything that means "oms-main's order
 * endpoint could not be reached or did not answer in time" — a timeout, a
 * 5xx response, or the circuit breaker being open (see
 * orderclient.config.OrderClientConfig and the resilience4j.* properties it's
 * configured from). Deliberately distinct from {@link OrderNotFoundException},
 * which OrderClientImpl throws instead for a 404 — that's a legitimate
 * business rejection, not a service-health problem, and the two must stay
 * distinguishable to the caller (and to the circuit breaker itself — a 404
 * must never count as a failure toward opening the circuit).
 */
@ResponseStatus(value = HttpStatus.SERVICE_UNAVAILABLE)
public class OrderServiceUnavailableException extends RuntimeException implements ErrorCoded {

    public OrderServiceUnavailableException(Long orderId, Throwable cause) {
        super(ErrorCode.ORDER_SERVICE_UNAVAILABLE.formatMessage(orderId), cause);
    }

    @Override
    public ErrorCode getErrorCode() {
        return ErrorCode.ORDER_SERVICE_UNAVAILABLE;
    }
}
