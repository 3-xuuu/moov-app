package com.moovpark.moovapp.storage.internal;

import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Chỉ dev và test ({@code moovapp.storage.type=local}): ghi vào thư mục trên máy, và {@link LocalFileController} phát lại ở
 * {@code /api/public/files/<key>}. URL tương đối, nên cùng origin với trang đang mở.
 */
@Component
@ConditionalOnProperty(name = "moovapp.storage.type", havingValue = "local")
class LocalFileStorage implements FileStorage {

    static final String URL_PREFIX = "/api/public/files/";

    // Chặn đường dẫn thoát khỏi thư mục gốc: không bắt đầu bằng '/', không có "..", không có "//".
    private static final Pattern KEY = Pattern.compile("[a-z0-9][a-z0-9_.-]*(/[a-z0-9][a-z0-9_.-]*)*");

    private final Path root;

    LocalFileStorage(StorageProperties properties) {
        this.root = Path.of(properties.localDir()).toAbsolutePath().normalize();
    }

    @Override
    public String putPublic(String key, byte[] content, String contentType) {
        Path target = resolve(key).orElseThrow(() -> new IllegalArgumentException("Key không hợp lệ: " + key));
        try {
            Files.createDirectories(target.getParent());
            // Ghi file tạm rồi đổi tên: request đọc cùng lúc không thấy file ghi dở.
            Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            Files.write(temp, content);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Không ghi được file " + key, e);
        }
        return URL_PREFIX + key;
    }

    /** @return rỗng nếu key không hợp lệ hoặc chưa có file */
    Optional<byte[]> read(String key) {
        return resolve(key).filter(Files::isRegularFile).map(path -> {
            try {
                return Files.readAllBytes(path);
            } catch (IOException e) {
                throw new UncheckedIOException("Không đọc được file " + key, e);
            }
        });
    }

    private Optional<Path> resolve(String key) {
        if (key == null || key.length() > 300 || !KEY.matcher(key).matches() || key.contains("..")) {
            return Optional.empty();
        }
        Path path = root.resolve(key).normalize();
        return path.startsWith(root) ? Optional.of(path) : Optional.empty();
    }
}
