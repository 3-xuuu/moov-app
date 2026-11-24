package com.moovpark.moovapp.shared.web;

import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.time.Duration;

/** Timeout chung cho mọi lời gọi HTTP ra dịch vụ ngoài (AGENTS.md mục Hiệu năng): kết nối 3 giây, đọc 10 giây. */
public final class OutboundHttp {

    public static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    public static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    private OutboundHttp() {
    }

    /** Request factory cho {@code RestClient} với hai timeout trên. */
    public static SimpleClientHttpRequestFactory requestFactory() {
        return requestFactory(READ_TIMEOUT);
    }

    /** Như {@link #requestFactory()} nhưng đọc lâu hơn: chỉ cho lời gọi chạy ở job nền (sinh bài AI: 60 giây), không bao giờ trong request của người dùng. */
    public static SimpleClientHttpRequestFactory requestFactory(Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
