package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/** Phần trong của {@code content.CourseSources}: file nguồn tạm và ảnh lấy từ file đó. */
@Component
public class CourseSourceStore {

    private final MediaService media;
    private final MediaStore store;
    private final FileStorage storage;

    CourseSourceStore(MediaService media, MediaStore store, FileStorage storage) {
        this.media = media;
        this.store = store;
        this.storage = storage;
    }

    public String stash(UUID centerId, InputStream content, long length, String contentType) {
        String key = "centers/" + centerId + "/ai-source/" + UUID.randomUUID();
        // Không dòng media nào nhận file này nên MediaFileJanitor tự xoá sau một ngày, kể cả khi job không bao giờ chạy tới.
        store.expectUpload(key, MediaService.UPLOAD_CHECK_AFTER);
        try (content) {
            storage.putPrivate(key, content, length, contentType);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return key;
    }

    public Optional<InputStream> open(String key) {
        return storage.openPrivate(key);
    }

    public void discard(String key) {
        storage.deletePrivate(key);
        store.settled(key);
    }

    public UUID saveImage(UUID centerId, UUID staffId, byte[] bytes) {
        try {
            String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return media.storeAi(centerId, staffId, MediaSniffer.IMAGE, sha256, bytes.length, null, null, bytes).id();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
