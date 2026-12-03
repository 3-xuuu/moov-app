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
   - Máy shared-core, Ubuntu 24.04 LTS, đĩa 30GB, cùng region với VM hiện tại: chạy bền 1 vCPU, chỉ lên 2 vCPU trong thời gian ngắn. Plan GĐ1 mục 4.12 tính tải cho `e2-medium` (4GB), nhưng prod đang chạy `e2-small` (2GB). Cỡ chính thức chọn sau khi đo k6 (plan GĐ3, mục G0c). Sức chịu tải ở plan GĐ1 mục 4.12.
   - Đặt IP ngoài là static.
   - Service account: tạo riêng `moov-app-vm` (không dùng service account mặc định của Compute), access scopes "Allow full
     access to all Cloud APIs": quyền thật do IAM quyết định, và nó chỉ có quyền tạo object ở bucket backup (bước 4).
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
   jq -c . key.json   # một dòng: dán vào GCS_CREDENTIALS_JSON ở bước 5, trong dấu nháy đơn
   shred -u key.json
   # Backup DB (mục "Backup DB" dưới). VM tạo và đọc được object nhưng KHÔNG xoá hay ghi đè được: VM bị chiếm cũng không
   # phá được bản cũ (đọc thì VM vốn đã đọc được DB). Bản quá 30 ngày tự xoá.
   gcloud storage buckets create gs://moov-app-backups --location=<region> --uniform-bucket-level-access --public-access-prevention
   echo '{"rule":[{"action":{"type":"Delete"},"condition":{"age":30}}]}' > lifecycle.json
   gcloud storage buckets update gs://moov-app-backups --lifecycle-file=lifecycle.json && rm lifecycle.json
   gcloud storage buckets add-iam-policy-binding gs://moov-app-backups \
     --member=serviceAccount:moov-app-vm@<project>.iam.gserviceaccount.com --role=roles/storage.objectCreator
   gcloud storage buckets add-iam-policy-binding gs://moov-app-backups \
     --member=serviceAccount:moov-app-vm@<project>.iam.gserviceaccount.com --role=roles/storage.objectViewer
   ```
   Api ký URL bằng khoá này ngay trên máy (không gọi IAM qua mạng), nên phải là khoá JSON của service account; credentials của
   máy GCE không dùng được. Ảnh và audio tải thẳng từ `storage.googleapis.com`, không qua VM. GCS không gắn được header
   `nosniff` và `Content-Security-Policy` như bản dev; lý do chấp nhận ở `GcsFileStorage`.
5. **File `.env`** trên VM:
   ```bash
   mkdir -p /home/moovpark/moov-app
   ```
   Chép `infra/.env.example` thành `/home/moovpark/moov-app/.env`, rồi điền giá trị thật. Sinh mật khẩu DB bằng `openssl rand -base64 32`.
6. **Cloudflare** (zone `moovpark.com`):
   - Tạo API token có quyền `Zone.DNS:Edit`, chỉ cho zone `moovpark.com`. Dán vào `CLOUDFLARE_API_TOKEN` trong `.env`.
   - Hai record `app` và `*.app` là A record trỏ IP VM, tắt proxy (DNS only). Làm như vậy nếu dựng lại VM mới. Thêm record `domains.app` (A, trỏ IP VM, DNS only) cho tên miền riêng của trung tâm (mục "Tên miền riêng"); `*.app` đã phủ nó nhưng nên có record riêng để rõ ý và không mất khi ai đó đổi `*.app`. (Trước 19/11 hai record này là CNAME về site tạm trên Vercel; site đó chờ chủ dự án gỡ, plan GĐ3 mục G0f.)
7. **GitHub repo `3-xuuu/moov-app`** → Settings:
   - Secrets and variables → Actions, thêm `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `SERVER_HOST` (IP VM mới), `SERVER_USER` (`moovpark`), `SERVER_SSH_KEY` (nội dung `~/.ssh/moov_app_ci`).
   - Environments: tạo `production`. Nếu gói GitHub cho phép, bật Required reviewers.
8. **Deploy:** Actions → Deploy → Run workflow.

## Tên miền riêng của trung tâm

Trung tâm có thể cho học sinh vào app bằng tên miền của họ (ví dụ `hocvien.trungtam.vn`) thay cho `<slug>.app.moovpark.com` (plan GĐ3, C5).

