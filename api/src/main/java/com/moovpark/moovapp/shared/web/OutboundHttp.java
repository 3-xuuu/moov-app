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
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(READ_TIMEOUT);
        return factory;
    }
}
