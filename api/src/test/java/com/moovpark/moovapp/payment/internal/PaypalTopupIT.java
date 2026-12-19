package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.payment.internal.PaymentGateway.Kind;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PayPal top-ups: return URL, webhook and reconciliation settle through the transactional {@code settle}, an order the buyer approved but never
 * returned from is captured, and orders of an unconfigured gateway are left alone (never expired). Code review 25/11.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaypalTopupIT {

    private static final String PAYPAL_ORDER = "5O190127TN364715T";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    TopupService topups;
    @Autowired
    TopupReconciler reconciler;
    @MockitoSpyBean
    PaypalGateway paypal;
    @MockitoSpyBean
    VnPayGateway vnpay;

    UUID center;
    UUID ownerId;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures staff = new StaffFixtures(mvc, jdbc, encoder);
        center = staff.createCenter("center-a");
        ownerId = staff.createStaff("owner-a@example.com", "NONE");
        staff.addMember(center, ownerId, "OWNER", "ACTIVE");
        doReturn(true).when(paypal).configured();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    private UUID paypalOrder(int credits, long amountMinor, int minutesAgo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, provider, currency, amount_minor, provider_ref, status, created_by, created_at, expires_at)
                VALUES (?, ?, ?, ?, 0, 'PAYPAL', 'USD', ?, ?, 'PENDING', ?, now() - make_interval(mins => ?), now() - make_interval(mins => ?) + interval '15 minutes')""",
                id, center, UUID.randomUUID(), credits, amountMinor, PAYPAL_ORDER, ownerId, minutesAgo, minutesAgo);
        return id;
    }

    private static String ref(UUID order) {
        return order.toString().replace("-", "");
    }

    private PaymentGateway.Result success(UUID order, long amountMinor) {
        return new PaymentGateway.Result(Kind.SUCCESS, ref(order), "CAP1", amountMinor, "COMPLETED");
    }

    private PaymentGateway.Result approvedNotCaptured(UUID order) {
        return new PaymentGateway.Result(Kind.INCONCLUSIVE, ref(order), null, null, "APPROVED");
    }

    private int balance() {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, center);
    }

    private String orderStatus(UUID order) {
        return jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, order);
    }

    @Test
    void theReturnUrlAndTheWebhookRacingCreditOnlyOnce() throws Exception {
        UUID order = paypalOrder(100, 5000, 3);
        doReturn(success(order, 5000)).when(paypal).capture(PAYPAL_ORDER);
        doReturn(success(order, 5000)).when(paypal).query(PAYPAL_ORDER);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<TopupService.Outcome> back = pool.submit(() -> { go.await(); return topups.capturePaypal(order, PAYPAL_ORDER); });
        Future<TopupService.Outcome> hook = pool.submit(() -> { go.await(); return topups.settlePaypalWebhook(PAYPAL_ORDER); });
        go.countDown();
        List<TopupService.Outcome> outcomes = List.of(back.get(), hook.get());
        pool.shutdown();

        assertThat(outcomes).containsExactlyInAnyOrder(TopupService.Outcome.CONFIRMED, TopupService.Outcome.ALREADY_PAID);
        assertThat(balance()).isEqualTo(100);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credit_ledger WHERE center_id = ?", Integer.class, center)).isEqualTo(1);
        assertThat(orderStatus(order)).isEqualTo("PAID");
    }

    @Test
    void anOrderApprovedButNeverReturnedFromIsCapturedByTheWebhook() {
        UUID order = paypalOrder(100, 5000, 3);
        doReturn(approvedNotCaptured(order)).doReturn(success(order, 5000)).when(paypal).query(PAYPAL_ORDER);
        doReturn(success(order, 5000)).when(paypal).capture(PAYPAL_ORDER);

        TopupService.Outcome outcome = topups.settlePaypalWebhook(PAYPAL_ORDER);

        assertThat(outcome).isEqualTo(TopupService.Outcome.CONFIRMED);
        verify(paypal).capture(PAYPAL_ORDER);
        assertThat(balance()).isEqualTo(100);
    }

    @Test
    void aWebhookForAnOrderOfAnotherSystemSharingThePaypalAppIsIgnoredWithoutCallingPaypal() {
        // App PayPal live dùng chung với moovpark và Talent: sự kiện đơn của họ cũng tới webhook này. Không được hỏi, càng không được capture.
        paypalOrder(100, 5000, 3);

        TopupService.Outcome outcome = topups.settlePaypalWebhook("9MOOVPARK0ORDER00");

        assertThat(outcome).isEqualTo(TopupService.Outcome.NOT_FOUND);
        verify(paypal, never()).query("9MOOVPARK0ORDER00");
        verify(paypal, never()).capture("9MOOVPARK0ORDER00");
        assertThat(balance()).isZero();
    }

    @Test
    void theWebhookAnswersOkForAnotherSystemsOrderWithoutAskingPaypalToVerifyIt() throws Exception {
        mvc.perform(post("/api/public/payments/paypal/webhook").contentType("application/json")
                        .content("{\"event_type\":\"CHECKOUT.ORDER.APPROVED\",\"resource\":{\"id\":\"9MOOVPARK0ORDER00\"}}"))
                .andExpect(status().isOk());

        verify(paypal, never()).verifyWebhook(any(), any());
        verify(paypal, never()).capture(anyString());
    }

    @Test
    void ourOwnOrderStillNeedsAValidSignature() throws Exception {
        paypalOrder(100, 5000, 3);
        doReturn(false).when(paypal).verifyWebhook(any(), any());

        mvc.perform(post("/api/public/payments/paypal/webhook").contentType("application/json")
                        .content("{\"event_type\":\"CHECKOUT.ORDER.APPROVED\",\"resource\":{\"id\":\"" + PAYPAL_ORDER + "\"}}"))
                .andExpect(status().isBadRequest());

        verify(paypal, never()).capture(anyString());
        assertThat(balance()).isZero();
    }

    @Test
    void reconciliationAlsoCapturesAnApprovedOrder() {
        UUID order = paypalOrder(100, 5000, 30);
        doReturn(approvedNotCaptured(order)).when(paypal).query(PAYPAL_ORDER);
        doReturn(success(order, 5000)).when(paypal).capture(PAYPAL_ORDER);

        int confirmed = reconciler.runOnce();

        assertThat(confirmed).isEqualTo(1);
        assertThat(balance()).isEqualTo(100);
        assertThat(orderStatus(order)).isEqualTo("PAID");
    }

    @Test
    void aRepeatedReturnAfterTheWebhookAlreadyCreditedDoesNotExpireOrDoubleCredit() {
        UUID order = paypalOrder(100, 5000, 3);
        doReturn(success(order, 5000)).when(paypal).query(PAYPAL_ORDER);
        topups.settlePaypalWebhook(PAYPAL_ORDER);
        // PayPal refuses a second capture (422 ORDER_ALREADY_CAPTURED): the gateway reports "unclear"
        doReturn(PaymentGateway.Result.of(Kind.INCONCLUSIVE)).when(paypal).capture(PAYPAL_ORDER);

        TopupService.Outcome again = topups.capturePaypal(order, PAYPAL_ORDER);

        assertThat(again).isEqualTo(TopupService.Outcome.ALREADY_PAID);
        assertThat(balance()).isEqualTo(100);
        assertThat(orderStatus(order)).isEqualTo("PAID");
    }

    @Test
    void aLateReturnClickOnAnOldPaidOrderNeverFlipsItToExpired() {
        // 3 days old: the settle default branch (unclear result) expires PENDING orders older than 2 days
        UUID order = paypalOrder(100, 5000, 3 * 24 * 60);
        doReturn(PaymentGateway.Result.of(Kind.INCONCLUSIVE)).when(paypal).capture(PAYPAL_ORDER);
        doReturn(success(order, 5000)).when(paypal).query(PAYPAL_ORDER);

        topups.capturePaypal(order, PAYPAL_ORDER);

        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(balance()).isEqualTo(100);
    }

    @Test
    void theCancelUrlRedirectsWithoutCapturing() throws Exception {
        UUID order = paypalOrder(100, 5000, 3);

        mvc.perform(get("/api/public/payments/paypal/cancel/" + order)).andExpect(status().isFound())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/payments/topup/" + order)));

        verify(paypal, never()).capture(anyString());
        assertThat(orderStatus(order)).isEqualTo("PENDING");
    }

    @Test
    void aReturnForAnUnknownOrderStillRedirectsInsteadOfShowingRawJson() throws Exception {
        UUID unknown = UUID.randomUUID();

        mvc.perform(get("/api/public/payments/paypal/return/" + unknown).param("token", PAYPAL_ORDER)).andExpect(status().isFound());
    }

    @Test
    void ordersOfAnUnconfiguredGatewayAreNeverExpiredByReconciliation() {
        UUID old = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, status, created_by, created_at, expires_at)
                VALUES (?, ?, ?, 100, 100000, 'PENDING', ?, now() - interval '3 days', now() - interval '3 days' + interval '15 minutes')""",
                old, center, UUID.randomUUID(), ownerId);
        doReturn(false).when(vnpay).configured();

        reconciler.runOnce();

        assertThat(orderStatus(old)).isEqualTo("PENDING"); // before the guard it was flipped to EXPIRED after 2 days: a paying customer lost the credit
        verify(vnpay, never()).query(anyString(), any());
    }

    @Test
    void anAbandonedVnpayOrderIsExpiredWhenTheGatewayDoesNotKnowIt() {
        // Regression (review 27/11): the reconciler settled with result.orderRef(), which is null for NOT_FOUND, so the order stayed PENDING forever.
        UUID abandoned = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, status, created_by, created_at, expires_at)
                VALUES (?, ?, ?, 100, 100000, 'PENDING', ?, now() - interval '3 hours', now() - interval '3 hours' + interval '15 minutes')""",
                abandoned, center, UUID.randomUUID(), ownerId);
        doReturn(true).when(vnpay).configured();
        doReturn(PaymentGateway.Result.of(Kind.NOT_FOUND)).when(vnpay).query(anyString(), any());

        reconciler.runOnce();

        assertThat(orderStatus(abandoned)).isEqualTo("EXPIRED");
        assertThat(balance()).isZero();
    }

    @Test
    void manualReconcileOfAnAbandonedOrderUsesTheOrderRefToo() {
        UUID abandoned = paypalOrder(100, 5000, 180);
        doReturn(PaymentGateway.Result.of(Kind.INCONCLUSIVE)).when(paypal).query(PAYPAL_ORDER);

        TopupService.Outcome outcome = reconciler.reconcileOne(abandoned);

        assertThat(outcome).isNotEqualTo(TopupService.Outcome.NOT_FOUND);
    }

    @Test
    void anUnconfiguredGatewayDoesNotUseUpTheOnlyRecheckOfAFailedOrder() {
        UUID failed = paypalOrder(100, 5000, 60);
        jdbc.update("UPDATE topup_orders SET status = 'FAILED' WHERE id = ?", failed);
        doReturn(false).when(paypal).configured();

        reconciler.runOnce();

        Object checked = jdbc.queryForObject("SELECT last_checked_at FROM topup_orders WHERE id = ?", Object.class, failed);
        assertThat(checked).isNull(); // otherwise the recheck after the credentials come back is already spent
    }
}