**Việc của Moov (một lần):**
1. Record `domains.app.moovpark.com`: A, trỏ IP VM, DNS only (xem bước 6).
2. Đặt `MOOVAPP_VM_PUBLIC_IPS=<IP VM>` trong `.env` (nhiều IP thì cách nhau dấu phẩy). Trống thì mục "Tên miền riêng" ở màn Thương hiệu ẩn. Giá trị phải khớp IP mà `domains.app.moovpark.com` trả ra: api xác minh bằng cách đòi tên miền của khách phân giải ra đúng IP này.
3. Mở `tcp:80`, `tcp:443`, `udp:443` (đã có ở bước 1). Caddy cấp chứng chỉ Let's Encrypt cho từng tên miền khách theo yêu cầu (HTTP-01 hoặc TLS-ALPN-01, cần cổng 80 và 443 mở ra internet).

**Cách hoạt động:** Caddy chỉ xin chứng chỉ khi api trả 200 cho `GET http://api:8080/internal/domains/ask?domain=<host>`, tức là tên miền đã xác minh DNS của một trung tâm ACTIVE. Đường dẫn `/internal/...` không nằm trong `/api` nên Caddy không bao giờ chuyển nó ra ngoài, và api chỉ trả lời nguồn nội bộ (mạng Docker). Kiểm lại: `docker compose exec caddy wget -qO- --server-response "http://api:8080/internal/domains/ask?domain=chua-co.example.com"` phải ra 404.

**Hướng dẫn cho trung tâm** (hiện trên màn Thương hiệu sau khi thêm tên miền, cùng nội dung):
- Bản ghi TXT `_moov-verify.<tên miền>` có giá trị là token hiển thị trên màn hình (chứng minh quyền điều khiển DNS).
- Tên miền con (`hocvien.trungtam.vn`): CNAME tới `domains.app.moovpark.com`. Tên miền gốc (`trungtam.vn`, không đặt CNAME được): bản ghi A tới IP VM.
- Bấm "Kiểm tra". Moov kiểm lại mỗi 6 giờ cả TXT lẫn IP: sai hai lượt liên tiếp thì tên miền ngừng chạy (học sinh vẫn vào được bằng địa chỉ Moov) và Caddy ngừng cấp chứng chỉ mới.
- Nếu tên miền dùng Cloudflare proxy (đám mây cam), IP phân giải ra là của Cloudflare nên xác minh sẽ không qua: chuyển sang DNS only.

**Khi gỡ lỗi:** tên miền không vào được thì kiểm theo thứ tự: trạng thái ở màn Thương hiệu (Đang chạy?), `dig +short <tên miền>` ra IP VM?, `docker compose logs caddy | grep <tên miền>` (lỗi cấp chứng chỉ, `ask` trả gì), rồi `docker compose logs web` (proxy.ts hỏi api host này là của ai).

## Deploy tự động

Push `main` đụng `api/`, `web/` hay `infra/` chạy `.github/workflows/deploy.yml`: test (api chia 6 nhóm song song: `content`, `learning`, `ai`, `people`, `money`, `rest`; web: lint, typecheck, i18n, build) → build 3 image đẩy lên Docker Hub (`:<sha>` và `:latest`) → chép `docker-compose.yml`, `Caddyfile`, `backup-db.sh` lên VM → `backup-db.sh --local-only` (lỗi thì dừng, không deploy) → `docker compose up` → reload Caddy → chờ `/api/health` tối đa 5 phút. Không lên thì tự đưa api và web về tag đang chạy trước đó (migration Flyway đã chạy không tự hoàn lại: khôi phục DB từ backup nếu bản cũ không chạy được với schema mới). Xong thì xoá image api, web cũ, giữ bản mới và các bản quay về được.

