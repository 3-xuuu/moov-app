# Load test (plan mục 7.4)

Đo xem một VM e2-medium chịu được bao nhiêu học sinh học cùng lúc. Mục tiêu giai đoạn 1: **300 học sinh, p95 dưới 500ms, lỗi
dưới 1%**, container `api` không khởi động lại, RAM các container không chạm `mem_limit`. Không bao giờ chạy trên prod.

| File | Việc |
|---|---|
| `seed.py` | Dựng dữ liệu qua API: trung tâm, khoá học, mã, 300 học sinh đã kích hoạt. Ghi `students.json` (có token phiên, đã `.gitignore`) |
| `learn.js` | Kịch bản k6: học sinh học, xuất PDF/Excel, tạo lô 1.000 mã |

**Trạng thái:** `seed.py` đã chạy thật với api dev (4 và 5 học sinh, 2 trung tâm). Số điện thoại giả của học sinh chọn NGẪU NHIÊN mỗi lần seed (dùng lại một dải thì mỗi tài khoản tích thêm thiết bị và tới lần thứ ba không đăng ký được máy); seed từ chối tên miền `moovpark.com`. `learn.js` mới được chạy THỬ từng kịch bản
bằng một lớp mô phỏng API k6 trên Node với api dev (đúng đường dẫn, nội dung request, làm mới phiên, kết quả 200/201/204);
**chưa chạy với k6 thật** và chưa đo gì. Lần chạy thật đầu tiên có thể phải chỉnh cú pháp k6.

## 1. Dựng VM tạm

Cùng loại với prod (e2-medium), dựng bằng chính `infra/docker-compose.yml` (`infra/README.md` các bước 1, 2, 4 bước DNS,
`.env`; bỏ qua bucket, Zalo, deploy qua CI: chép compose, Caddyfile và `.env` tay). Dùng một tên miền thử riêng, ví dụ
`loadtest.example.com` (A record cho gốc và `*.`), không dùng `app.moovpark.com`. Thêm vào `.env` của VM:

```env
MOOVAPP_OTP_SENDER=log
MOOVAPP_EMAIL_SENDER=log
MOOVAPP_STORAGE_TYPE=local
MOOVAPP_ALLOW_LOG_SENDERS=true
MOOVAPP_STUDENT_AUTH_OTP_PER_IP_PER_DAY=100000
MOOVAPP_STUDENT_AUTH_OTP_VERIFY_PER_IP_PER_QUARTER_HOUR=100000
MOOV_BOOTSTRAP_ADMIN_EMAIL=admin@loadtest.example.com
```

OTP và link đặt mật khẩu in ra log api: `seed.py` đọc chúng ở đó (không đọc DB). `ProductionConfigGuard` chỉ cho các dòng trên
khi có `MOOVAPP_ALLOW_LOG_SENDERS=true`. Hạn mức theo IP nâng vì cả 300 học sinh được dựng từ một máy.

## 2. Seed (trên VM)

```bash
cd /home/moovpark/moov-app
python3 loadtest/seed.py --domain loadtest.example.com --moov-admin-email admin@loadtest.example.com \
    --log-cmd 'docker compose logs --no-color --since 15m api' --students 300 --centers 5
```

Chép `seed.py` lên VM (chỉ cần Python 3, không thư viện). Mất vài phút. Tạo 5 trung tâm (tối đa 5: hạn mức đăng ký theo IP là
5 lần mỗi giờ), mỗi trung tâm một lô 1.000 mã để xuất file, trung tâm cuối thêm lô 10.000 mã chỉ xuất Excel (nâng
`code.max_per_batch`). Chép `students.json` về máy chạy k6.

**Seed chỉ dùng được MỘT lần chạy k6.** Refresh token của học sinh và chủ trung tâm xoay vòng khi dùng: chạy lại với file cũ
là dùng lại token đã xoay, api thu hồi cả phiên và mọi request 401. Chạy k6 lần nữa thì seed lại.

Thử ở máy dev (api chạy thẳng, log ra file): thêm `--direct-url http://localhost:8080 --scheme http --port 3000 --domain
app.localhost --log-file <file log>` và dùng DB riêng, không dùng DB dev đang có dữ liệu.

## 3. Chạy k6 (trên máy khác, không phải VM đang đo)

```bash
k6 run -e SEED_FILE=students.json loadtest/learn.js            # 300 học sinh, 30 phút
k6 run -e SEED_FILE=students.json -e VUS=50 -e DURATION=5m loadtest/learn.js   # thử nhỏ
```

| Kịch bản | Việc |
|---|---|
| `students` | Mỗi học sinh: mở bài, nộp 5 bài tập, xem tiến độ; một request mỗi 15 đến 20 giây (`THINK_MIN`, `THINK_MAX`). Access token học sinh sống 5 phút nên mỗi học sinh làm mới phiên mỗi 4 phút (300 học sinh khoảng 1 request làm mới mỗi giây, nằm trong số đo) |
| `exports` | Từ phút 2: các trung tâm cùng tải PDF thẻ và Excel của lô thành từng ĐỢT mỗi 8 phút (`EXPORT_PERIOD_MIN`); lô lớn chỉ Excel. Api cho 30 lượt tải mỗi giờ mỗi trung tâm nên không tải liên tục. Đếm 503 `EXPORT_BUSY` và 429 |
| `issue` | Phút 3, một lần: tạo lô 1.000 mã rồi xuất PDF thẻ (đo thời gian dựng ngay trong request) |

`VUS` không được vượt số học sinh đã seed. Đạt khi hết `thresholds` ở cuối bản tóm tắt: `http_req_duration{kind:student}` p95 dưới
500ms, `http_req_failed{kind:student}` dưới 1%.

## 4. Theo dõi trên VM trong lúc chạy

k6 không thấy phần này, nên đo tay:

```bash
docker stats --no-stream                 # RAM từng container so với mem_limit (api 1g, web 384m, db 512m)
docker compose ps                        # cột STATUS: api không được "Restarting" hay uptime ngắn
docker compose logs --since 35m api | grep -ci 'OutOfMemory'   # phải bằng 0
uptime                                   # load 1 phút so với 1 vCPU bền
```

Ghi lại: thời gian dựng PDF 1.000 thẻ (`issue_batch_ms`, `export_pdf_ms`), tỉ lệ 503 `EXPORT_BUSY` (`export_busy_503`) và
đỉnh RAM của api trong lúc xuất.

## 5. Sau khi đạt

Tăng dần `VUS` (seed lại với nhiều học sinh hơn) tới khi p95 vượt 500ms. Ghi con số trần đo được vào mục 4.12 của plan,
rồi **xoá VM tạm**.
