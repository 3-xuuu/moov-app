package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.payment.internal.PaymentGateway.Kind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cổng VNPAY không cần Spring: ký link, kiểm IPN, phân loại phản hồi querydr (mạng giả bằng MockRestServiceServer). */
class VnPayGatewayTest {

    static final String API = "https://vnpay.test/api/transaction";

    MockRestServiceServer server;
    VnPayGateway gateway;
    final UUID order = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new VnPayGateway(new VnPayProperties(VnPayTestSupport.TMN, VnPayTestSupport.SECRET,
                "https://vnpay.test/pay", API, List.of(), true), builder.build());
    }

    // ── Link thanh toán ──────────────────────────────────────────────────────

    @Test
    void checkoutUrlIsSignedAndCarriesTheAmountTimesOneHundred() {
        String url = gateway.checkoutUrl(new PaymentGateway.Checkout(VnPayTestSupport.ref(order), 100_000, "Nạp 100 credit (Moov) / App",
                "1.2.3.4", "vi", "https://app.moovpark.com/payments/topup/x", Instant.parse("2026-11-11T03:00:00Z"),
                Instant.parse("2026-11-11T03:15:00Z")));

        Map<String, String> query = query(url);
        assertThat(url).startsWith("https://vnpay.test/pay?");
        assertThat(query).containsEntry("vnp_Amount", "10000000").containsEntry("vnp_TxnRef", VnPayTestSupport.ref(order))
                .containsEntry("vnp_TmnCode", VnPayTestSupport.TMN).containsEntry("vnp_CurrCode", "VND")
                // 03:00 UTC = 10:00 giờ Việt Nam.
                .containsEntry("vnp_CreateDate", "20261111100000").containsEntry("vnp_ExpireDate", "20261111101500")
                // Mô tả chỉ giữ chữ, số, khoảng trắng, gạch ngang (ký tự lạ làm lệch chữ ký ở phía VNPAY).
                .containsEntry("vnp_OrderInfo", "Nap 100 credit Moov App");
        assertThat(VnPayLibrary.validate(query, VnPayTestSupport.SECRET)).isTrue();
        assertThat(VnPayLibrary.validate(query, "khoa-khac")).isFalse();
    }

    // ── IPN ──────────────────────────────────────────────────────────────────

    @Test
    void aSignedSuccessfulIpnIsAcceptedWithItsAmount() {
        PaymentGateway.Result result = gateway.verifyIpn(VnPayTestSupport.success(order, 50_000));

        assertThat(result.kind()).isEqualTo(Kind.SUCCESS);
        assertThat(result.orderRef()).isEqualTo(VnPayTestSupport.ref(order));
        assertThat(result.amountMinor()).isEqualTo(5_000_000L);
    }

    @Test
    void anyChangeToASignedIpnIsInvalid() {
        Map<String, String> ok = VnPayTestSupport.success(order, 50_000);

        for (String field : List.of("vnp_Amount", "vnp_TxnRef", "vnp_ResponseCode", "vnp_TransactionStatus", "vnp_BankCode")) {
            Map<String, String> tampered = new HashMap<>(ok);
            tampered.put(field, field.equals("vnp_Amount") ? "100" : field.equals("vnp_TxnRef") ? "abc" : "99");
            assertThat(gateway.verifyIpn(tampered).kind()).as(field).isEqualTo(Kind.INVALID);
        }
        Map<String, String> noHash = new HashMap<>(ok);
        noHash.remove("vnp_SecureHash");
        assertThat(gateway.verifyIpn(noHash).kind()).isEqualTo(Kind.INVALID);
        Map<String, String> emptyHash = new HashMap<>(ok);
        emptyHash.put("vnp_SecureHash", "");
        assertThat(gateway.verifyIpn(emptyHash).kind()).isEqualTo(Kind.INVALID);
        // Thêm một trường vnp_* lạ cũng làm lệch chữ ký.
        Map<String, String> extra = new HashMap<>(ok);
        extra.put("vnp_Extra", "1");
        assertThat(gateway.verifyIpn(extra).kind()).isEqualTo(Kind.INVALID);
        assertThat(gateway.verifyIpn(Map.of()).kind()).isEqualTo(Kind.INVALID);
    }

    @Test
    void anIpnSignedForAnotherMerchantIsInvalid() {
        Map<String, String> other = new HashMap<>();
        other.put("vnp_TmnCode", "OTHER000");
        other.put("vnp_Amount", "5000000");
        other.put("vnp_ResponseCode", "00");
        other.put("vnp_TransactionStatus", "00");
        other.put("vnp_TxnRef", VnPayTestSupport.ref(order));

        assertThat(gateway.verifyIpn(VnPayTestSupport.sign(other)).kind()).isEqualTo(Kind.INVALID);
    }

    @Test
    void failedAndCancelledPaymentsAreClassified() {
        assertThat(gateway.verifyIpn(VnPayTestSupport.signed(order, 5_000_000, "24", "02")).kind()).isEqualTo(Kind.CANCELLED);
        assertThat(gateway.verifyIpn(VnPayTestSupport.signed(order, 5_000_000, "51", "02")).kind()).isEqualTo(Kind.FAILED);
        // Chỉ một trong hai mã là 00 thì KHÔNG phải thành công.
        assertThat(gateway.verifyIpn(VnPayTestSupport.signed(order, 5_000_000, "00", "02")).kind()).isEqualTo(Kind.FAILED);
        assertThat(gateway.verifyIpn(VnPayTestSupport.signed(order, 5_000_000, "07", "00")).kind()).isEqualTo(Kind.FAILED);
    }

    @Test
    void anUnconfiguredGatewayTrustsNothing() {
        VnPayGateway off = new VnPayGateway(new VnPayProperties("", "", "u", "u", List.of(), true));

        assertThat(off.configured()).isFalse();
        assertThat(off.verifyIpn(VnPayTestSupport.success(order, 50_000)).kind()).isEqualTo(Kind.INVALID);
        assertThat(off.query(VnPayTestSupport.ref(order), Instant.now()).kind()).isEqualTo(Kind.INCONCLUSIVE);
    }

    // ── querydr ──────────────────────────────────────────────────────────────

    @Test
    void querydrSuccessNeedsAValidResponseSignature() {
        expectOnce().andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(queryResponse(order, "00", "00", 5_000_000, true), MediaType.APPLICATION_JSON));

        PaymentGateway.Result result = gateway.query(VnPayTestSupport.ref(order), Instant.now());

        assertThat(result.kind()).isEqualTo(Kind.SUCCESS);
        assertThat(result.amountMinor()).isEqualTo(5_000_000L);
        server.verify();
    }

    @Test
    void querydrSignedWithThePromotionFieldsIsAcceptedToo() {
        expectOnce().andRespond(withSuccess(queryResponse(order, "00", "00", 5_000_000, true, true), MediaType.APPLICATION_JSON));

        assertThat(gateway.query(VnPayTestSupport.ref(order), Instant.now()).kind()).isEqualTo(Kind.SUCCESS);
        // Ký kiểu nào cũng phải bằng HashSecret: đổi một trường sau khi ký thì hỏng.
        String tampered = queryResponse(order, "00", "00", 5_000_000, true, true).replace("\"vnp_Amount\":\"5000000\"", "\"vnp_Amount\":\"100\"");
        expectOnce().andRespond(withSuccess(tampered, MediaType.APPLICATION_JSON));
        assertThat(gateway.query(VnPayTestSupport.ref(order), Instant.now()).kind()).isEqualTo(Kind.INCONCLUSIVE);
    }

    @Test
    void querydrWithABadSignatureOrForAnotherOrderIsInconclusive() {
        expectOnce().andRespond(withSuccess(queryResponse(order, "00", "00", 5_000_000, false), MediaType.APPLICATION_JSON));
        assertThat(gateway.query(VnPayTestSupport.ref(order), Instant.now()).kind()).isEqualTo(Kind.INCONCLUSIVE);

        // Phản hồi ký đúng nhưng của đơn khác (không được dùng để cộng credit cho đơn này).
        expectOnce().andRespond(withSuccess(queryResponse(UUID.randomUUID(), "00", "00", 5_000_000, true), MediaType.APPLICATION_JSON));
        assertThat(gateway.query(VnPayTestSupport.ref(order), Instant.now()).kind()).isEqualTo(Kind.INCONCLUSIVE);
    }

    @Test
    void querydrStatusesAreClassified() {
        expectQuery("00", "02", Kind.FAILED);
        expectQuery("00", "24", Kind.CANCELLED);
        expectQuery("00", "01", Kind.INCONCLUSIVE);
        expectQuery("00", "05", Kind.INCONCLUSIVE);
        expectQuery("91", "", Kind.NOT_FOUND);
        expectQuery("94", "", Kind.INCONCLUSIVE);
    }

    @Test
    void networkErrorsNeverEscape() {
        expectOnce().andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        assertThat(gateway.query(VnPayTestSupport.ref(order), Instant.now()).kind()).isEqualTo(Kind.INCONCLUSIVE);

        expectOnce().andRespond(withSuccess("khong phai json", MediaType.APPLICATION_JSON));
        assertThat(gateway.query(VnPayTestSupport.ref(order), Instant.now()).kind()).isEqualTo(Kind.INCONCLUSIVE);
    }

    // ── Hỗ trợ ───────────────────────────────────────────────────────────────

    /** MockRestServiceServer không cho thêm kỳ vọng sau khi đã có request: xoá rồi đặt lại cho mỗi lần gọi. */
    private org.springframework.test.web.client.ResponseActions expectOnce() {
        server.reset();
        return server.expect(requestTo(API));
    }

    private void expectQuery(String responseCode, String transactionStatus, Kind expected) {
        expectOnce().andRespond(withSuccess(queryResponse(order, responseCode, transactionStatus, 5_000_000, true),
                MediaType.APPLICATION_JSON));
        assertThat(gateway.query(VnPayTestSupport.ref(order), Instant.now()).kind()).as(responseCode + "/" + transactionStatus).isEqualTo(expected);
    }

    /** Phản hồi querydr ký theo thứ tự trường của spec 2.1.0. */
    private static String queryResponse(UUID orderId, String responseCode, String status, long amountMinor, boolean validSignature) {
        return queryResponse(orderId, responseCode, status, amountMinor, validSignature, false);
    }

    private static String queryResponse(UUID orderId, String responseCode, String status, long amountMinor, boolean validSignature,
                                        boolean signPromotion) {
        Map<String, String> f = new java.util.LinkedHashMap<>();
        f.put("vnp_ResponseId", "r1");
        f.put("vnp_Command", "querydr");
        f.put("vnp_ResponseCode", responseCode);
        f.put("vnp_Message", "OK");
        f.put("vnp_TmnCode", VnPayTestSupport.TMN);
        f.put("vnp_TxnRef", VnPayTestSupport.ref(orderId));
        f.put("vnp_Amount", String.valueOf(amountMinor));
        f.put("vnp_BankCode", "NCB");
        f.put("vnp_PayDate", "20261111101500");
        f.put("vnp_TransactionNo", "1400001");
        f.put("vnp_TransactionType", "01");
        f.put("vnp_TransactionStatus", status);
        f.put("vnp_OrderInfo", "Nap credit");
        String signed = String.join("|", f.values()) + (signPromotion ? "||" : "");
        String hash = VnPayLibrary.hmacSha512(VnPayTestSupport.SECRET, signed);
        f.put("vnp_SecureHash", validSignature ? hash : hash.replace(hash.charAt(0), hash.charAt(0) == 'a' ? 'b' : 'a'));
        StringBuilder json = new StringBuilder("{");
        f.forEach((k, v) -> json.append('"').append(k).append("\":\"").append(v).append("\","));
        json.setLength(json.length() - 1);
        return json.append('}').toString();
    }

    private static Map<String, String> query(String url) {
        Map<String, String> result = new HashMap<>();
        UriComponentsBuilder.fromUriString(url).build().getQueryParams().forEach((k, v) ->
                result.put(k, URLDecoder.decode(v.getFirst(), StandardCharsets.UTF_8)));
        return result;
    }
}
