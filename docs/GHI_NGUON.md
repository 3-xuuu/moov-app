# Ghi nguồn dữ liệu và mô hình bên thứ ba

Máy chấm phát âm (`pronun-svc`, do bên AI vận hành) được dựng từ các nguồn dưới đây. Âm thanh của `speechocean762` chỉ dùng để học hai mô hình nhỏ, không nằm trong sản phẩm (moov-ai-be#7, mục 5).

| Nguồn | Dùng để | Giấy phép |
|---|---|---|
| `speechocean762` (OpenSLR, Hugging Face) | Học mô hình quy điểm phát âm | CC BY 4.0 (OpenSLR), Apache-2.0 (Hugging Face) |
| `facebook/wav2vec2-lv-60-espeak-cv-ft` | Nghe ra âm vị | Apache-2.0 |
| CMUdict | Từ điển phát âm | Kiểu BSD |
