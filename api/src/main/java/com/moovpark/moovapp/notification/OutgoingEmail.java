package com.moovpark.moovapp.notification;

import java.util.Map;
import java.util.UUID;

/** Một email cần gửi. {@code template} + {@code params} do {@link EmailSender} biến thành nội dung. */
public record OutgoingEmail(UUID id, String to, String template, String locale, Map<String, Object> params) {
}
