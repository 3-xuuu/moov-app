# Giấy phép bộ hình và âm thanh của Moov

Mọi nhân vật, nền (SVG trong `art/src/`) và âm thanh (do `art/gen-sounds.mjs` tổng hợp) trong `tools/jr-build/art/` là **tác phẩm gốc của Moov**:

- © 2026 Moov. Giấy phép giống phần mã còn lại của kho `moov-app` (mã và tác phẩm do Moov làm ra; kho chưa có tệp giấy phép riêng, nên điều khoản là của kho khi có). Bộ hình được phát cho người dùng như một phần của sản phẩm Moov.
- Vẽ tay bằng SVG và viết tay bằng toán (không quét, không sao chép từ thư viện hình hay âm thanh của ScratchJr, Scratch hay bất kỳ nguồn nào khác; không dùng ảnh do AI tạo; không có tài sản chưa rõ giấy phép).
- Không dùng tên và hình Scratch Cat, Gobo, Pico, Nano, Tera, Giga (nhãn hiệu của MIT, xem `TRADEMARK` của ScratchJr).
- Âm thanh là sóng sin, sóng vuông, sóng răng cưa và nhiễu giả ngẫu nhiên có hạt giống cố định, nên chạy lại (qua `build-art.mjs`) với cùng phiên bản Node ra cùng kết quả. Giữa các phiên bản Node khác nhau, phép tính số thực có thể lệch vài bit nên không bảo đảm giống từng byte; mỗi lần dựng in sha256 của từng WAV để đối chiếu. Dù byte có lệch, âm thanh vẫn là tác phẩm gốc do chính mã này sinh ra, cùng giấy phép.

English summary: all characters, backgrounds and sounds under `tools/jr-build/art/` are original work of Moov, hand-written SVG and mathematically synthesised audio, licensed under the same terms as the rest of the `moov-app` source tree. No third-party, scraped, AI-generated or unknown-licence assets are included.
