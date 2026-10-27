# Hạ tầng Moov App

Moov App chạy trên 1 VM GCP riêng, tách khỏi VM của moovpark-backend. VM đó (e2-medium, 4GB) đã dùng khoảng 3,6GB.

| Container | Image | Việc |
|---|---|---|
| `caddy` | `moov-app-caddy` (`Dockerfile.caddy`) | TLS cho `app.moovpark.com` và `*.app.moovpark.com`, định tuyến `/api/*` sang api, còn lại sang web |
| `web` | `moov-app-web` | Next.js standalone, cổng 3000 |
| `api` | `moov-app-api` | Spring Boot, cổng 8080, health ở `/api/health` |
| `db` | `postgres:16-alpine` | Volume `db_data`, không mở cổng ra ngoài |

## Dựng VM lần đầu

Làm đúng thứ tự. Bước 5 cần VM đã chạy, nếu không Caddy không lấy được cert.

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
4. **File `.env`** trên VM:
   ```bash
   mkdir -p /home/moovpark/moov-app
   ```
   Chép `infra/.env.example` thành `/home/moovpark/moov-app/.env`, rồi điền giá trị thật. Sinh mật khẩu DB bằng `openssl rand -base64 32`.
5. **Cloudflare** (zone `moovpark.com`):
   - Tạo API token có quyền `Zone.DNS:Edit`, chỉ cho zone `moovpark.com`. Dán vào `CLOUDFLARE_API_TOKEN` trong `.env`.
   - Sửa 2 record `app` và `*.app`. Hiện cả hai đang là CNAME về Vercel, và `app.moovpark.com` đang trả 404. Đổi thành A record trỏ IP VM mới, tắt proxy (DNS only).
6. **GitHub repo `3-xuuu/moov-app`** → Settings:
   - Secrets and variables → Actions, thêm `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `SERVER_HOST` (IP VM mới), `SERVER_USER` (`moovpark`), `SERVER_SSH_KEY` (nội dung `~/.ssh/moov_app_ci`).
   - Environments: tạo `production`. Nếu gói GitHub cho phép, bật Required reviewers.
7. **Deploy:** Actions → Deploy → Run workflow.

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
