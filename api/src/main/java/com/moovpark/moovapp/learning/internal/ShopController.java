package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Cửa hàng vật phẩm (plan GĐ2 B13). Như {@link QuestsController}: chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (xem cửa hàng chưa
 * phải là đang học). Học sinh từ token, trung tâm từ host; không có id học sinh hay trung tâm nào trong URL hay body.
 */
@RestController
@RequestMapping("/api/student/shop")
class ShopController {

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final Shop shop;

    ShopController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, Shop shop) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.shop = shop;
    }

    @GetMapping
    Shop.ShopCatalog catalog() {
        return shop.catalog(student.requireId(), centerId());
    }

    /** @param price giá em đang thấy trên màn; bản web cũ không gửi thì bỏ qua bước so giá */
    @PostMapping("/items/{key}/buy")
    Shop.ShopPurchase buy(@PathVariable String key, @RequestParam(required = false) Integer price) {
        return shop.buy(student.requireId(), centerId(), key, price);
    }

    @PutMapping("/items/{key}/equip")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void equip(@PathVariable String key) {
        shop.equip(student.requireId(), centerId(), key);
    }

    @DeleteMapping("/items/{key}/equip")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unequip(@PathVariable String key) {
        shop.unequip(student.requireId(), centerId(), key);
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
