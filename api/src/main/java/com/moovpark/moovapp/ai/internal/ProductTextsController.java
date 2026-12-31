package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Nút "Dịch bằng AI" ở form gói của cửa hàng khoá (xem {@link ProductTextsService}). CHỈ chủ trung tâm, như {@code ProductAdminController} của module {@code shop}. Không lưu gì: web điền vào ô trống
 * của form, chủ bấm Lưu như cũ.
 */
@RestController
@RequestMapping("/api/admin/ai/product-texts")
class ProductTextsController {

    /**
     * @param name, description chữ gốc đang gõ trong form; trần thật (120, 500 ký tự sau khi cắt khoảng trắng) kiểm ở service
     * @param languages         các tiếng còn ô trống trong form, để không gọi AI cho tiếng đã đủ chữ; null là cả sáu, mã lạ bị bỏ qua
     */
    record ProductTextsSource(@NotNull @Size(max = 1_000) String name, @Size(max = 2_000) String description, @Size(max = 20) List<String> languages) {
    }

    /**
     * @param texts  theo ngôn ngữ, cùng dạng {@code texts} của gói; ô không dịch được thì null, ngôn ngữ không có ô nào thì vắng
     * @param failed các tiếng AI lỗi hay còn thiếu ô, để form nói rõ tiếng nào còn thiếu
     */
    record ProductTextsTranslation(Map<String, ProductTextsService.TranslatedProductText> texts, List<String> failed) {
    }

    private final CenterAccess access;
    private final ProductTextsService service;

    ProductTextsController(CenterAccess access, ProductTextsService service) {
        this.access = access;
        this.service = service;
    }

    @PostMapping("/translate")
    ProductTextsTranslation translateProductTexts(@Valid @RequestBody ProductTextsSource body) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return service.translate(center.centerId(), center.staffId(), body.name(), body.description(), body.languages());
    }
}
