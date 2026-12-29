package com.moovpark.moovapp.storage.internal;

import com.google.auth.ServiceAccountSigner;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import com.google.cloud.WriteChannel;
import com.google.cloud.http.HttpTransportOptions;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageOptions;
import com.google.cloud.storage.StorageRetryStrategy;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Prod ({@code moovapp.storage.type=gcs}): hai bucket GCS (plan mục 4.2). Bucket công khai giữ logo và icon app (URL không hết
 * hạn, plan mục 4.8). Bucket riêng tư giữ ảnh, audio bài học và báo cáo Excel, chỉ đọc qua URL ký V4.
 *
 * <p>URL ký được ký ngay trên máy bằng khoá của service account ({@link ServiceAccountSigner}), không gọi mạng: {@code
 * signedUrl} được gọi cho cả danh sách media. Vì vậy chỉ nhận khoá JSON của service account, không nhận credentials của
 * máy GCE (bản đó ký qua IAM signBlob, mỗi URL một lời gọi mạng).</p>
 *
 * <p>Header khi phát file riêng tư: Content-Type và Content-Disposition đặt ở metadata của object lúc tải lên (ảnh, audio
 * phát inline; Excel tải về). GCS KHÔNG gắn được {@code X-Content-Type-Options: nosniff} và {@code Content-Security-Policy:
 * sandbox} như {@code LocalMediaController}: chủ dự án chấp nhận (16/11) vì file phát từ {@code storage.googleapis.com}, khác
 * origin với app, nên script trong file (nếu loại file bị nhận nhầm) không đọc được cookie hay gọi được API của Moov; và
 * Content-Type do server đặt theo loại đã nhận diện từ nội dung ({@code MediaSniffer}), không theo client.</p>
 */
@Component
@ConditionalOnProperty(name = "moovapp.storage.type", havingValue = "gcs")
class GcsFileStorage implements FileStorage {

    static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    // Tải lên từng khúc 2 MiB (GCS đòi bội số 256 KiB). Mặc định của thư viện là 16 MiB trong heap cho mỗi lượt tải lên,
    // quá nhiều với heap khoảng 700MB khi vài giáo viên cùng tải audio 20MB.
    private static final int CHUNK_BYTES = 2 * 1024 * 1024;

    private final Storage storage;
    private final ServiceAccountSigner signer;
    private final String publicBucket;
    private final String mediaBucket;

    @Autowired
    GcsFileStorage(StorageProperties properties) {
        this(properties.gcs(), credentials(properties.gcs()));
    }

    private GcsFileStorage(StorageProperties.Gcs gcs, ServiceAccountCredentials credentials) {
        this(StorageOptions.newBuilder()
                .setCredentials(credentials)
                .setProjectId(credentials.getProjectId())
                .setTransportOptions(HttpTransportOptions.newBuilder()
                        // Timeout chung (OutboundHttp). Read timeout tính cho từng khúc tải lên, không cho cả file.
                        .setConnectTimeout((int) OutboundHttp.CONNECT_TIMEOUT.toMillis())
                        .setReadTimeout((int) OutboundHttp.READ_TIMEOUT.toMillis())
                        .build())
                // Mặc định thư viện chỉ thử lại thao tác nó coi là idempotent (có điều kiện generation), nên create và delete
                // gặp 429/503 là hỏng luôn. Ở đây cả hai đều an toàn khi lặp: key media là uuid mới, key công khai chứa hash
                // nội dung (ghi lại cùng nội dung), xoá lặp chỉ là không có gì để xoá.
                .setStorageRetryStrategy(StorageRetryStrategy.getUniformStorageRetryStrategy())
                .build()
                .getService(), credentials, gcs);
    }

    GcsFileStorage(Storage storage, ServiceAccountSigner signer, StorageProperties.Gcs gcs) {
        this.storage = storage;
        this.signer = signer;
        this.publicBucket = required(gcs.publicBucket(), "public-bucket");
        this.mediaBucket = required(gcs.mediaBucket(), "media-bucket");
    }

    @Override
    public String putPublic(String key, byte[] content, String contentType) {
        BlobInfo info = BlobInfo.newBuilder(publicBucket, StorageKeys.require(key))
                .setContentType(contentType)
                // Key chứa hash nội dung (đổi nội dung là đổi key, FileStorage.putPublic) nên cache vĩnh viễn được.
                .setCacheControl("public, max-age=31536000, immutable")
                .build();
        storage.create(info, content);
        // Cùng origin với URL ký (MEDIA_ORIGIN trong CSP của web). URL đầy đủ được lưu ở centers.logo_url.
        return "https://storage.googleapis.com/" + publicBucket + "/" + key;
    }

    @Override
    public Optional<byte[]> readPublic(String key) {
        Blob blob = storage.get(BlobId.of(publicBucket, StorageKeys.require(key)));
        return blob == null ? Optional.empty() : Optional.of(blob.getContent());
    }

