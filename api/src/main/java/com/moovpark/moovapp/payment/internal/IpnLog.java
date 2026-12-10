package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.TreeMap;

/**
 * Nhật ký IPN (V19, yêu cầu go-live VNPAY), dùng chung cho IPN của cổng Moov và IPN của cổng riêng trung tâm (K10). Không ghi chữ ký. Ghi sau khi đơn đã chốt
 * (commit) nên lỗi ghi nhật ký KHÔNG được làm IPN trả 500: tiền đã cộng, VNPAY gọi lại chỉ nhận 02 và coi như IPN lỗi. Lỗi được ghi log và bỏ qua dòng này.
 */
@Component
class IpnLog {

    private static final Logger log = LoggerFactory.getLogger(IpnLog.class);

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    IpnLog(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    void record(String ip, boolean allowed, Map<String, String> params, String ref, String rspCode, String message) {
        try {
            insert(ip, allowed, params, ref, rspCode, message);
        } catch (RuntimeException e) {
            log.error("Không ghi được payment_ipn_log (rsp {}): {}", rspCode, e.getClass().getSimpleName());
        }
    }

    private void insert(String ip, boolean allowed, Map<String, String> params, String ref, String rspCode, String message) {
        Map<String, String> safe = new TreeMap<>(params);
        safe.remove("vnp_SecureHash");
        safe.remove("vnp_SecureHashType");
        String payload;
        try {
            payload = json.writeValueAsString(safe);
        } catch (JsonProcessingException e) {
            payload = "{}";
        }
        jdbc.sql("""
                        INSERT INTO payment_ipn_log (source_ip, ip_allowed, txn_ref, params, rsp_code, message)
                        VALUES (:ip, :allowed, :ref, CAST(:params AS jsonb), :rsp, :message)""")
                .param("ip", ip != null && ip.length() > 45 ? ip.substring(0, 45) : ip).param("allowed", allowed)
                .param("ref", ref != null && ref.length() > 100 ? ref.substring(0, 100) : ref).param("params", payload)
                .param("rsp", rspCode).param("message", message)
                .update();
    }
}
