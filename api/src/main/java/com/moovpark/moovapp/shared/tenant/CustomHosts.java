package com.moovpark.moovapp.shared.tenant;

import java.util.Optional;

/**
 * Tên miền riêng của trung tâm (C5), ví dụ {@code hocvien.bee.vn} thay cho {@code bee.app.moovpark.com}. Giao diện nằm ở {@code shared.tenant} (module mở) để {@link TenantResolver} và
 * {@code AppUrls} hỏi mà không phụ thuộc module {@code center}; module {@code center} cài đặt (có cache hết hạn ngắn). Chỉ tên miền ĐÃ XÁC MINH của trung tâm ACTIVE mới được trả.
 */
public interface CustomHosts {

    /** Slug của trung tâm có tên miền riêng {@code host} (chữ thường, không cổng, ASCII/punycode); rỗng nếu {@code host} không phải tên miền riêng đã xác minh. */
    Optional<String> slugOf(String host);

    /** Tên miền riêng đã xác minh của trung tâm theo slug; rỗng nếu không có. Cho link gửi học sinh: tên miền riêng nếu có, không thì subdomain. */
    Optional<String> hostOf(String slug);
}
