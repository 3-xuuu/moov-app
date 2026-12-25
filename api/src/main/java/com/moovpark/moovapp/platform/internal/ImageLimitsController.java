package com.moovpark.moovapp.platform.internal;

import com.moovpark.moovapp.platform.ImageLimits;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Giới hạn dung lượng ảnh cho màn tải ảnh. Chỉ là con số cấu hình nên nhân sự nào đăng nhập cũng đọc được, không cần thuộc trung tâm nào. */
@RestController
class ImageLimitsController {

    private final ImageLimits limits;

    ImageLimitsController(ImageLimits limits) {
        this.limits = limits;
    }

    record ImageLimitsView(int logo, int cover, int landing, int certificate, int world, int worldRoom, int worldSticker, int worldTile) {
    }

    @GetMapping("/api/admin/image-limits")
    ImageLimitsView get() {
        Map<ImageLimits.Kind, Integer> max = limits.all();
        return new ImageLimitsView(max.get(ImageLimits.Kind.LOGO), max.get(ImageLimits.Kind.COVER), max.get(ImageLimits.Kind.LANDING), max.get(ImageLimits.Kind.CERTIFICATE),
                max.get(ImageLimits.Kind.WORLD), max.get(ImageLimits.Kind.WORLD_ROOM), max.get(ImageLimits.Kind.WORLD_STICKER), max.get(ImageLimits.Kind.WORLD_TILE));
    }
}
