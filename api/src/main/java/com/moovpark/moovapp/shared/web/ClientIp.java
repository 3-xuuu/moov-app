package com.moovpark.moovapp.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * IP của người dùng thật. Sau Caddy, {@code getRemoteAddr()} là IP của Caddy, và Spring đã ẩn {@code X-Forwarded-For}
 * (ForwardedHeaderFilter). Caddy vì vậy ghi đè header {@code X-Client-IP} (infra/Caddyfile). Tin header này được vì
 * container api không mở cổng ra ngoài, chỉ Caddy tới được. Dev không qua Caddy thì dùng {@code getRemoteAddr()}.
 */
@Component
public class ClientIp {

    static final String HEADER = "X-Client-IP";

    private static final Pattern IP_LIKE = Pattern.compile("[0-9a-fA-F:.]{3,45}");

    /**
     * Khoá để GIỚI HẠN TẦN SUẤT theo người dùng: IPv4 giữ nguyên, IPv6 gộp về tiền tố /64. Một người (hay một hộ gia đình) có
     * cả /64 địa chỉ và đổi địa chỉ mỗi request được, nên giới hạn theo từng địa chỉ IPv6 không chặn được ai (dò mật khẩu,
     * gửi OTP hàng loạt tới số lạ tốn tiền ZNS). Dùng cho mọi khoá {@code RateLimiter}; chỗ cần địa chỉ thật dùng
     * {@link #exact}.
     */
    public String of(HttpServletRequest request) {
        return bucket(exact(request));
    }

    /** Địa chỉ đúng như Caddy ghi: cho nhật ký kiểm toán, danh sách IP của IPN VNPAY và {@code vnp_IpAddr}. */
    public String exact(HttpServletRequest request) {
        String header = request.getHeader(HEADER);
        if (header != null && IP_LIKE.matcher(header.trim()).matches()) {
            return header.trim();
        }
        return request.getRemoteAddr();
    }

    /** IPv6 thành "xxxx:xxxx:xxxx:xxxx::/64"; IPv4 (kể cả dạng ánh xạ ::ffff:a.b.c.d) và chuỗi không phải IPv6 hợp lệ giữ nguyên. */
    static String bucket(String ip) {
        if (ip == null || ip.indexOf(':') < 0) {
            return ip;
        }
        int[] groups = parseIpv6(ip);
        if (groups == null) {
            return ip;
        }
        boolean mapped = groups[0] == 0 && groups[1] == 0 && groups[2] == 0 && groups[3] == 0 && groups[4] == 0 && groups[5] == 0xffff;
        if (mapped) {
            return (groups[6] >> 8) + "." + (groups[6] & 0xff) + "." + (groups[7] >> 8) + "." + (groups[7] & 0xff);
        }
        return String.format("%04x:%04x:%04x:%04x::/64", groups[0], groups[1], groups[2], groups[3]);
    }

    /**
     * Tự phân tích địa chỉ IPv6 dạng chữ (RFC 4291: nén "::" tối đa một lần, đuôi IPv4 chấm thập phân), trả 8 nhóm 16 bit hoặc
     * null. KHÔNG dùng {@code InetAddress.getByName}: với chuỗi không phải địa chỉ hợp lệ mà bắt đầu bằng chữ số hex (ví dụ
     * "a:b") nó rơi sang tra DNS, mỗi request bị giới hạn tần suất sẽ chặn một luồng Tomcat trên bộ phân giải.
     */
    private static int[] parseIpv6(String ip) {
        String text = ip;
        int dot = text.indexOf('.');
        if (dot >= 0) {
            int lastColon = text.lastIndexOf(':');
            if (lastColon < 0 || lastColon > dot) {
                return null;
            }
            String[] octets = text.substring(lastColon + 1).split("\\.", -1);
            if (octets.length != 4) {
                return null;
            }
            int[] v4 = new int[4];
            for (int i = 0; i < 4; i++) {
                if (!octets[i].matches("[0-9]{1,3}") || (v4[i] = Integer.parseInt(octets[i])) > 255) {
                    return null;
                }
            }
            text = text.substring(0, lastColon + 1) + String.format("%02x%02x:%02x%02x", v4[0], v4[1], v4[2], v4[3]);
        }
        if (!text.matches("[0-9a-fA-F:]{2,39}") || text.contains(":::")) {
            return null;
        }
        int compress = text.indexOf("::");
        if (compress != text.lastIndexOf("::")) {
            return null;
        }
        List<String> head = split(compress < 0 ? text : text.substring(0, compress));
        List<String> tail = compress < 0 ? List.of() : split(text.substring(compress + 2));
        int count = head.size() + tail.size();
        if (compress < 0 ? count != 8 : count > 7) {
            return null;
        }
        int[] groups = new int[8];
        for (int i = 0; i < head.size(); i++) {
            groups[i] = hextet(head.get(i));
        }
        for (int i = 0; i < tail.size(); i++) {
            groups[8 - tail.size() + i] = hextet(tail.get(i));
        }
        for (int group : groups) {
            if (group < 0) {
                return null;
            }
        }
        return groups;
    }

    private static List<String> split(String part) {
        return part.isEmpty() ? List.of() : List.of(part.split(":", -1));
    }

    /** Nhóm 1 đến 4 chữ số hex; sai thì -1. */
    private static int hextet(String group) {
        return group.matches("[0-9a-fA-F]{1,4}") ? Integer.parseInt(group, 16) : -1;
    }
}
