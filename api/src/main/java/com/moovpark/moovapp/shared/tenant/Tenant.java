package com.moovpark.moovapp.shared.tenant;

/** Host của request ứng với đâu: trang Moov, một trung tâm, hay không ứng với gì. */
public sealed interface Tenant {

    /** {@code app.moovpark.com}: trang Moov, đăng ký trung tâm, /moov-admin. */
    record Platform() implements Tenant {
    }

    /**
     * {@code <slug>.app.moovpark.com}, hoặc tên miền riêng đã xác minh của trung tâm (C5; khi đó slug đã được tra từ bảng tên miền). Với subdomain thì mới biết slug hợp lệ, chưa kiểm tra
     * trung tâm có tồn tại.
     */
    record Center(String slug) implements Tenant {
    }

    /** Host lạ, hoặc gọi thẳng vào container (health check, test) không qua Caddy. */
    record Unknown() implements Tenant {
    }
}
