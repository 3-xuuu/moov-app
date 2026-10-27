package com.moovpark.moovapp.shared.tenant;

/** Host của request ứng với đâu: trang Moov, một trung tâm, hay không ứng với gì. */
public sealed interface Tenant {

    /** {@code app.moovpark.com}: trang Moov, đăng ký trung tâm, /moov-admin. */
    record Platform() implements Tenant {
    }

    /** {@code <slug>.app.moovpark.com}. Chỉ mới biết slug hợp lệ, chưa kiểm tra trung tâm có tồn tại. */
    record Center(String slug) implements Tenant {
    }

    /** Host lạ, hoặc gọi thẳng vào container (health check, test) không qua Caddy. */
    record Unknown() implements Tenant {
    }
}
