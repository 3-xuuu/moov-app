# stage-build

Bản build TurboWarp ("Sân khấu Khối") cho loại bài `BLOCK_STAGE`. Xem plan GĐ3 mục 4.10, "S0" và "S2".

Hiện chỉ có patch của S0 (chạy thử, 7/12):

- Nguồn: `scratch-gui` của TurboWarp, commit `b644dd6c1cf2806290dfede6d550cfd5bd0e0de5` (GPL-3.0).
- `patches/0001-s0-embed-and-csp.patch`: tắt kiểm tra "Invalid TurboWarp Embed" và bỏ script inline (CSP của `/stage/` không cho). Áp bằng `git apply` ở thư mục gốc `scratch-gui`.
- `patches/moov-splash.js`: chép vào `static/` của `scratch-gui` trước khi build; bản build phát nó ở gốc thư mục build, và `index.ejs` đã trỏ `moov-splash.js`.

`build.sh`, gỡ thương hiệu, `moov-bridge.js` và shim lưu trữ là việc của S2.
