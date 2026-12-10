package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.stereotype.Component;

/** Credit trừ cho một mã: bảng {@code code.credit_cost} theo nguồn khoá (OWN, LIBRARY) và thời hạn. Dùng chung cho tạo lô và mã từ đơn mua. */
@Component
class CodeCosts {

    private final PlatformSettings settings;

    CodeCosts(PlatformSettings settings) {
        this.settings = settings;
    }

    int perCode(String source, int durationMonths) {
        JsonNode cost = settings.get("code.credit_cost").path(source).path(String.valueOf(durationMonths));
        if (!cost.isIntegralNumber()) {
            // SettingValidator đảm bảo đủ nguồn và mốc 1/3/6/9/12: thiếu là setting hỏng, không phải lỗi người dùng.
            throw new IllegalStateException("code.credit_cost thiếu " + source + "." + durationMonths);
        }
        return cost.intValue();
    }
}
