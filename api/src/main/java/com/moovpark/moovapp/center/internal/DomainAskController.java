package com.moovpark.moovapp.center.internal;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Câu hỏi {@code ask} của Caddy cho TLS theo yêu cầu (C5): "có nên xin chứng chỉ cho tên miền này không". 200 khi là tên miền ĐÃ xác minh của trung tâm ACTIVE, 404 còn lại. Không có nó thì ai trỏ DNS
 * về VM cũng khiến Caddy xin chứng chỉ (hết hạn mức Let's Encrypt).
 *
 * <p>Nằm ở {@code /internal/...}, NGOÀI {@code /api}: Caddy chỉ chuyển {@code /api/*} ra api nên đường này không bao giờ tới từ internet. Thêm hai lớp phòng thủ nếu ai đó mở nhầm: chỉ nhận từ địa chỉ
 * nội bộ (loopback, mạng riêng của Docker) và từ chối request có {@code X-Forwarded-For}, {@code X-Forwarded-Host} hay {@code X-Client-IP} (reverse proxy nào cũng thêm: đã đi qua proxy tức không phải Caddy gọi {@code ask} trực tiếp).
 * {@code XForwardedOnlyFilter} bỏ qua {@code /internal/...} nên controller thấy địa chỉ socket thật và các header này nguyên vẹn (nếu không, {@code ForwardedHeaderFilter} xoá chúng và thay địa chỉ nguồn).</p>
 */
@RestController
class DomainAskController {

    private final CustomHostIndex index;

    DomainAskController(CustomHostIndex index) {
        this.index = index;
    }

    @GetMapping("/internal/domains/ask")
    ResponseEntity<Void> ask(@RequestParam(name = "domain", required = false) String domain, HttpServletRequest request) {
        if (!internal(request)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        return index.isServed(domain) ? ResponseEntity.ok().build() : ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    /** Địa chỉ nguồn là loopback hay mạng riêng, và không có header của reverse proxy. */
    static boolean internal(HttpServletRequest request) {
        if (request.getHeader("X-Forwarded-For") != null || request.getHeader("X-Forwarded-Host") != null || request.getHeader("X-Client-IP") != null || request.getHeader("Forwarded") != null) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(request.getRemoteAddr());
            return address.isLoopbackAddress() || address.isSiteLocalAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
