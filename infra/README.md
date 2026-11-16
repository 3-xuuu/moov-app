# Hạ tầng Moov App

Moov App chạy trên 1 VM GCP riêng, tách khỏi VM của moovpark-backend. VM đó (e2-medium, 4GB) đã dùng khoảng 3,6GB.

| Container | Image | Việc |
|---|---|---|
| `caddy` | `moov-app-caddy` (`Dockerfile.caddy`) | TLS cho `app.moovpark.com` và `*.app.moovpark.com`, định tuyến `/api/*` sang api, còn lại sang web |
| `web` | `moov-app-web` | Next.js standalone, cổng 3000 |
| `api` | `moov-app-api` | Spring Boot, cổng 8080, health ở `/api/health` |
| `db` | `postgres:16-alpine` | Volume `db_data`, không mở cổng ra ngoài |

## Dựng VM lần đầu

Làm đúng thứ tự. Bước 7 cần VM đã chạy, nếu không Caddy không lấy được cert.

1. **Tạo VM** trên GCP Console:
   - Máy `e2-medium` (4GB), Ubuntu 24.04 LTS, đĩa 30GB, cùng region với VM hiện tại. Đây là máy shared-core: chạy bền 1 vCPU, chỉ lên 2 vCPU trong thời gian ngắn. Sức chịu tải ở plan mục 4.12.
   - Đặt IP ngoài là static.
   - Firewall: mở `tcp:80`, `tcp:443`, `udp:443`.
2. **Cài Docker** (SSH vào VM):
   ```bash
   curl -fsSL https://get.docker.com | sudo sh
   sudo usermod -aG docker moovpark
   ```
   Đăng xuất rồi vào lại để quyền nhóm `docker` có hiệu lực.
3. **Khoá SSH cho CI** (trên máy dev):
   ```bash
   ssh-keygen -t ed25519 -f ~/.ssh/moov_app_ci -C moov-app-ci -N ""
   ```
   Chép `~/.ssh/moov_app_ci.pub` vào `/home/moovpark/.ssh/authorized_keys` trên VM.
4. **Bucket GCS** (plan mục 4.2). Cùng region với VM, thay `<region>` và `<project>`:
   ```bash
   # Công khai: logo, icon app (URL không hết hạn, điện thoại lưu lúc cài app). allUsers chỉ ĐỌC từng file
   # (legacyObjectReader); objectViewer còn cho liệt kê bucket, lộ id của mọi trung tâm kể cả trung tâm không lên danh bạ.
   gcloud storage buckets create gs://moov-app-public --location=<region> --uniform-bucket-level-access
   gcloud storage buckets add-iam-policy-binding gs://moov-app-public --member=allUsers --role=roles/storage.legacyObjectReader
   # Riêng tư: ảnh, audio bài học, báo cáo Excel. Chỉ đọc qua URL ký 1 giờ (báo cáo 10 phút). Tắt soft delete (mặc định
   # giữ file đã xoá 7 ngày): báo cáo có dữ liệu học sinh và media bị gỡ vì khiếu nại phải mất thật khi xoá.
   gcloud storage buckets create gs://moov-app-media --location=<region> --uniform-bucket-level-access --public-access-prevention \
     --soft-delete-duration=0
   # Service account chỉ có quyền trên hai bucket này (không cấp ở mức project).
   gcloud iam service-accounts create moov-app-storage
   SA=moov-app-storage@<project>.iam.gserviceaccount.com
   for b in moov-app-public moov-app-media; do
     gcloud storage buckets add-iam-policy-binding gs://$b --member=serviceAccount:$SA --role=roles/storage.objectAdmin
   done
   gcloud iam service-accounts keys create key.json --iam-account=$SA
   jq -c . key.json   # một dòng: dán vào GCS_CREDENTIALS_JSON ở bước 6, trong dấu nháy đơn
   shred -u key.json
   ```
   Api ký URL bằng khoá này ngay trên máy (không gọi IAM qua mạng), nên phải là khoá JSON của service account; credentials của
   máy GCE không dùng được. Ảnh và audio tải thẳng từ `storage.googleapis.com`, không qua VM. GCS không gắn được header
   `nosniff` và `Content-Security-Policy` như bản dev; lý do chấp nhận ở `GcsFileStorage`.
