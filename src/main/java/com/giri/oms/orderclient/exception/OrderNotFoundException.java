package com.giri.oms.orderclient.exception;

import com.giri.oms.common.exception.ErrorCode;
import com.giri.oms.common.exception.ErrorCoded;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Thrown by OrderClientImpl when oms-main's order endpoint returns 404 for a
 * given order id — a genuine business rejection ("this order id doesn't
 * exist"), not a service-health problem. Uses {@link ErrorCode#ORDER_NOT_FOUND}
 * unchanged from oms-main's own exception of the same name/code: it's the
 * same fact, just observed over HTTP instead of in-process, so there's no
 * reason for a caller of shipment-service's API to see a different code for
 * it than a caller of oms-main's own order API would.
 */
@ResponseStatus(value = HttpStatus.NOT_FOUND)
public class OrderNotFoundException extends RuntimeException implements ErrorCoded {

    public OrderNotFoundException(Long id) {
        super(ErrorCode.ORDER_NOT_FOUND.formatMessage(id));
    }

    @Override
    public ErrorCode getErrorCode() {
        return ErrorCode.ORDER_NOT_FOUND;
    }
}
