# stage-build

Bản build TurboWarp ("Sân khấu Khối") cho loại bài `BLOCK_STAGE`. Xem plan GĐ3 mục 4.10, "S0" và "S2".

- Nguồn: `scratch-gui` của TurboWarp (GPL-3.0), commit ghim `b644dd6c1cf2806290dfede6d550cfd5bd0e0de5` (biến `SHA` ở `build.sh`).
- `patches/*.patch`: sửa file có sẵn của `scratch-gui` (áp bằng `git apply`). Gồm: tắt kiểm tra "Invalid TurboWarp Embed" và bỏ script inline (CSP của `/stage/` không cho); bỏ menu, thư viện, addon, đăng nhập, cloud, mạng; chỉ cho extension cục bộ `pen`, `music`, `text2speech`, `translate`, `makeymakey`, `tw` và `procedures_enable_return`; stub những chỗ gọi ra ngoài.
- `patches-vm/*.patch`: sửa file trong `node_modules/scratch-vm` (áp SAU `npm ci`, vì lần cài xoá thư mục này). Hiện có cầu nối AI (K9): `text2speech` và `translate` gửi `postMessage` lên cửa sổ cha thay vì gọi máy chủ TurboWarp/Scratch (iframe origin mờ, CSP `default-src 'none'`); thêm tiếng Việt (`vi-VN`) cho `text2speech`. Hợp đồng ở `web/src/features/activities/stage/stageAiBridge.ts`.
- `files/`: file thêm mới, chép nguyên vào cây `scratch-gui` trước khi build:
  - `src/playground/moov.jsx` (điểm vào), `moov-bridge.js` (giao thức `postMessage` với app: nạp, lưu, cờ xanh; xem đầu file), `moov-shim.js` (kho lưu trữ giả cho origin mờ: `localStorage` và IndexedDB ném lỗi trong iframe sandbox), `moov-svg-sandbox.js` (bản thay cho khung đo SVG của scratch-svg-renderer: khung con thừa hưởng sandbox nên `contentDocument` là null).
  - `static/moov-splash.js`.
- `sync-art.mjs`: chép bộ hình của Moov từ `tools/jr-build/art` (nguồn DUY NHẤT của 64 nhân vật và 32 nền, chung với Sân khấu Bé) sang `files/static/assets/<md5>.svg` và cập nhật `sprites.json`, `backdrops.json`, `costumes.json` (thư viện trang phục: chính hình của 64 nhân vật; thiếu tệp này thì bản build dùng danh sách 859 hình của Scratch, không hình nào có trong gói). Nó cũng ghi `files/src/lib/default-project/moov-cat.json`: nhân vật của dự án trống là chú mèo của Moov (`patches/0006`), thay cho "dango-cat" của TurboWarp; tên vẫn là `Sprite1` vì tiêu chí của bài tìm theo tên. Sửa hình nào thì chạy script này rồi mới `build.sh`; `--check` thoát 1 khi thư viện lệch nguồn. Dự án em đã lưu mang theo hình của nó trong `.sb3` nên giữ hình cũ.
- `build.sh`: kéo đúng commit ghim vào `work/` (không vào git), áp patch, chép `files/`, `npm ci --ignore-scripts`, webpack production, bỏ file không dùng (`.map`, trang thử nhúng, trang riêng tư, manifest), rồi ra `dist/`:
  - `stage-<phiên bản>.tar.gz`: bản build; `<phiên bản>` là 7 ký tự đầu của commit ghim cộng 8 ký tự băm của patch và `files/`, nên đổi patch là đổi URL.
  - `stage-<phiên bản>-source.tar.gz`: nguồn tương ứng (patch, file thêm, `build.sh`; README không vào gói để gói chỉ đổi khi phiên bản đổi), để đáp ứng GPL; hộp "Giấy phép và mã nguồn" của app (`StageLicense`) trỏ tới nó qua `source.url` của lock.
  - In sha256. `--write-lock` ghi phiên bản và sha256 vào `web/stage.lock.json`.

```bash
bash tools/stage-build/build.sh --write-lock    # ~3-4 phút, cần mạng (GitHub, npm)
cd web && node scripts/copy-stage.mjs            # giải nén vào public/stage/<phiên bản>/ (predev và prebuild tự chạy)
```

## Đưa lên prod

`web/stage.lock.json` là nguồn sự thật: `version`, `sha256` của gói và `url` (https) nơi tải. `copy-stage.mjs` kiểm sha256 TRƯỚC khi giải nén, nên dù lấy gói từ đâu (biến `STAGE_ARCHIVE`, `dist/` trên máy dựng, hay `url`) cũng chỉ ra đúng bản đã ghim. `web/Dockerfile` đặt `STAGE_REQUIRED=1`: thiếu gói là lỗi (image không bao giờ ra mà thiếu trình soạn, nên PHẢI điền `url` trước khi deploy); ở máy dev và CI chỉ cảnh báo và bài Sân khấu Khối chưa mở được trình soạn.

Việc của người triển khai, một lần mỗi phiên bản: chạy `build.sh --write-lock`, tải hai gói lên bucket công khai (`stage/<phiên bản>/...`), điền `url` (gói build) và `source.url`, `source.sha256` (gói nguồn) vào `stage.lock.json`, commit. Phát gzip hoặc brotli cho `/stage/` ở Caddy hay bucket (JS khoảng 36 MB chưa nén).
