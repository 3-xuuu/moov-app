package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sản phẩm của cửa hàng khoá, phía trung tâm. Chỉ OWNER: giá và khoá bán là quyết định kinh doanh. Trung tâm lấy từ host. */
@RestController
@RequestMapping("/api/admin/shop/products")
class ProductAdminController {

    private final CenterAccess access;
    private final ProductService products;
    private final CurrentStaff currentStaff;

    ProductAdminController(CenterAccess access, ProductService products, CurrentStaff currentStaff) {
        this.access = access;
        this.products = products;
        this.currentStaff = currentStaff;
    }

    record ShopProductRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String sku,
            @NotBlank @Pattern(regexp = "SINGLE|COMBO|TRIAL") String kind,
            @NotBlank @Size(min = 2, max = 120) String name,
            @Size(max = 500) String description,
            @Min(1) @Max(12) int durationMonths,
            @Min(0) @Max(500_000_000) long priceVnd,
            @Min(0) Long listPriceVnd,
            @Min(100) @Max(10_000_000) Integer priceUsdCents,
            boolean active,
            @Min(0) @Max(10_000) int sortOrder,
            @NotNull @Size(min = 1, max = 10) List<UUID> courseIds,
            boolean aiBuddyIncluded,
            @Min(1) @Max(500) Integer aiBuddyDailyCap,
            Map<String, ProductService.ShopProductText> texts) {

        ProductService.ProductInput toInput() {
            return new ProductService.ProductInput(sku, kind, name.trim(), description == null || description.isBlank() ? null : description.trim(),
                    durationMonths, priceVnd, listPriceVnd, priceUsdCents, active, sortOrder, courseIds, texts);
        }
    }

    @GetMapping
    List<ProductService.ShopProductView> list() {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return products.list(context.centerId(), false);
    }

    @GetMapping("/{id}")
    ProductService.ShopProductView get(@PathVariable UUID id) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return products.get(context.centerId(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ProductService.ShopProductView create(@Valid @RequestBody ShopProductRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return products.create(context.centerId(), request.toInput(), currentStaff.requireId());
    }

    @PutMapping("/{id}")
    ProductService.ShopProductView update(@PathVariable UUID id, @Valid @RequestBody ShopProductRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return products.update(context.centerId(), id, request.toInput(), currentStaff.requireId());
    }
}
