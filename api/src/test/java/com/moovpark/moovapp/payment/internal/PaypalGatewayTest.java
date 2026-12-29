package com.moovpark.moovapp.payment.internal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** PayPal Orders v2 against a stubbed HTTP server: no network, no credentials. */
class PaypalGatewayTest {

    private static final String BASE = "https://paypal.test";
    private static final String ORDER = "5O190127TN364715T";

    private MockRestServiceServer server;
    private PaypalGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new PaypalGateway(new PaypalProperties("client", "secret", "webhook", BASE), builder.build());
    }

    private void token(int expiresIn) {
        server.expect(once(), requestTo(BASE + "/v1/oauth2/token")).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"access_token\":\"tok\",\"expires_in\":" + expiresIn + "}", MediaType.APPLICATION_JSON));
    }

    @Test
    void theOauthTokenIsFetchedOnceAndReusedUntilItNearlyExpires() {
        token(3600);
        server.expect(once(), requestTo(BASE + "/v2/checkout/orders/" + ORDER)).andExpect(header("Authorization", "Bearer tok"))
                .andRespond(withSuccess(order("COMPLETED", true), MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(BASE + "/v2/checkout/orders/" + ORDER)).andExpect(header("Authorization", "Bearer tok"))
                .andRespond(withSuccess(order("COMPLETED", true), MediaType.APPLICATION_JSON));

        gateway.query(ORDER);
        gateway.query(ORDER);

        server.verify(); // exactly ONE oauth call for two API calls (the mock fails a second token request)
    }

    @Test
    void anExpiredTokenIsRefreshed() {
        token(30); // within the 60 s safety margin: never reused
        server.expect(once(), requestTo(BASE + "/v2/checkout/orders/" + ORDER)).andRespond(withSuccess(order("COMPLETED", true), MediaType.APPLICATION_JSON));
        token(30);
        server.expect(once(), requestTo(BASE + "/v2/checkout/orders/" + ORDER)).andRespond(withSuccess(order("COMPLETED", true), MediaType.APPLICATION_JSON));

        gateway.query(ORDER);
        gateway.query(ORDER);

        server.verify();
    }

    @Test
    void createSendsAnIdempotencyKeyAndAnExplicitCancelUrl() {
        token(3600);
        String orderRef = "0123456789abcdef0123456789abcdef";
        server.expect(once(), requestTo(BASE + "/v2/checkout/orders")).andExpect(method(HttpMethod.POST))
                .andExpect(header("PayPal-Request-Id", orderRef))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"return_url\":\"https://app.test/api/public/payments/paypal/return/abc\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"cancel_url\":\"https://app.test/api/public/payments/paypal/cancel/abc\"")))
                .andRespond(withSuccess("{\"id\":\"" + ORDER + "\",\"links\":[{\"rel\":\"approve\",\"href\":\"https://paypal.test/approve\"}]}", MediaType.APPLICATION_JSON));

        PaypalGateway.Checkout out = gateway.create(new PaymentGateway.Checkout(orderRef, "USD", 5000, "Moov credit", "1.2.3.4", "en",
                "https://app.test/api/public/payments/paypal/return/abc", Instant.now(), Instant.now().plusSeconds(900)));

        assertThat(out.providerRef()).isEqualTo(ORDER);
        assertThat(out.approvalUrl()).isEqualTo("https://paypal.test/approve");
        server.verify();
    }

    @Test
    void anApprovedButNotCapturedOrderIsInconclusiveWithTheApprovedCode() {
        token(3600);
        server.expect(once(), requestTo(BASE + "/v2/checkout/orders/" + ORDER)).andRespond(withSuccess(order("APPROVED", false), MediaType.APPLICATION_JSON));

        PaymentGateway.Result result = gateway.query(ORDER);

        assertThat(result.kind()).isEqualTo(PaymentGateway.Kind.INCONCLUSIVE);
        assertThat(result.code()).isEqualTo("APPROVED"); // the caller captures on this signal
    }

    @Test
    void aCompletedCaptureIsASuccessWithTheCapturedAmount() {
        token(3600);
        server.expect(once(), requestTo(BASE + "/v2/checkout/orders/" + ORDER)).andRespond(withSuccess(order("COMPLETED", true), MediaType.APPLICATION_JSON));

        PaymentGateway.Result result = gateway.query(ORDER);

        assertThat(result.kind()).isEqualTo(PaymentGateway.Kind.SUCCESS);
        assertThat(result.amountMinor()).isEqualTo(5000L);
        assertThat(result.orderRef()).isEqualTo("0123456789abcdef0123456789abcdef");
    }

    @Test
    void onlyAnInstrumentDeclinedCaptureIsDeclinedEveryOtherFailureStaysUnknown() {
        token(3600);
        String capture = BASE + "/v2/checkout/orders/" + ORDER + "/capture";
        server.expect(once(), requestTo(capture)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"UNPROCESSABLE_ENTITY\",\"details\":[{\"issue\":\"INSTRUMENT_DECLINED\"}]}"));
        server.expect(once(), requestTo(capture)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"UNPROCESSABLE_ENTITY\",\"details\":[{\"issue\":\"ORDER_ALREADY_CAPTURED\"}]}"));
        server.expect(once(), requestTo(capture)).andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.TEXT_HTML).body("<html></html>"));
        server.expect(once(), requestTo(capture)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThat(gateway.capture(ORDER).kind()).isEqualTo(PaymentGateway.Kind.DECLINED);
        assertThat(gateway.capture(ORDER).kind()).isEqualTo(PaymentGateway.Kind.INCONCLUSIVE);
        assertThat(gateway.capture(ORDER).kind()).isEqualTo(PaymentGateway.Kind.INCONCLUSIVE);
        assertThat(gateway.capture(ORDER).kind()).isEqualTo(PaymentGateway.Kind.INCONCLUSIVE);
        server.verify();
    }

    @Test
    void cancelUrlIsDerivedFromTheReturnUrl() {
        assertThat(PaypalGateway.cancelUrl("https://x/api/public/payments/paypal/return/1")).isEqualTo("https://x/api/public/payments/paypal/cancel/1");
    }

    private static String order(String status, boolean captured) {
        String captures = captured ? ",\"payments\":{\"captures\":[{\"id\":\"CAP1\",\"status\":\"" + status + "\",\"amount\":{\"currency_code\":\"USD\",\"value\":\"50.00\"}}]}" : "";
        return "{\"id\":\"" + ORDER + "\",\"status\":\"" + status + "\",\"purchase_units\":[{\"custom_id\":\"0123456789abcdef0123456789abcdef\"" + captures + "}]}";
    }
}
