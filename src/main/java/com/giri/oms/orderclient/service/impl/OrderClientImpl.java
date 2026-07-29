package com.giri.oms.orderclient.service.impl;

import com.giri.oms.orderclient.dto.OrderClientResponse;
import com.giri.oms.orderclient.exception.OrderNotFoundException;
import com.giri.oms.orderclient.exception.OrderServiceUnavailableException;
import com.giri.oms.orderclient.service.OrderClient;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.function.Supplier;

/**
 * Mirrors oms-main's ProductClientImpl/CustomerClientImpl exactly — same
 * programmatic resilience4j composition (CircuitBreaker/Retry from their
 * registries, not the annotation form) so the 404-vs-everything-else
 * distinction stays explicit in code rather than depending on annotation
 * configuration. Deliberately NO fallback method/value — oms-main's order
 * endpoint being unreachable is not something this client papers over with
 * stale data; {@link #getOrder} either returns a real, current answer or
 * throws.
 */
@Slf4j
@Component
public class OrderClientImpl implements OrderClient {

    private static final String RESILIENCE_INSTANCE_NAME = "orderClient";

    private final RestClient orderServiceRestClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    public OrderClientImpl(RestClient orderServiceRestClient,
                            CircuitBreakerRegistry circuitBreakerRegistry,
                            RetryRegistry retryRegistry) {
        this.orderServiceRestClient = orderServiceRestClient;
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker(RESILIENCE_INSTANCE_NAME);
        this.retry = retryRegistry.retry(RESILIENCE_INSTANCE_NAME);
    }

    @Override
    public OrderClientResponse getOrder(Long orderId) {
        Supplier<OrderClientResponse> call = () -> doGetOrder(orderId);
        Supplier<OrderClientResponse> resilient =
                CircuitBreaker.decorateSupplier(circuitBreaker, Retry.decorateSupplier(retry, call));

        try {
            return resilient.get();
        } catch (OrderNotFoundException ex) {
            // doGetOrder already translated this from a 404 — surfacing it
            // unchanged is the point. It never reaches Retry/CircuitBreaker's
            // exception-counting logic below because OrderNotFoundException
            // isn't in either's record/retry list (see application.properties
            // resilience4j.*.instances.orderClient) — this catch is just
            // where it surfaces to the caller.
            throw ex;
        } catch (Exception ex) {
            // Everything else — a real timeout/connection failure
            // (ResourceAccessException), a 5xx (HttpServerErrorException),
            // retries exhausted, or CallNotPermittedException when the
            // breaker is open — all mean the same thing to a caller: the
            // order service could not give a real answer right now.
            log.warn("order service call failed for order id {}: {}", orderId, ex.getMessage());
            throw new OrderServiceUnavailableException(orderId, ex);
        }
    }

    private OrderClientResponse doGetOrder(Long orderId) {
        try {
            return orderServiceRestClient.get()
                    .uri("/orders/{id}", orderId)
                    .retrieve()
                    .body(OrderClientResponse.class);
        } catch (HttpClientErrorException.NotFound ex) {
            // Translated here, BEFORE this exception ever reaches the
            // Retry/CircuitBreaker decorators wrapping this supplier in
            // getOrder() above — see the class Javadoc.
            throw new OrderNotFoundException(orderId);
        }
        // Any other HttpClientErrorException (4xx other than 404),
        // HttpServerErrorException (5xx), or ResourceAccessException
        // (timeout/connection failure) propagates as-is — resilience4j's
        // instance config (application.properties) decides which of those
        // count as retryable / circuit-breaking failures.
    }
}