    @Override
    public void putPrivate(String key, InputStream content, long length, String contentType) {
        BlobInfo info = BlobInfo.newBuilder(mediaBucket, StorageKeys.require(key))
                .setContentType(contentType)
                .setContentDisposition(disposition(contentType))
                .setCacheControl(cacheControl(contentType))
                .build();
        // Tải lên kiểu resumable: object chỉ xuất hiện khi close() gửi khúc cuối. Lỗi giữa chừng thì KHÔNG close (bỏ phiên
        // tải lên, GCS tự huỷ sau một tuần), để file ghi dở không thành file thật. Vì vậy không dùng try-with-resources hay
        // finally: close() ở đó sẽ chốt luôn file dở.
        WriteChannel writer = storage.writer(info);
        writer.setChunkSize(CHUNK_BYTES);
        long written = 0;
        try {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = content.read(buffer)) != -1) {
                written += read;
                if (written > length) {
                    break;
                }
                ByteBuffer chunk = ByteBuffer.wrap(buffer, 0, read);
                while (chunk.hasRemaining()) {
                    writer.write(chunk);
                }
            }
            if (written != length) {
                // Luồng đứt giữa chừng hoặc dài hơn khai báo.
                throw new IOException("Đọc " + (written > length ? "hơn " : "") + written + " byte, khai báo " + length);
            }
            writer.close();
        } catch (IOException e) {
            throw new UncheckedIOException("Không ghi được file riêng tư " + key, e);
        }
    }

    @Override
    public void copyPrivate(String sourceKey, String targetKey) {
        BlobId source = BlobId.of(mediaBucket, StorageKeys.require(sourceKey));
        BlobId target = BlobId.of(mediaBucket, StorageKeys.require(targetKey));
        Blob original = storage.get(source);
        if (original == null) {
            throw new IllegalArgumentException("Không có file nguồn " + sourceKey);
        }
        // Metadata đặt tường minh từ bản gốc (không dựa vào việc GCS tự chép): Content-Type, Disposition, Cache-Control giống hệt một file tải lên trực tiếp.
        BlobInfo info = BlobInfo.newBuilder(target).setContentType(original.getContentType()).setContentDisposition(original.getContentDisposition())
                .setCacheControl(original.getCacheControl()).build();
        // Chép phía server (cùng bucket, vài MB). getResult() lặp tới khi xong nếu GCS chia nhiều bước.
        storage.copy(Storage.CopyRequest.newBuilder().setSource(source).setTarget(info).build()).getResult();
    }

    @Override
    public Optional<java.io.InputStream> openPrivate(String key) {
        if (!StorageKeys.valid(key)) {
            return Optional.empty();
        }
        Blob blob = storage.get(BlobId.of(mediaBucket, key));
        // reader() tải từng khúc, không kéo cả file vào heap.
        return blob == null ? Optional.empty() : Optional.of(java.nio.channels.Channels.newInputStream(blob.reader()));
    }

    @Override
    public void deletePrivate(String key) {
        // Như bản local: key không hợp lệ thì không có file nào để xoá. delete trả false khi không có file.
        if (StorageKeys.valid(key)) {
            storage.delete(BlobId.of(mediaBucket, key));
        }
    }

    @Override
    public String signedUrl(String key, Duration ttl) {
        BlobInfo info = BlobInfo.newBuilder(mediaBucket, StorageKeys.require(key)).build();
        return storage.signUrl(info, ttl.toSeconds(), TimeUnit.SECONDS,
                Storage.SignUrlOption.withV4Signature(),
                Storage.SignUrlOption.signWith(signer)).toString();
    }

    /** Ảnh và audio hiện, nghe ngay trên trang; báo cáo Excel tải về; loại khác tải về cho chắc (không bao giờ render). */
    static String disposition(String contentType) {
        if (XLSX.equals(contentType)) {
            return "attachment; filename=\"bao-cao-hoc-sinh.xlsx\"";
        }
        return contentType != null && (contentType.startsWith("image/") || contentType.startsWith("audio/") || contentType.startsWith("video/")) ? "inline" : "attachment";
    }

    /**
     * Báo cáo Excel có dữ liệu học sinh: {@code no-store}, như bản dev, để máy dùng chung ở trung tâm không giữ file trong
     * cache sau khi file đã bị xoá. Ảnh và audio cache trong phiên (URL ký sống 1 giờ) để phát lại trong bài không tải lại.
     */
    static String cacheControl(String contentType) {
        return contentType != null && (contentType.startsWith("image/") || contentType.startsWith("audio/") || contentType.startsWith("video/")) ? "private, max-age=3600" : "no-store";
    }

    static ServiceAccountCredentials credentials(StorageProperties.Gcs gcs) {
        String json = gcs == null ? null : gcs.credentialsJson();
        if (json == null || json.isBlank()) {
            throw new IllegalStateException("moovapp.storage.gcs.credentials-json (GCS_CREDENTIALS_JSON) bắt buộc khi moovapp.storage.type=gcs");
        }
        GoogleCredentials credentials;
        try {
            credentials = GoogleCredentials.fromStream(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            // Không đưa nội dung khoá vào thông báo lỗi.
            throw new IllegalStateException("GCS_CREDENTIALS_JSON không đọc được (" + e.getClass().getSimpleName() + ")");
        }
        if (!(credentials instanceof ServiceAccountCredentials serviceAccount)) {
            throw new IllegalStateException("GCS_CREDENTIALS_JSON phải là khoá JSON của service account (\"type\": \"service_account\")"
                    + " để ký URL ngay trên máy");
        }
        return serviceAccount;
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("moovapp.storage.gcs." + name + " bắt buộc khi moovapp.storage.type=gcs");
        }
        return value.strip();
    }
}
