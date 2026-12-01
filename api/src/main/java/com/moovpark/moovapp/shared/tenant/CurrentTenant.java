package com.moovpark.moovapp.shared.tenant;

import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Trung tâm của request đang xử lý.
 *
 * <p>Đọc {@code request.getServerName()}: với {@code forward-headers-strategy: framework}, Spring đã
 * lấy tên này từ {@code X-Forwarded-Host} (Caddy giữ Host và gửi header đó) và bỏ cổng, nên dev gửi
 * {@code abc.app.localhost:3000} vẫn ra {@code abc.app.localhost}.</p>
 *
 * <p>Chưa kiểm tra trung tâm có tồn tại: việc đó thuộc module {@code center}.</p>
 */
@Component
public class CurrentTenant {

    private final TenantResolver resolver;

    public CurrentTenant(TenantResolver resolver) {
        this.resolver = resolver;
    }

    public Tenant get() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            HttpServletRequest request = servlet.getRequest();
            return resolver.resolve(request.getServerName());
        }
        return new Tenant.Unknown();
    }

    /** Host của request đang xử lý (chữ thường, không cổng); null ngoài một request. */
    public String host() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            String name = servlet.getRequest().getServerName();
            return name == null ? null : name.toLowerCase(java.util.Locale.ROOT);
        }
        return null;
    }

    /** Slug của trung tâm. Host không phải trung tâm (trang Moov, host lạ) thì 404 {@code CENTER_NOT_FOUND}. */
    public String requireCenterSlug() {
        if (get() instanceof Tenant.Center center) {
            return center.slug();
        }
        throw new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.");
    }
}
