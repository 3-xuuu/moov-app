package com.moovpark.moovapp.notification.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Gửi thật qua HTTPS (RFC 8030): POST thân đã mã hoá tới endpoint, header {@code TTL}, {@code Content-Encoding: aes128gcm} và {@code Authorization} VAPID. Không theo
 * chuyển hướng, chờ tối đa 10 giây. Endpoint do trình duyệt gửi lên (đã lọc theo danh sách tên miền lúc đăng ký), nhưng vẫn từ chối khi tên miền phân giải về địa chỉ nội bộ.
 */
@Component
@ConditionalOnProperty(name = "moovapp.push.sender", havingValue = "http", matchIfMissing = true)
class HttpPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(HttpPushSender.class);

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();

    @Override
    public Outcome send(String endpoint, byte[] body, String authorization, int ttlSeconds) {
        URI uri = URI.create(endpoint);
        try {
            for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress()
                        || (address.getAddress().length == 16 && (address.getAddress()[0] & 0xFE) == 0xFC)) {
                    log.warn("Endpoint đẩy phân giải về địa chỉ nội bộ: bỏ");
                    return Outcome.REJECTED;
                }
            }
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                    .header("TTL", Integer.toString(ttlSeconds))
                    .header("Content-Encoding", "aes128gcm")
                    .header("Content-Type", "application/octet-stream")
                    .header("Urgency", "normal")
                    .header("Authorization", authorization)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status >= 200 && status < 300) {
                return Outcome.SENT;
            }
            if (status == 404 || status == 410) {
                return Outcome.GONE;
            }
            if (status == 429 || status == 408 || status >= 500) {
                return Outcome.RETRY;
            }
            log.warn("Dịch vụ đẩy từ chối thông báo: HTTP {}", status);
            return Outcome.REJECTED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.RETRY;
        } catch (IOException e) {
            return Outcome.RETRY;
        }
    }
}
