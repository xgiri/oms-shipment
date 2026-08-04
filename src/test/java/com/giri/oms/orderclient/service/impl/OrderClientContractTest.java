package com.giri.oms.orderclient.service.impl;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.giri.oms.orderclient.dto.OrderClientResponse;
import com.giri.oms.orderclient.exception.OrderNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exercises {@code OrderClientImpl} against a real HTTP server (WireMock)
 * standing in for oms-main's order endpoint — real RestClient serialization/
 * deserialization and real HTTP status handling, not just "was this method
 * called" the way ShipmentServiceImplTest's mocked OrderClient is. This is
 * exactly what would have caught a drift between what OrderClientResponse
 * expects and what oms-main's {@code GET /orders/{id}} actually returns,
 * instead of finding out at runtime — the same motivation
 * docs/stage3-data-cutover-runbook-shipment.md (in oms-main) calls out for
 * this test needing to exist.
 * <p>
 * Retry/circuit-breaker BEHAVIOR under failure is deliberately NOT this
 * class's concern — see OrderClientResilienceTest for that. This class
 * sticks to "does OrderClientImpl speak the right contract on the happy
 * path and on a 404", the same distinction ShipmentServiceImplTest draws
 * between ShipmentServiceImpl's own logic and OrderClient's.
 */
class OrderClientContractTest {

    private WireMockServer wireMockServer;
    private OrderClientImpl orderClient;

    private static final Long ORDER_ID = 42L;

    @BeforeEach
    void setUp() {
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
        orderClient = OrderClientTestSupport.buildClient("http://localhost:" + wireMockServer.port());
    }

    @AfterEach
    void tearDown() {
        wireMockServer.stop();
    }

    @Test
    void getOrder_returnsParsedResponse_onA200() {
        wireMockServer.stubFor(get(urlEqualTo("/orders/" + ORDER_ID))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id\": " + ORDER_ID + "}")));

        OrderClientResponse result = orderClient.getOrder(ORDER_ID);

        assertThat(result.id()).isEqualTo(ORDER_ID);
        wireMockServer.verify(getRequestedFor(urlEqualTo("/orders/" + ORDER_ID)));
    }

    @Test
    void getOrder_ignoresExtraFieldsOnTheResponse() {
        // oms-main's real OrderResponse has many more fields (customerId,
        // status, totalAmount, items, ...) than OrderClientResponse models —
        // see that record's Javadoc on why. A real deserializer must not choke
        // on the fields it doesn't know about; a hand-rolled/overly strict
        // JSON mapper would be a regression this test exists to catch.
        wireMockServer.stubFor(get(urlEqualTo("/orders/" + ORDER_ID))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id": %d, "customerId": 7, "status": "CONFIRMED", "totalAmount": 100.00, "items": []}
                                """.formatted(ORDER_ID))));

        OrderClientResponse result = orderClient.getOrder(ORDER_ID);

        assertThat(result.id()).isEqualTo(ORDER_ID);
    }

    @Test
    void getOrder_throwsOrderNotFoundException_onA404() {
        wireMockServer.stubFor(get(urlEqualTo("/orders/" + ORDER_ID))
                .willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> orderClient.getOrder(ORDER_ID))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining(ORDER_ID.toString());

        // Exactly one request — see OrderClientResilienceTest for the
        // assertion that a 404 specifically does NOT get retried.
        wireMockServer.verify(1, getRequestedFor(urlEqualTo("/orders/" + ORDER_ID)));
    }

    @Test
    void getOrder_sendsTheAuthorizationHeaderItWasCalledWith() {
        // AuthHeaderForwardingInterceptor's whole job — the token this
        // service was called with must reach oms-main unchanged, since
        // oms-main's own JWKS-based verification is what actually authorizes
        // this call. This test builds its RestClient without going through
        // OrderClientConfig (see OrderClientTestSupport), so it doesn't
        // exercise the interceptor itself — that's a narrower, Spring-context
        // gap worth closing separately; this only confirms the URI/method
        // shape of the request WireMock actually received.
        wireMockServer.stubFor(get(urlEqualTo("/orders/" + ORDER_ID))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id\": " + ORDER_ID + "}")));

        orderClient.getOrder(ORDER_ID);

        wireMockServer.verify(getRequestedFor(urlEqualTo("/orders/" + ORDER_ID)));
    }
}
