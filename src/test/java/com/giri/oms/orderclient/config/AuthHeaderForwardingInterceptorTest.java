package com.giri.oms.orderclient.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pure unit test of the interceptor's own logic — no HTTP, no WireMock, no
 * Spring context. {@code MockClientHttpRequest}/{@code MockHttpServletRequest}
 * (both from spring-test, already on the classpath via spring-boot-starter-test)
 * stand in for the outgoing and inbound requests; {@code ClientHttpRequestExecution}
 * is the only thing actually mocked, since it's a one-method functional
 * interface with nothing meaningful to fake otherwise.
 * <p>
 * See OrderClientAuthForwardingTest for the complementary end-to-end
 * check — this class proves the interceptor's logic is correct in
 * isolation; that one proves OrderClientConfig actually wires it onto the
 * real RestClient. Neither alone closes the whole gap.
 */
class AuthHeaderForwardingInterceptorTest {

    private final AuthHeaderForwardingInterceptor interceptor = new AuthHeaderForwardingInterceptor();

    @AfterEach
    void clearRequestContext() {
        // RequestContextHolder is a ThreadLocal. Without this, whichever
        // MockHttpServletRequest one test binds leaks into whatever test
        // runs next on the same thread — JUnit reuses threads within a test
        // class by default, so this isn't a hypothetical.
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void forwardsTheCurrentRequestsAuthorizationHeaderUnchanged() throws IOException {
        String token = "Bearer eyJhbGciOiJSUzI1NiJ9.example-payload.signature";
        bindInboundRequestWithAuthHeader(token);

        MockClientHttpRequest outgoingRequest = newOutgoingRequest();
        ClientHttpRequestExecution execution = mockExecution();

        ClientHttpResponse result = interceptor.intercept(outgoingRequest, new byte[0], execution);

        assertThat(outgoingRequest.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo(token);
        assertThat(result).isNotNull();
        verify(execution).execute(outgoingRequest, new byte[0]);
    }

    @Test
    void setsNoAuthorizationHeader_whenNoRequestContextIsBound() throws IOException {
        // The exact scenario the class's own Javadoc calls out as a known
        // limitation: a Kafka consumer thread or OutboxPublisher's scheduled
        // thread has no inbound servlet request to read from at all.
        // clearRequestContext() below/above guarantees this test doesn't
        // depend on ordering against the others for its starting state, but
        // being explicit here documents the scenario being tested.
        RequestContextHolder.resetRequestAttributes();

        MockClientHttpRequest outgoingRequest = newOutgoingRequest();
        ClientHttpRequestExecution execution = mockExecution();

        interceptor.intercept(outgoingRequest, new byte[0], execution);

        assertThat(outgoingRequest.getHeaders().get(HttpHeaders.AUTHORIZATION)).isNull();
        verify(execution).execute(outgoingRequest, new byte[0]);
    }

    @Test
    void setsNoAuthorizationHeader_whenTheInboundRequestHadNone() throws IOException {
        // A request context IS bound (this thread is genuinely handling a
        // servlet request) — it just never carried a token. Shouldn't
        // happen given Spring Security's filter chain runs first for any
        // authenticated endpoint, but the interceptor itself doesn't lean
        // on that guarantee; it just forwards whatever's there, or nothing.
        MockHttpServletRequest inboundRequest = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(inboundRequest));

        MockClientHttpRequest outgoingRequest = newOutgoingRequest();
        ClientHttpRequestExecution execution = mockExecution();

        interceptor.intercept(outgoingRequest, new byte[0], execution);

        assertThat(outgoingRequest.getHeaders().get(HttpHeaders.AUTHORIZATION)).isNull();
    }

    @Test
    void readsARequestContextBoundAfterConstruction_notOneCapturedAtConstructionTime() throws IOException {
        // The interceptor instance is constructed once and reused across
        // every call OrderClient ever makes (see OrderClientConfig — one
        // `new AuthHeaderForwardingInterceptor()` per RestClient bean, not
        // per request). This confirms it reads RequestContextHolder fresh on
        // every intercept() call rather than caching anything from an
        // earlier call or from construction time.
        ClientHttpRequestExecution execution = mockExecution();

        bindInboundRequestWithAuthHeader("Bearer first-caller-token");
        MockClientHttpRequest firstOutgoing = newOutgoingRequest();
        interceptor.intercept(firstOutgoing, new byte[0], execution);
        assertThat(firstOutgoing.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer first-caller-token");

        bindInboundRequestWithAuthHeader("Bearer second-caller-token");
        MockClientHttpRequest secondOutgoing = newOutgoingRequest();
        interceptor.intercept(secondOutgoing, new byte[0], execution);
        assertThat(secondOutgoing.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer second-caller-token");
    }

    private void bindInboundRequestWithAuthHeader(String headerValue) {
        MockHttpServletRequest inboundRequest = new MockHttpServletRequest();
        inboundRequest.addHeader(HttpHeaders.AUTHORIZATION, headerValue);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(inboundRequest));
    }

    private MockClientHttpRequest newOutgoingRequest() {
        return new MockClientHttpRequest(HttpMethod.GET, URI.create("http://oms-main/api/v1/orders/1"));
    }

    private ClientHttpRequestExecution mockExecution() throws IOException {
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        when(execution.execute(any(), any())).thenReturn(mock(ClientHttpResponse.class));
        return execution;
    }
}
