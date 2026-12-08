# jr-build

Bản port ScratchJr gốc ("Sân khấu Bé", loại bài `BLOCK_JR`). Xem plan GĐ3 mục 4.11 và `docs/MOOV_APP_NHOM_10_CHI_TIET.md`.

Mới có `spike/` (kết quả S0-Jr ngày 8/12), CHƯA có `build.sh` hay `patches/`:

- `spike/moov-jr-shim.js`: định nghĩa `window.AndroidInterface` trước bundle (DB, tệp, âm thanh, cookie trong bộ nhớ).
- `spike/moov-jr-loader.js`: bắt tay `postMessage` với trang cha rồi nạp `app.bundle.js`. Giao thức và lý do (không chạy trống, không lưu lúc pagehide, mã phiên `sid` do con tự sinh) ghi ở đầu file.
- `spike/parent.html`: trang cha mẫu giữ state và chỉ nhận ghi từ `sid` mới nhất.
- `spike/serve.py`: máy chủ tĩnh có CORS (`/jr/` thật phải trả `Access-Control-Allow-Origin`).
- `spike/assemble-site.sh`: dựng thư mục thử từ bản clone ScratchJr.
- `spike/run-script-check.cjs`: Playwright, có kiểm khẳng định, thoát khác 0 khi sai.

```bash
git clone https://github.com/scratchfoundation/scratchjr.git /tmp/scratchjr && cd /tmp/scratchjr && git checkout ff15b0f5
npm ci --ignore-scripts && NODE_OPTIONS=--openssl-legacy-provider npx webpack --mode=production --hide-modules
cd <moov-app> && bash tools/jr-build/spike/assemble-site.sh /tmp/scratchjr /tmp/jr-site
node tools/jr-build/spike/run-script-check.cjs /tmp/jr-site chromium   # hoặc webkit
```
