package com.moovpark.moovapp.notification.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Dev và test: không gọi mạng, ghi nhớ các thông báo "đã gửi" (chỉ độ dài thân, không ghi endpoint ra log) và trả kết quả đặt sẵn. */
@Component
@ConditionalOnProperty(name = "moovapp.push.sender", havingValue = "log")
class LogPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(LogPushSender.class);

    record Sent(String endpoint, byte[] body, String authorization, int ttlSeconds) {
    }

    final List<Sent> sent = new CopyOnWriteArrayList<>();
    volatile Outcome next = Outcome.SENT;

    @Override
    public Outcome send(String endpoint, byte[] body, String authorization, int ttlSeconds) {
        log.info("[push giả] {} byte, ttl {}", body.length, ttlSeconds);
        sent.add(new Sent(endpoint, body, authorization, ttlSeconds));
        return next;
    }
}
