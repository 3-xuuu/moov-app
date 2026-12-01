package com.moovpark.moovapp.center.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * Tên miền riêng của trung tâm (C5, khoá {@code moovapp.domains}).
 *
 * @param publicIps   IP công khai của VM chạy Caddy ({@code MOOVAPP_VM_PUBLIC_IPS}, cách nhau dấu phẩy): tên miền phải phân giải ra một trong các IP này mới xác minh được. Trống thì tính năng TẮT
 *                    (503 {@code DOMAIN_OFF}), trừ khi {@code skipDnsCheck}.
 * @param cnameTarget tên mà tên miền con của khách trỏ CNAME tới (chỉ để hướng dẫn trên màn hình; việc kiểm dựa vào IP phân giải được)
 * @param skipDnsCheck CHỈ dev và test: bỏ kiểm DNS (coi như TXT và IP đều đúng). {@code ProductionConfigGuard} chặn cờ này ở prod.
 */
@ConfigurationProperties(prefix = "moovapp.domains")
record DomainProperties(@DefaultValue List<String> publicIps, @DefaultValue("domains.app.moovpark.com") String cnameTarget, @DefaultValue("false") boolean skipDnsCheck) {

    /** Bỏ mục trống (dấu phẩy thừa ở cuối biến môi trường) và khoảng trắng; bắt IP sai ngay lúc khởi động thay vì để xác minh luôn thất bại. */
    DomainProperties {
        publicIps = publicIps.stream().map(String::trim).filter(ip -> !ip.isEmpty()).peek(DomainProperties::normalizeIp).toList();
    }

    boolean enabled() {
        return skipDnsCheck || !publicIps.isEmpty();
    }

    /** IP của VM ở dạng chuẩn để so sánh: IPv6 viết gọn ({@code 2001:db8::1}) và viết đủ ({@code 2001:db8:0:0:0:0:0:1}) là một. */
    java.util.Set<String> normalizedIps() {
        return publicIps.stream().map(DomainProperties::normalizeIp).collect(java.util.stream.Collectors.toSet());
    }

    /** Như {@link #normalizeIp} nhưng giữ nguyên chuỗi lạ (kết quả phân giải có thể kèm phạm vi {@code %eth0}): chỉ để so sánh, không ném lỗi. */
    static String normalizeQuiet(String ip) {
        try {
            return normalizeIp(ip);
        } catch (IllegalArgumentException e) {
            return ip;
        }
    }

    /** Chỉ nhận địa chỉ IP dạng chữ (không tra DNS). @throws IllegalArgumentException nếu không phải IP */
    static String normalizeIp(String ip) {
        if (!ip.matches("[0-9a-fA-F:.]+")) {
            throw new IllegalArgumentException("Không phải địa chỉ IP: " + ip);
        }
        try {
            return java.net.InetAddress.getByName(ip).getHostAddress();
        } catch (java.net.UnknownHostException e) {
            throw new IllegalArgumentException("Không phải địa chỉ IP: " + ip, e);
        }
    }
}
