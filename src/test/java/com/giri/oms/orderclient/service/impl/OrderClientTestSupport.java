package com.giri.oms.orderclient.service.impl;

import com.giri.oms.orderclient.config.OrderClientConfig;
import com.giri.oms.orderclient.exception.OrderNotFoundException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpServerErrorException;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Builds a real {@code OrderClientImpl} — real RestClient, real
 * resilience4j CircuitBreaker/Retry — pointed at a caller-supplied base URL
 * (a running WireMockServer's, in every test that uses this). Deliberately
 * NOT going through Spring (no ApplicationContext, no OrderClientConfig
 * @Bean methods, no @Value injection) — OrderClientContractTest and
 * OrderClientResilienceTest both want a real HTTP round-trip and real
 * resilience4j decision-making, not a mocked collaborator, without paying
 * for a Spring context to get there.
 * <p>
 * Retry's wait-duration here (50ms) and the timeouts passed by callers are
 * deliberately much shorter than application.properties' production values
 * (200ms / 300ms / 800ms) — these tests assert BEHAVIOR (does it retry, does
 * the breaker open, does a 404 skip both), not the exact production
 * durations, and a slow test suite discourages actually running it. The
 * retry/circuit-breaker THRESHOLDS (max-attempts, sliding-window-size,
 * failure-rate-threshold, ignore/record-exceptions) are copied unchanged
 * from application.properties — those are the part of the contract worth
 * pinning exactly.
 */
final class OrderClientTestSupport {

    private OrderClientTestSupport() {
    }

    static OrderClientImpl buildClient(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        return buildClientAndRegistries(baseUrl, connectTimeout, readTimeout).client();
    }

    static OrderClientImpl buildClient(String baseUrl) {
        // 300ms/800ms match application.properties' own defaults — the right
        // choice for any test that isn't specifically exercising a timeout.
        return buildClient(baseUrl, Duration.ofMillis(300), Duration.ofMillis(800));
    }

    /**
     * Same idea as {@link #buildClient}, but the RestClient comes from
     * OrderClientConfig's real {@code orderServiceRestClient} bean method —
     * called directly, not through a Spring context — instead of being
     * hand-built here. That's the one difference that matters: this is the
     * only place in this test suite where {@link
     * com.giri.oms.orderclient.config.AuthHeaderForwardingInterceptor} is
     * actually attached the way production does it, via
     * {@code .requestInterceptor(new AuthHeaderForwardingInterceptor())} in
     * that method — every other test in this suite builds its RestClient
     * without going through OrderClientConfig at all, so the interceptor is
     * simply never in the pipeline for them (see
     * OrderClientAuthForwardingTest, the one test that actually needs this).
     * <p>
     * Passes {@code RestClient.builder()} (the static factory) as
     * OrderClientConfig's {@code RestClient.Builder} parameter, not a
     * Spring-Boot-autoconfigured one — so this still doesn't exercise the
     * Tempo-trace-continuity behavior that method's own Javadoc describes
     * (that needs the real autoconfigured bean, which needs a Spring
     * context). It exercises everything else that method does, in
     * particular the interceptor registration this exists to test.
     */
    static OrderClientImpl buildClientViaRealConfig(String baseUrl) {
        RestClient restClient = new OrderClientConfig()
                .orderServiceRestClient(RestClient.builder(), baseUrl, 300, 800);
        return new OrderClientImpl(restClient, buildCircuitBreakerRegistry(), buildRetryRegistry());
    }

    /**
     * Same client {@link #buildClient} returns, plus the registries it was
     * built from — for tests that need to inspect circuit breaker state
     * directly (e.g. {@code getState()}) rather than only observing it
     * indirectly through OrderClient's thrown exceptions.
     */
    record ClientAndRegistries(OrderClientImpl client, CircuitBreakerRegistry circuitBreakerRegistry, RetryRegistry retryRegistry) {
    }

    static ClientAndRegistries buildClientAndRegistries(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        RestClient restClient = buildRestClient(baseUrl, connectTimeout, readTimeout);
        CircuitBreakerRegistry circuitBreakerRegistry = buildCircuitBreakerRegistry();
        RetryRegistry retryRegistry = buildRetryRegistry();
        OrderClientImpl client = new OrderClientImpl(restClient, circuitBreakerRegistry, retryRegistry);
        return new ClientAndRegistries(client, circuitBreakerRegistry, retryRegistry);
    }

    private static RestClient buildRestClient(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        HttpClient jdkHttpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(jdkHttpClient);
        requestFactory.setReadTimeout(readTimeout);

        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    private static CircuitBreakerRegistry buildCircuitBreakerRegistry() {
        // Matches resilience4j.circuitbreaker.instances.orderClient in
        // application.properties, except wait-duration-in-open-state (10s in
        // prod) isn't reproduced here — the one test that opens the breaker
        // only needs it to STAY open for the duration of that single test,
        // never needs it to transition to half-open, so the prod value would
        // just make that test needlessly not run any faster; it's set to
        // match here anyway via the registry default, since no test relies
        // on a shorter value.
        // minimumNumberOfCalls is set explicitly and deliberately equal to
        // slidingWindowSize: resilience4j's own default for this is 100,
        // completely independent of slidingWindowSize — leaving it at that
        // default here would mean the breaker never evaluates a failure rate
        // at all until 100 calls happen, silently defeating a
        // slidingWindowSize of 10. See the same gap flagged in
        // application.properties (resilience4j.circuitbreaker.instances.orderClient
        // has no minimum-number-of-calls property either) — this test's
        // config intentionally does NOT reproduce that gap, since doing so
        // would make opensAfterEnoughFailures (OrderClientResilienceTest)
        // require 100 calls to ever open the breaker, not the 5 the test
        // actually sends.
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(10)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(3)
                .recordExceptions(HttpServerErrorException.class, ResourceAccessException.class)
                .ignoreExceptions(OrderNotFoundException.class)
                .build();
        return CircuitBreakerRegistry.of(config);
    }

    private static RetryRegistry buildRetryRegistry() {
        // max-attempts/retry-exceptions/ignore-exceptions match
        // resilience4j.retry.instances.orderClient exactly — wait-duration is
        // 50ms here instead of prod's 200ms, purely for test speed (see class
        // Javadoc).
        RetryConfig config = RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ofMillis(50))
                .retryExceptions(HttpServerErrorException.class, ResourceAccessException.class)
                .ignoreExceptions(OrderNotFoundException.class)
                .build();
        return RetryRegistry.of(config);
    }
}
