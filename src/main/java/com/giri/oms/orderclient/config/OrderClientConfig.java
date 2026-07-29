package com.giri.oms.orderclient.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * RestClient wiring for calling oms-main's order endpoint — mirrors
 * oms-main's own productclient.ProductClientConfig/customerclient.CustomerClientConfig
 * exactly, just pointed the other direction (this service calling back into
 * the still-monolithic order module, rather than the monolith calling out to
 * an already-extracted service).
 * <p>
 * <b>Injects the Boot-provided {@code RestClient.Builder} bean — does NOT
 * call the static {@code RestClient.builder()} factory.</b> This is what
 * makes every call this client makes show up as one continuous trace in
 * Tempo (oms-main -> shipment-service's caller -> oms-main again), instead
 * of a disconnected trace — see pom.xml's comment on the tracing
 * dependencies. Calling {@code RestClient.builder()} directly bypasses that
 * customizer entirely with no error, it just silently stops showing up
 * connected in Tempo.
 * <p>
 * Timeout is built on {@link JdkClientHttpRequestFactory} rather than any
 * Boot-support class whose package has moved across Boot versions — see
 * oms-main's ProductClientConfig javadoc for why. This is NOT resilience4j's
 * TimeLimiter (that wraps a {@code CompletableFuture}-returning call;
 * RestClient here is synchronous/blocking) — a request-factory-level timeout
 * is the correct tool here, with CircuitBreaker/Retry layered on top in
 * OrderClientImpl.
 */
@Configuration
public class OrderClientConfig {

    @Bean
    public RestClient orderServiceRestClient(
            RestClient.Builder restClientBuilder,
            @Value("${app.orderclient.base-url}") String baseUrl,
            @Value("${app.orderclient.connect-timeout-ms:300}") long connectTimeoutMs,
            @Value("${app.orderclient.read-timeout-ms:800}") long readTimeoutMs) {

        HttpClient jdkHttpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(jdkHttpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        return restClientBuilder
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .requestInterceptor(new AuthHeaderForwardingInterceptor())
                .build();
    }
}
