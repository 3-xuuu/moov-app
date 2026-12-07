package com.moovpark.moovapp.storage.internal;

import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

/**
 * Chỉ dev và test ({@code moovapp.storage.type=local}): ghi vào thư mục trên máy.
 *
 * <p>Bucket công khai nằm ở {@code localDir}, {@link LocalFileController} phát lại ở {@code /api/public/files/<key>}
 * (URL tương đối, cùng origin với trang). Bucket riêng tư nằm ở một thư mục NGANG HÀNG ({@code <localDir>-private}), không
 * nằm trong {@code localDir}: nếu nằm trong, key công khai trùng đường dẫn sẽ đọc được file riêng tư. File riêng tư chỉ
 * phát qua {@link LocalMediaController} khi chữ ký còn hạn, giống URL ký của GCS.</p>
 */
@Component
@ConditionalOnProperty(name = "moovapp.storage.type", havingValue = "local")
class LocalFileStorage implements FileStorage {

    static final String URL_PREFIX = "/api/public/files/";
    static final String MEDIA_URL_PREFIX = "/api/public/media/";

    private final Path root;
    private final Path privateRoot;
    private final Clock clock;
    // Khoá ký sinh ngẫu nhiên mỗi lần khởi động: URL ký ở dev chết khi khởi động lại, không có khoá nào để lộ hay cấu hình.
    private final byte[] signKey = new byte[32];

    @Autowired
    LocalFileStorage(StorageProperties properties) {
        this(properties, Clock.systemUTC());
    }

    LocalFileStorage(StorageProperties properties, Clock clock) {
        this.root = Path.of(properties.localDir()).toAbsolutePath().normalize();
        this.privateRoot = root.resolveSibling(root.getFileName() + "-private");
        this.clock = clock;
        new SecureRandom().nextBytes(signKey);
    }

    @Override
    public String putPublic(String key, byte[] content, String contentType) {
        Path target = resolve(root, key).orElseThrow(() -> new IllegalArgumentException("Key không hợp lệ: " + key));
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

    @Override
    public Optional<byte[]> readPublic(String key) {
        return resolve(root, key).flatMap(path -> {
            try {
                return Files.exists(path) ? Optional.of(Files.readAllBytes(path)) : Optional.empty();
            } catch (IOException e) {
                throw new UncheckedIOException("Không đọc được file " + key, e);
            }
        });
    }

    @Override
    public void putPrivate(String key, InputStream content, long length, String contentType) {
        Path target = resolve(privateRoot, key).orElseThrow(() -> new IllegalArgumentException("Key không hợp lệ: " + key));
        Path temp = null;
        try {
            Files.createDirectories(target.getParent());
            temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            long written = Files.copy(content, temp, StandardCopyOption.REPLACE_EXISTING);
            if (written != length) {
                // Luồng đứt giữa chừng hoặc dài hơn khai báo: không để file ghi dở thành file thật.
                throw new IOException("Ghi " + written + " byte, khai báo " + length);
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            temp = null;
        } catch (IOException e) {
            throw new UncheckedIOException("Không ghi được file riêng tư " + key, e);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // File tạm mồ côi chỉ chiếm chỗ ở dev; không che lỗi ghi gốc bằng lỗi dọn.
                }
            }
        }
    }

    @Override
    public void copyPrivate(String sourceKey, String targetKey) {
        Path source = resolve(privateRoot, sourceKey).orElseThrow(() -> new IllegalArgumentException("Key không hợp lệ: " + sourceKey));
        Path target = resolve(privateRoot, targetKey).orElseThrow(() -> new IllegalArgumentException("Key không hợp lệ: " + targetKey));
        if (!Files.isRegularFile(source)) {
            throw new IllegalArgumentException("Không có file nguồn " + sourceKey);
        }
        Path temp = null;
        try {
            Files.createDirectories(target.getParent());
            // Ghi ra file tạm rồi đổi tên nguyên tử: lỗi giữa chừng không để lại file chép dở thành file thật.
            temp = Files.createTempFile(target.getParent(), ".copy-", ".tmp");
            Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            temp = null;
        } catch (IOException e) {
            throw new UncheckedIOException("Không chép được file riêng tư " + sourceKey, e);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // File tạm mồ côi: vô hại.
                }
            }
        }
    }

    @Override
    public Optional<java.io.InputStream> openPrivate(String key) {
        return resolve(privateRoot, key).filter(Files::isRegularFile).map(path -> {
            try {
                return Files.newInputStream(path);
            } catch (IOException e) {
                throw new UncheckedIOException("Không đọc được file riêng tư " + key, e);
            }
        });
    }

    @Override
    public void deletePrivate(String key) {
        resolve(privateRoot, key).ifPresent(path -> {
            try {
                Files.deleteIfExists(path);
            } catch (IOException e) {
                throw new UncheckedIOException("Không xoá được file riêng tư " + key, e);
            }
        });
    }

    @Override
    public String signedUrl(String key, Duration ttl) {
        long expires = clock.instant().plus(ttl).getEpochSecond();
        return MEDIA_URL_PREFIX + key + "?exp=" + expires + "&sig=" + sign(key, expires);
    }

    /** @return rỗng nếu key không hợp lệ hoặc chưa có file */
    Optional<byte[]> read(String key) {
        return resolve(root, key).filter(Files::isRegularFile).map(path -> {
            try {
                return Files.readAllBytes(path);
            } catch (IOException e) {
                throw new UncheckedIOException("Không đọc được file " + key, e);
            }
        });
    }

    /** Đường dẫn file riêng tư nếu chữ ký đúng và chưa hết hạn, và file có thật. Sai chữ ký hay hết hạn: rỗng. */
    Optional<Path> openPrivate(String key, long expires, String signature) {
        boolean valid = clock.instant().getEpochSecond() <= expires
                // So bằng thời gian cố định để không dò được chữ ký từng ký tự qua độ trễ.
                && MessageDigest.isEqual(sign(key, expires).getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
        if (!valid) {
            return Optional.empty();
        }
        return resolve(privateRoot, key).filter(Files::isRegularFile);
    }

    private String sign(String key, long expires) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signKey, "HmacSHA256"));
            byte[] tag = mac.doFinal((key + "\n" + expires).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(tag);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không ký được URL", e);
        }
    }

    private static Optional<Path> resolve(Path base, String key) {
        // Chặn đường dẫn thoát khỏi thư mục gốc (StorageKeys), rồi kiểm tra lại sau khi chuẩn hoá.
        if (!StorageKeys.valid(key)) {
            return Optional.empty();
        }
        Path path = base.resolve(key).normalize();
        return path.startsWith(base) ? Optional.of(path) : Optional.empty();
    }
}