- Giờ cấm 17h–22h (giờ Việt Nam): push main vẫn chạy test nhưng KHÔNG build, KHÔNG deploy. Deploy sau bằng Actions → Deploy → Run workflow (tick `force` nếu bắt buộc deploy trong giờ cấm). Lịch thi của trung tâm workflow không biết: tự kiểm trước khi push.
- Chạy tay cũng dùng `Run workflow` (cùng các bước trên).
- Chỉ push docs hay file ngoài `api/`, `web/`, `infra/` thì không chạy gì. Chạy test nhóm riêng ở máy: `cd api && ./gradlew test -PtestGroup=ai` (nhóm khai ở `api/build.gradle`; `rest` là phần còn lại ngoài các nhóm đó).
- Hết quota Actions thì deploy tay (build ở máy, `docker save` qua ssh); các bước giống file workflow.
- Secret cần có: `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `SERVER_HOST`, `SERVER_USER`, `SERVER_SSH_KEY`. Đổi VM thì đổi `SERVER_HOST` và `SERVER_SSH_KEY`.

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
  bash backup-db.sh          # dump, kiểm tra, tải lên bucket (mục "Backup DB")
  docker compose up -d db
  ```
- Backup DB: mục "Backup DB" dưới.

## Backup DB

Mỗi ngày một bản `pg_dump` lên `gs://moov-app-backups/db/` (plan mục 4.2, 4.12: hỏng VM thì mất tối đa 24 giờ dữ liệu).
Deploy chép `backup-db.sh` cạnh `docker-compose.yml`. Bật cron một lần trên VM (`crontab -e` của user `moovpark`; giờ của
VM là UTC, 20:00 UTC là 03:00 giờ Việt Nam, ngoài giờ học). Script tự ghi log vào `~/backups/backup.log`:

```cron
0 20 * * * bash /home/moovpark/moov-app/backup-db.sh > /dev/null 2>&1
```

Script dump trong container `db`, đọc lại cả bản dump (`pg_restore -f /dev/null`, bắt được file cụt), tải lên bucket với tên
có đuôi ngẫu nhiên, tải bù bản nào lần trước chưa tải được, và giữ 3 bản gần nhất ở `~/backups`. Bật xong thì chạy thử
`bash backup-db.sh` rồi `gcloud storage ls gs://moov-app-backups/db/`. Lần đầu cũng là lần kiểm quyền IAM thật (bước 4).
Cron không báo khi lỗi: xem `~/backups/backup.log` định kỳ (dòng `LỖI`).

Bản dump có SĐT và email học sinh ĐÃ MÃ HOÁ bằng `MOOV_PII_KEY`. Khôi phục mà mất khoá đó là mất các cột này: lưu khoá ở
nơi riêng (trình quản lý mật khẩu của chủ dự án), không chung với backup.

**Khôi phục** (ngoài giờ học; api ngừng trong lúc khôi phục). Thử vào database tạm trước: một bản trong bucket có thể không
phải do script tạo (ai có quyền của VM cũng tạo được object).

```bash
cd /home/moovpark/moov-app
gcloud storage ls -l gs://moov-app-backups/db/                    # chọn bản cần khôi phục
gcloud storage cp gs://moov-app-backups/db/<tên bản>.dump ~/restore.dump
docker compose stop api
# 1. Thử vào database tạm, xem có đủ dữ liệu không:
docker compose exec -T db sh -c 'createdb -U "$POSTGRES_USER" moovapp_check'
docker compose exec -T db sh -c 'pg_restore -U "$POSTGRES_USER" -d moovapp_check --no-owner --exit-on-error' < ~/restore.dump
docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d moovapp_check -c "SELECT count(*) FROM centers"'
docker compose exec -T db sh -c 'dropdb -U "$POSTGRES_USER" moovapp_check'
# 2. Tạo lại database rồi khôi phục trong MỘT transaction: lỗi giữa chừng thì không còn DB nửa cũ nửa mới, và bảng do
#    migration sau thời điểm backup tạo ra cũng mất theo (Flyway chạy lại chúng khi api lên).
docker compose exec -T db sh -c 'dropdb -U "$POSTGRES_USER" "$POSTGRES_DB" && createdb -U "$POSTGRES_USER" "$POSTGRES_DB"'
docker compose exec -T db sh -c 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner --single-transaction --exit-on-error' < ~/restore.dump
docker compose start api
rm ~/restore.dump
```

Khôi phục DB không đụng tới file ở GCS: media đã xoá sau thời điểm backup thì dòng có mà file không còn (ảnh, audio đó
không hiện). Dữ liệu sau thời điểm backup (nộp bài, mã kích hoạt, nạp credit) mất, kể cả `payment_ipn_log`: tiền trung tâm
đã nạp trong khoảng đó phải đối soát với trang merchant của VNPAY rồi cộng tay (Moov admin, ghi lý do).
