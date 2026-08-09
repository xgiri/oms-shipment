package com.giri.oms.orderclient.service.impl;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

/**
 * The end-to-end half of the auth-forwarding gap AuthHeaderForwardingInterceptorTest
 * doesn't cover: that class proves the interceptor's OWN logic is correct in
 * isolation; this one proves {@link com.giri.oms.orderclient.config.OrderClientConfig}
 * actually attaches it to the real RestClient bean, by calling that
 * production method directly (see OrderClientTestSupport.buildClientViaRealConfig)
 * and confirming the header genuinely arrives at a real HTTP server —
 * neither OrderClientContractTest nor OrderClientResilienceTest exercise
 * this, since both build their RestClient by hand, bypassing OrderClientConfig
 * (and therefore the interceptor) entirely. That gap sat unfixed from when
 * this test suite was first written until now.
 */
class OrderClientAuthForwardingTest {

    private WireMockServer wireMockServer;

    private static final Long ORDER_ID = 42L;
    private static final String ORDER_PATH = "/orders/" + ORDER_ID;

    @BeforeEach
    void setUp() {
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
    }

    @AfterEach
    void tearDown() {
        wireMockServer.stop();
        // Same reasoning as AuthHeaderForwardingInterceptorTest's own
        // @AfterEach — RequestContextHolder is a ThreadLocal that would
        // otherwise leak into whichever test runs next on this thread.
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void forwardsTheCallersBearerTokenToOmsMain() {
        String token = "Bearer eyJhbGciOiJSUzI1NiJ9.example-payload.signature";
        bindInboundRequestWithAuthHeader(token);

        wireMockServer.stubFor(get(urlEqualTo(ORDER_PATH))
                .withHeader(HttpHeaders.AUTHORIZATION, matching(".*"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id\": " + ORDER_ID + "}")));

        OrderClientImpl orderClient = OrderClientTestSupport.buildClientViaRealConfig(
                "http://localhost:" + wireMockServer.port());

        orderClient.getOrder(ORDER_ID);

        wireMockServer.verify(getRequestedFor(urlEqualTo(ORDER_PATH))
                .withHeader(HttpHeaders.AUTHORIZATION, matching(java.util.regex.Pattern.quote(token))));
    }

    @Test
    void sendsNoAuthorizationHeader_whenCalledOutsideAnInboundRequest() {
        // The scenario OrderClient doesn't hit today (see
        // AuthHeaderForwardingInterceptor's own Javadoc — its one call site,
        // ShipmentServiceImpl.createShipment, is always request-triggered)
        // but is worth pinning: no request context bound means no header at
        // all reaches oms-main, not a stale or empty one.
        RequestContextHolder.resetRequestAttributes();

        wireMockServer.stubFor(get(urlEqualTo(ORDER_PATH))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id\": " + ORDER_ID + "}")));

        OrderClientImpl orderClient = OrderClientTestSupport.buildClientViaRealConfig(
                "http://localhost:" + wireMockServer.port());

        orderClient.getOrder(ORDER_ID);

        wireMockServer.verify(getRequestedFor(urlEqualTo(ORDER_PATH))
                .withoutHeader(HttpHeaders.AUTHORIZATION));
    }

    private void bindInboundRequestWithAuthHeader(String headerValue) {
        MockHttpServletRequest inboundRequest = new MockHttpServletRequest();
        inboundRequest.addHeader(HttpHeaders.AUTHORIZATION, headerValue);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(inboundRequest));
    }
}