5. **Zalo ZNS** (OTP tới SĐT, plan mục 4.5). Cần Zalo OA đã xác thực và một ứng dụng trên Zalo for Developers liên kết
   với OA. Đăng ký mẫu ZNS gửi OTP (một tham số chứa mã, ví dụ `otp`), chờ Zalo duyệt. Lấy `ZALO_APP_ID`, `ZALO_APP_SECRET`,
   `ZNS_OTP_TEMPLATE_ID`, và một refresh token OA (cấp quyền cho ứng dụng theo OAuth v4 của OA, hoặc công cụ API Explorer)
   làm `ZALO_OA_REFRESH_TOKEN`. Refresh token của Zalo dùng MỘT lần: api đổi nó lấy cặp mới ở lần gửi đầu và từ đó giữ cặp
   token ở bảng `zalo_oa_tokens`. Nếu log báo "Zalo từ chối refresh token OA" (chuỗi token gãy; api thôi gọi Zalo, mọi OTP
   tới SĐT báo lỗi), lấy refresh token mới, đặt vào `ZALO_OA_REFRESH_TOKEN` trong `.env` rồi `docker compose up -d api`:
   lúc khởi động api thấy token khác token đã khởi tạo chuỗi cũ và bắt đầu chuỗi mới. Không sửa DB bằng tay.
   Chưa có SMS dự phòng: số không phải Việt Nam hay ZNS lỗi thì học sinh đăng nhập bằng email.
6. **File `.env`** trên VM:
   ```bash
   mkdir -p /home/moovpark/moov-app
   ```
   Chép `infra/.env.example` thành `/home/moovpark/moov-app/.env`, rồi điền giá trị thật. Sinh mật khẩu DB bằng `openssl rand -base64 32`.
7. **Cloudflare** (zone `moovpark.com`):
   - Tạo API token có quyền `Zone.DNS:Edit`, chỉ cho zone `moovpark.com`. Dán vào `CLOUDFLARE_API_TOKEN` trong `.env`.
   - Sửa 2 record `app` và `*.app`. Hiện cả hai đang là CNAME về Vercel, và `app.moovpark.com` đang trả 404. Đổi thành A record trỏ IP VM mới, tắt proxy (DNS only).
8. **GitHub repo `3-xuuu/moov-app`** → Settings:
   - Secrets and variables → Actions, thêm `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `SERVER_HOST` (IP VM mới), `SERVER_USER` (`moovpark`), `SERVER_SSH_KEY` (nội dung `~/.ssh/moov_app_ci`).
   - Environments: tạo `production`. Nếu gói GitHub cho phép, bật Required reviewers.
9. **Deploy:** Actions → Deploy → Run workflow.

## Kiểm tra sau deploy

```bash
curl -fsS https://app.moovpark.com/api/health      # {"status":"UP"}
curl -sI https://test.app.moovpark.com/ | head -1   # HTTP/2 200, cert wildcard hợp lệ
```

## Rollback

```bash
cd /home/moovpark/moov-app
IMAGE_TAG=<commit sha cũ> docker compose up -d --no-deps api web caddy
```

## Ghi chú

- Deploy làm api ngừng vài chục giây. Caddy giữ request chờ tối đa 30 giây. Chỉ deploy ngoài 17h–22h và không deploy khi trung tâm có lịch thi.
- Deploy không tạo lại container `db` (`--no-recreate`), để DB không khởi động lại khi chưa backup. Đổi cấu hình `db` trong `docker-compose.yml` (image, `command`, `mem_limit`...) phải áp dụng tay trên VM. Làm ngoài giờ học, vì DB khởi động lại thì api lỗi trong lúc đó:
  ```bash
  cd /home/moovpark/moov-app
  docker compose exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -Fc "$POSTGRES_DB"' > ~/moovapp-$(date +%F-%H%M).dump
  docker compose up -d db
  ```
- Backup DB hằng ngày lên GCS làm ở tuần 7 (`docs/MOOV_APP_GIAI_DOAN_1_PLAN.md`).
