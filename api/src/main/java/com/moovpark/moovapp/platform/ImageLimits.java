package com.moovpark.moovapp.platform;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.Map;

/**
 * Dung lượng tối đa của từng loại ảnh tải lên (setting {@code image.*_max_bytes}, V165). Controller gọi {@link #check} với
 * {@code file.getSize()} TRƯỚC {@code getBytes()}, để file lớn không vào heap. Bộ xử lý ảnh chỉ giữ trần cứng {@link #CEILING_BYTES}.
 */
@Service
public class ImageLimits {

    /**
     * Trần của mọi setting ở đây ({@code SettingValidator}). Caddy cho thân 11 MB ở đúng các đường tải ảnh ({@code @image_upload} trong
     * {@code infra/Caddyfile}): nâng trần này mà không nâng Caddy thì prod trả 413 trong khi dev vẫn chạy.
     */
    public static final int CEILING_BYTES = 10 * 1024 * 1024;

    public enum Kind {
        LOGO("image.logo_max_bytes"),
        COVER("image.cover_max_bytes"),
        LANDING("image.landing_max_bytes"),
        CERTIFICATE("image.certificate_max_bytes"),
        WORLD("image.world_max_bytes"),
        WORLD_ROOM("image.world_room_max_bytes"),
        WORLD_STICKER("image.world_sticker_max_bytes"),
        WORLD_TILE("image.world_tile_max_bytes");

        private final String key;

        Kind(String key) {
            this.key = key;
        }
    }

    private final PlatformSettings settings;

    ImageLimits(PlatformSettings settings) {
        this.settings = settings;
    }

    /** @throws ApiException 413 {@code IMAGE_TOO_LARGE} */
    public void check(Kind kind, long size) {
        check(kind, size, "IMAGE_TOO_LARGE");
    }

    /** Như {@link #check(Kind, long)} cho nơi có mã lỗi riêng. */
    public void check(Kind kind, long size, String errorCode) {
        int max = settings.getInt(kind.key);
        if (size > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, errorCode, "Ảnh tối đa " + Math.round(max / 104_857.6) / 10.0 + " MB.");
        }
    }

    /** Mọi giới hạn đang áp dụng, để web ghi đúng số và báo sớm trước khi tải lên. */
    public Map<Kind, Integer> all() {
        Map<Kind, Integer> out = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) {
            out.put(kind, settings.getInt(kind.key));
        }
        return out;
    }
}
