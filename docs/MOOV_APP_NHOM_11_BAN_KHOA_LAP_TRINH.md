# Nhóm 11 — Bán 3 khoá lập trình cho phụ huynh: gói, thanh toán, phòng thi, chứng chỉ, báo cáo

Trạng thái: **10/12 đã chốt 19 quyết định (mục 8)**, còn chờ bản PDF đủ. K0 (mockup) xong, chờ duyệt; xem mục "Tiến độ". Chưa có code. Chưa đưa vào `MOOV_APP_GIAI_DOAN_3_PLAN.md`: khi bắt đầu làm thì thêm mục 4.12 tóm tắt và trỏ về file này (giống Nhóm 10).

## 1. Context

Nguồn (nhận 10/12):

- `Đặc Tả Kỹ Thuật & Quy Trình Biên Soạn 3 Chương Trình Lập Trình Moov App.pdf` (KIDSTEAM / LAGROUP, 4 trang).
- Ba giáo trình gốc của KIDSTEAM: `Curriculum Scratch Jr V5.docx`, `Curriculum Scratch 3.0.docx`, `Curriculum App V6.docx`.

Đặc tả muốn bán thẳng cho phụ huynh (B2C) ba khoá:

| Khoá | Tuổi | Công cụ trong moov-app |
|---|---|---|
| Creative Coding with Scratch Jr / Lập trình tư duy sáng tạo | 5–8 | Sân khấu Bé (`BLOCK_JR`, Nhóm 10) |
| Game Design & Animation with Scratch 3.0 | 8–12 | Sân khấu Khối (`BLOCK_STAGE`, TurboWarp tự host) |
| Mobile App Development with MIT App Inventor | 11–15 | Xưởng App (`APP_BUILDER`, công cụ tự làm, không phải App Inventor thật) |

Mỗi khoá theo khung **20 + 2 + 1 + 1**: 20 bài dự án (4 chặng × 5 bài), 2 bài thi thử, 1 bài thi chứng chỉ, 1 dự án tốt nghiệp (portfolio).

Gói bán:

| Gói | Gồm | Giá niêm yết | Giá bán | Thời hạn |
|---|---|---|---|---|
| Đơn lẻ | 1 khoá (24 đơn vị), đổi ngôn ngữ học, AI Coding Buddy (tính Kim cương) | 999.000đ | 599.000đ | 6 tháng (đặc tả ghi 180 ngày) |
| Combo | Cả 3 khoá (60 dự án, 6 thi thử, 3 chứng chỉ, 3 portfolio), tặng quyền dự MoovPark Hackathon | 2.997.000đ | 1.650.000đ | 12 tháng (365 ngày) |

**PDF bị thiếu nội dung:** trang 1 dừng ở câu "…sang các ngôn ngữ khác:" của mục 2, trang 2 nhảy sang mục 4. Bảng của mục 2 và toàn bộ mục 3 không có trong file (lỗi khi xuất PDF). Plan này suy ra khung 20 + 2 + 1 + 1 từ mục 1 và mục 5. Cần xin bản đủ (mục 8, câu 1).

## 2. Đối chiếu đặc tả với code hiện có

Kiểm code `main` ngày 10/12 (migration tới V94).

| Yêu cầu | Đã có | Còn thiếu |
|---|---|---|
| Gói đơn lẻ 6 tháng, combo 12 tháng | Mã kích hoạt 1 khoá, hạn 1/3/6/9/12 tháng (V74). Gia hạn cộng dồn: `access_end = max(now, access_end) + tháng`. Mã chỉ do trung tâm tạo (tốn 1 credit). | Sản phẩm bán lẻ có giá. Mã combo mở nhiều khoá (`code_batches.course_id` chỉ là MỘT khoá). Nâng cấp lẻ lên combo có bù trừ. |
| Cổng thanh toán gửi mã kích hoạt | VNPAY (VN) và PayPal (nước khác) chỉ cho hai việc: trung tâm nạp credit, phụ huynh nạp Kim cương qua link "Xin bố mẹ". `topup_orders.kind` chỉ có `CENTER_CREDIT`, `STUDENT_AI`. | Toàn bộ luồng mua khoá: đơn, tự tạo mã khi IPN báo đã trả, gửi mã qua email, trang cảm ơn, hoàn tiền, hoá đơn. |
| Khung 20 + 2 + 1 + 1, phòng thi | Cây khoá: khoá > chặng (`course_modules`) > bài > hoạt động. Bài kiểu `EXAM`: hẹn giờ theo đồng hồ DB, nhiều phần, thang IELTS/TOEIC, chỉ lần đầu tính, được làm lại. Mẫu `course-templates/lap-trinh-5-14.json` có 5 chặng rỗng. Mỗi chặng có rương. | Không phân biệt thi thử với thi chứng chỉ. Không có điểm đạt, không có điều kiện mở bài thi, không có kiểm tra cuối chặng. Không bốc đề ngẫu nhiên từ ngân hàng câu. **Bài dự án không được vào đề thi:** `ActivityService.checkExamRules` chặn `CODE_GRID`, `CODE_TEXT`, `APP_BUILDER`, `BLOCK_STAGE`, `BLOCK_JR`. Khoá bản đồ chỉ là giao diện, server không chặn. |
| Chứng chỉ có ID, QR, trang xác thực công khai kèm dự án tốt nghiệp | Không có. Gần nhất chỉ là huy hiệu `COURSE_100`. Đã có sẵn thư viện `pdfbox` và `zxing` ở api, `qrcode` ở web. | Toàn bộ. |
| Parent Pulse: báo cáo sau mỗi chặng 5 bài hoặc sau thi thử, theo ngôn ngữ phụ huynh, kèm link chạy thử sản phẩm, qua Email/Zalo | Chế độ phụ huynh bằng PIN trên tài khoản của em (V45). Báo cáo TUẦN qua email (`WeeklyReportJob`), mặc định tắt, gửi tới email của tài khoản học sinh. | Email riêng của phụ huynh, báo cáo theo sự kiện (chặng, thi), ngôn ngữ phụ huynh, link chạy thử riêng tư. Zalo: đã bỏ ở V39, quy tắc "độc lập" không cho gọi `moovpark-backend`. |
| Dữ liệu song ngữ, master tiếng Anh, AI dịch | Có: `*_texts` (V83), em chọn ngôn ngữ học (V84), AI dịch thêm ngôn ngữ vào cùng khoá. | **AI dịch bỏ qua ba loại bài dự án** (`BLOCK_STAGE`, `BLOCK_JR`, `APP_BUILDER` không nằm trong `TRANSLATE_TYPES`): đề và lời giải thích của chính bài dự án sẽ giữ chữ gốc. AI sinh bài cũng không sinh `BLOCK_STAGE`, `BLOCK_JR`. Quy ước soạn tiếng Anh trước. Giọng đọc theo ngôn ngữ. |
| Đọc to hướng dẫn và câu thi thử cho bé 5–7 tuổi | Không có. `speechSynthesis` chỉ dùng ở bài SPEAKING (cứng `en-US`) và thành phần TextToSpeech của Xưởng App. | Toàn bộ. |
| AI Debug: tải `.sb3`, `.aia`, ảnh chụp khối lệnh | `CODE_DEBUG` chỉ cho `CODE_TEXT`, nhận chữ, chờ ai-service. Gợi ý dự án H1 (V93) gửi tóm tắt khối, mặc định tắt. | Tải file, đọc ảnh, gợi ý cho cả ba công cụ khối. |
| AI Coding Buddy (tính Kim cương) | Mọi lượt AI trừ Kim cương, có trần ngày và thời gian chờ. | Tính Kim cương theo mục 3.7 (19/12). |
| Scratch GUI đổi ngôn ngữ khối | TurboWarp tự host trong iframe. Chỉ cho extension `pen` và `music` (`Sb3Inspector`). Không menu, không mạng. | Extension `text2speech`, `translate` (bài B8, B10), `videoSensing` (B19; đã chốt đổi đề, không làm). Đổi ngôn ngữ khối theo ngôn ngữ học (cần kiểm bản vá). |
| Linh kiện App Inventor cho 20 bài | Xưởng App: Button, Label, Image, TextBox, Arrangement, Sound, Timer, ShakeSensor, Slider, CheckBox, Notifier, TextToSpeech, TinyDB, Canvas, ImageSprite, Ball, tối đa 5 màn, thủ tục, danh sách, số ngẫu nhiên. Cài app dạng PWA. | AccelerometerSensor (B13), OrientationSensor và Pedometer (B9), SpeechRecognizer và dịch (B8), BarcodeScanner và LocationSensor (B19). Không xuất được `.apk` (B2). |
| Dự án tốt nghiệp, portfolio | `app_publications` (link riêng cho app, cần PIN phụ huynh). Trưng bày chỉ trong trung tâm, giáo viên duyệt. | Kiểu dự án tốt nghiệp, người chấm, trang hiện dự án công khai. Link chơi Sân khấu Khối và Sân khấu Bé ngoài app. |
| Hackathon (quà của combo) | Đấu trường là thi đố nhanh. Trưng bày và remix chỉ trong trung tâm. | Toàn bộ. |
| Nội dung 60 bài | Sân khấu Bé, Sân khấu Khối, Xưởng App đã chạy. AI sinh bài cho Studio đã có. | 60 bài, 6 đề thi thử, 3 đề chứng chỉ, 3 đề tốt nghiệp, ngân hàng câu hỏi, bộ hình cho Sân khấu Bé (J0). Xem mục 3.9. |

Kết luận: phần học (công cụ, cây khoá, ngôn ngữ) có gần đủ. Phần **bán** (gói, thanh toán, mã tự động), phần **đánh giá** (phòng thi theo chặng, chứng chỉ) và phần **phụ huynh** (Parent Pulse) chưa có. Đó là ba khối việc chính của Nhóm 11.

## 3. Thiết kế đề xuất

### 3.1. Ai bán và học ở đâu (chốt 10/12)

- Trung tâm `kind = 'MOOV'` KHÔNG dùng được: nó là kho giáo trình, không có app học sinh (`GET /api/public/centers/current` trả 404 cho nó, theo AGENTS.md).
- **Chốt:** Moov mở **một trung tâm thường** (`kind = 'CENTER'`) của chính mình để bán lẻ ba khoá. Lý do: app học sinh, mã, enrollments, chế độ phụ huynh, phòng thi đều chạy sẵn cho trung tâm thường, không phải đổi luật "MOOV không có app". Tên app và slug: chờ sếp đặt (mục 8).
  - Trung tâm này miễn mức nạp tối thiểu (`min_topup_exempt`).
  - Mã của đơn mua lẻ ở trung tâm này không trừ credit (mục 3.3).
  - Ba khoá soạn thẳng trong trung tâm này, nên không đụng "ẩn Kho Moov" của 30/11.
- **Chốt:** tên khoá là tên Moov riêng (ví dụ "Sân khấu Bé", "Sân khấu Khối", "Xưởng App"). Chỉ nhắc "dựa trên ý tưởng Scratch" khi luật sư đồng ý. Đúng luật sẵn có: không hiện chữ "Scratch", "ScratchJr" ở nơi người dùng thấy.
- **Chốt:** trung tâm khác KHÔNG bán lại ba khoá này.
- **Chốt:** phần bán hàng làm **chung cho mọi trung tâm** ("cửa hàng khoá"). Trung tâm bán lẻ của Moov chỉ là một trung tâm dùng nó.

### 3.2. Sản phẩm, combo, nâng cấp, học thử (chốt 10/12)

Bảng mới (khoảng V95), module mới `shop` (sở hữu sản phẩm và đơn mua khoá; phụ thuộc `code`, `content`, `center`, `payment`, `notification`, `platform`):

- `course_products`: trung tâm, `sku`, loại `SINGLE` hay `COMBO`, tên và mô tả theo ngôn ngữ, giá niêm yết, giá bán, tiền tệ, thời hạn (tháng), quyền kèm gói (`ai_buddy_daily_cap`), trạng thái, thứ tự hiện.
- `course_product_items`: các khoá của một sản phẩm. Chỉ khoá của chính trung tâm đó.
- Trung tâm (OWNER) tự tạo sản phẩm và đặt giá ở khu quản trị. Ba gói của Moov: 3 gói lẻ 599.000đ (6 tháng) và 1 Combo 1.650.000đ (12 tháng), giá niêm yết 999.000đ và 2.997.000đ.

Mã combo:

- `code_batches` thêm `product_id`. Kích hoạt mã combo tạo đủ các dòng `enrollments` cùng `access_end`.
- Khoá nào em đang còn hạn thì cộng dồn theo luật gia hạn hiện có, không báo `COURSE_ALREADY_ACTIVE`.
- Sửa 25/12 (chủ dự án chốt): em đã có ĐỦ mọi khoá của gói (lẻ hay Combo) và đều còn hơn 7 ngày thì không mua được khi đang đăng nhập, và không kích hoạt được mã (409 `COURSE_ALREADY_OWNED`, mã giữ nguyên). Trong 7 ngày cuối thì gia hạn như cũ. Combo còn khoá em chưa có thì vẫn mua và kích hoạt được, khoá đang có được cộng dồn. Khoá đang HỌC THỬ không tính là đã có: mua và kích hoạt gói trả tiền được ngay (V166).

Thời hạn: **chốt theo tháng** (6 và 12), dùng đơn vị sẵn có của Code Engine. Không thêm đơn vị ngày.

Nâng cấp lẻ lên Combo (**chốt**):

- Giá nâng cấp = giá Combo − số tiền đã trả cho các gói lẻ mua qua cửa hàng của CÙNG trung tâm mà còn hạn. Không âm. Ví dụ: đã mua 1 khoá 599.000đ thì trả thêm 1.051.000đ.
- Sau nâng cấp, cả 3 khoá có hạn = ngày nâng cấp + 12 tháng. Khoá nào đang có hạn dài hơn thì giữ hạn đó.
- Mã do trung tâm phát tay (không qua cửa hàng) không được tính bù trừ.
- Nút "Nâng lên Combo" nằm trong chế độ phụ huynh và trong thư nhắc sắp hết hạn (`enrollment_expiry_reminders`).

Học thử (**chốt**: trung tâm tự bật):

- Mỗi khoá có công tắc học thử và số bài học thử. Ba khoá của Moov: 2 bài đầu và thử thách chặng 1.
- Em học thử không cần mã: thêm loại quyền học `TRIAL` (không hết hạn theo thời gian, chỉ mở các bài được thử). Server phải chặn bài ngoài phần thử, vì khoá bản đồ hiện chỉ là giao diện.
- Hết phần thử thì app hiện nút mua (mở trang mua cho phụ huynh, qua cổng phụ huynh).

Hoàn tiền (**chốt**: không hoàn tiền):

- Trang bán và điều khoản ghi rõ "không hoàn tiền". Học thử miễn phí là cách để phụ huynh xem trước. Cần luật sư xem câu chữ.
- Vẫn cần thao tác xử lý sự cố cho người bán: huỷ đơn chưa trả, ghi chú đơn trả hai lần hay trả sai số tiền. Hoàn tiền cho các ca đó người bán tự làm ngoài hệ thống.

AI Coding Buddy tính phí Kim cương theo mục 3.7 (cập nhật 19/12).

### 3.3. Thanh toán và mã kích hoạt tự động (chốt 10/12)

Hiện trạng: VNPAY và PayPal trong code là tài khoản CỦA MOOV, chỉ thu tiền về Moov (trung tâm mua credit, phụ huynh nạp Kim cương). Trung tâm chưa kết nối được cổng của họ.

Cách thanh toán theo người bán:

| Người bán | Trong nước | Quốc tế |
|---|---|---|
| Trung tâm bán lẻ của Moov | VNPAY của Moov (đã có, có QR ngân hàng); VietQR chuyển khoản vào tài khoản Moov | PayPal của Moov (đã có, USD) |
| Trung tâm khác | QR ngân hàng của trung tâm (VietQR); VNPAY riêng của trung tâm | PayPal riêng; Stripe riêng |

Tiền của trung tâm khác vào thẳng tài khoản của họ, không đi qua Moov. Ngày 30/11 sếp đã loại VietQR và Stripe khỏi phần nạp credit. Quyết định 10/12 mở lại hai cổng này, nhưng CHỈ cho việc bán khoá. Lúc làm phải sửa dòng "Stripe và VietQR không làm" trong AGENTS.md cho khớp.

VietQR (**chốt**: xác nhận tay trước, tự động sau):

- Bản đầu: trang thanh toán hiện QR (số tài khoản, số tiền, nội dung chuyển khoản = mã đơn ngắn). Người bán xem tài khoản rồi bấm "Đã nhận tiền" ở khu quản trị. Mã tự tạo và tự gửi. Đơn quá hạn (ví dụ 3 ngày) tự huỷ.
- Sau: nối dịch vụ đọc biến động số dư (SePay hoặc Casso, mỗi trung tâm tự đăng ký). Webhook có chữ ký, khớp mã đơn và số tiền thì tự xác nhận. Lệch số tiền thì để người bán xem tay.
- QR dựng theo chuẩn VietQR/NAPAS ở máy chủ, không gọi dịch vụ ngoài.

Cổng riêng của trung tâm (**chốt**: QR + VNPAY + PayPal/Stripe):

- Bảng `center_payment_accounts` (module `payment`): loại (`BANK_QR`, `VNPAY`, `PAYPAL`, `STRIPE`), trạng thái, thông tin công khai (ngân hàng, số tài khoản, tên chủ tài khoản; TmnCode; PayPal client id), khoá bí mật mã hoá.
- **Bảo mật (bắt buộc):**
  - Ai có HashSecret VNPAY thì giả được thông báo "đã trả tiền" của trung tâm đó. Ai có secret key Stripe thì thu và hoàn tiền được trên tài khoản Stripe của họ.
  - Khoá bí mật mã hoá AES-GCM như dữ liệu cá nhân (`PiiCipher`, AAD theo trung tâm và loại). Không bao giờ trả ra API, log hay `audit_log`. Màn quản trị chỉ hiện "đã đặt" và 4 ký tự cuối.
  - Stripe chỉ nhận restricted key (quyền tạo Checkout Session và đọc), webhook kiểm chữ ký bằng signing secret của trung tâm.
  - Chỉ OWNER đặt và đổi. Mỗi lần đổi ghi `audit_log`. Đổi khoá khi còn đơn đang chờ thì chặn (giống `PendingTopupGuard`).
  - IPN và webhook phải tìm đúng trung tâm từ đơn (mã đơn), rồi mới kiểm chữ ký bằng khoá của trung tâm đó. Không bao giờ thử lần lượt khoá của nhiều trung tâm.
- VNPAY riêng: VNPAY đòi đăng ký IPN URL và danh sách IP theo từng merchant. Mỗi trung tâm tự đăng ký IPN URL của Moov với VNPAY; trang hướng dẫn ghi rõ các bước.
- Trung tâm chưa kết nối cổng nào thì cửa hàng không bật được.

Luồng mua (chung cho mọi cổng):

1. Phụ huynh mở trang khoá của trung tâm (trên host của trung tâm), chọn gói, nhập email (bắt buộc), tên con (tuỳ chọn), tích đồng ý điều khoản và câu "không hoàn tiền". Có chặn bot: Turnstile hoặc hạn mức IP như Pass Code.
2. Api tạo đơn (`course_orders`, module `shop`): sản phẩm, giá chụp lúc tạo, cổng, email người mua (mã hoá), `upgrade_from` nếu là nâng cấp.
   - Đơn qua VNPAY và PayPal của MOOV vẫn đi chung `topup_orders` và đường IPN sẵn có (thêm `kind = 'COURSE'`), vì AGENTS.md ghi: bảng riêng làm `parseRef` trả "không có đơn" sau khi VNPAY đã thu tiền.
   - Đơn qua cổng riêng của trung tâm có đường IPN và webhook riêng, có mã trung tâm trong đường dẫn.
3. Trả tiền theo cổng đã chọn.
4. Xác nhận (IPN, webhook, hay người bán bấm tay) đi qua MỘT hàm `settle` của đơn mua khoá:
   - Khoá dòng đơn, kiểm số tiền bằng đúng giá đã chụp, đổi sang PAID.
   - Tạo mã. Một đơn chỉ ra một mã: khoá chống trùng là id đơn, IPN gửi lại không sinh mã thứ hai.
   - Trung tâm bán lẻ của Moov: mã không trừ credit. Trung tâm khác: mã trừ 1 credit như mọi mã (luật credit hiện hành, ghi `credit_ledger` với khoá `shop-order:<id>`). Trung tâm hết credit hay bị chặn phát mã thì cửa hàng tự tắt TRƯỚC khi nhận tiền, để không có đơn đã thu tiền mà không ra được mã.
   - Xếp thư `course-purchase` (`EmailOutbox.branded`): mã, nút "Kích hoạt ngay" (token một lần, có hạn), hướng dẫn cài app. Mã trong outbox mã hoá và được dọn như thư `activation-code`.
5. Trang cảm ơn hỏi trạng thái đơn. Khi đã trả thì hiện mã, chỉ cho đúng trình duyệt đã tạo đơn (token trong cookie).
6. Mua tặng được: mã chuyển tay được cho tới khi kích hoạt.

Quản trị:

- Người bán: danh sách đơn, lọc trạng thái, "Đã nhận tiền" cho đơn VietQR, gửi lại mã, huỷ đơn chưa trả, ghi chú sự cố. Trung tâm khác không thấy đơn của nhau (test A/B).
- Moov admin: xem đơn mọi trung tâm, đối soát VNPAY/PayPal của Moov (querydr đã có).
- Ô "Yêu cầu xuất hoá đơn" (tên, mã số thuế, email) lưu theo đơn. Ban đầu người bán xuất tay.

Ngoài code, trước khi bán thật:

- Khoá VNPAY live và tài khoản ngân hàng nhận VietQR của Moov. Luồng VNPAY chưa từng chạy với sandbox thật, theo AGENTS.md.
- Điều khoản bán hàng (không hoàn tiền), nghĩa vụ hoá đơn điện tử (kế toán xác nhận).
- Mua thật một đơn nhỏ trên prod bằng từng cổng.

### 3.4. Khung khoá và phòng thi (chốt 10/12)

Câu hỏi "mỗi chặng có phòng thi không, có thi giữa kỳ, cuối kỳ không": hiện chỉ có phòng thi chung (bài `EXAM`). Chưa có thi theo chặng, giữa kỳ hay cuối kỳ. Đã chốt mỗi khoá như sau (thử thách chặng và luật thi chứng chỉ đều theo đề xuất):

| Vị trí | Đơn vị | Phạm vi | Luật |
|---|---|---|---|
| Cuối chặng 1, 2, 3, 4 | **Thử thách chặng** (thêm so với đặc tả, không tính vào 24) | 5 bài của chặng | 8–10 câu, khoảng 10 phút. Không tính chứng chỉ. Làm lại thoải mái. Đạt thì mở rương chặng. Gửi Parent Pulse. |
| Sau chặng 2 | **Thi thử 1 (giữa kỳ)** | Chặng 1–2 | Đúng dạng đề chứng chỉ. Chấm ngay, có giải thích đáp án. Mỗi lần làm bốc đề mới. Gửi Parent Pulse. |
| Sau chặng 4 | **Thi thử 2 (tổng ôn)** | Chặng 1–4 | Như thi thử 1. |
| Cuối khoá | **Thi chứng chỉ (cuối kỳ)** | Cả khoá | Xem dưới. |
| Cuối khoá | **Dự án tốt nghiệp (+1)** | Đề mở | Xem dưới. |

Thi chứng chỉ:

- **Đổi 22/12 (chủ dự án):** đề chứng chỉ là bài CUỐI của khoá, mở khi em đã xong mọi bài học thường và đã nộp mọi đề khác (thử thách chặng, thi thử) ít nhất một lần; dự án tốt nghiệp làm song song. Trước đó là "16/20 bài và 1 thi thử". Server kiểm, trả 403 `EXAM_LOCKED` nếu chưa đủ. Xuất bản chặn 409 `CERT_NOT_LAST` khi sau đề chứng chỉ còn bài không phải dự án tốt nghiệp; mỗi khoá một đề chứng chỉ.
- Phần A, lý thuyết: 20–30 câu, 30 phút. Dạng câu: trắc nghiệm, đúng/sai, sắp xếp khối (ORDER), nối (MATCH), đoán kết quả chạy chương trình, tìm khối sai.
- Phần B, thực hành: một đề dự án nhỏ làm ngay trong phòng thi, 45 phút. Chấm tự động theo rubric (`facts`: khối bắt buộc, số nhân vật, sự kiện, số màn…).
- Điểm = 40% phần A + 60% phần B. Đạt từ 70. Xếp loại: Đạt 70–79, Giỏi 80–89, Xuất sắc từ 90.
- Tối đa 3 lần, mỗi lần cách nhau ít nhất 24 giờ. Tính **lần cao nhất**. Đây là luật riêng của thi chứng chỉ; các bài thi khác vẫn giữ "chỉ lần đầu tính".

Dự án tốt nghiệp:

- Đề mở theo chủ đề khoá, ví dụ "Câu chuyện cổ tích của em", "Chiến dịch bảo vệ đại dương", "Cẩm nang du lịch địa phương".
- Em nộp dự án kèm mô tả ngắn hoặc ghi âm giới thiệu.
- Rubric tự động chỉ kiểm điều kiện tối thiểu. **Giáo viên của trung tâm bán khoá** chấm theo 4 tiêu chí: ý tưởng, kỹ thuật, sáng tạo, trình bày. Ba khoá của Moov do giáo viên Moov chấm. AI có thể gợi ý điểm cho người chấm nhưng không tự quyết.
- Trả kết quả trong 3 ngày làm việc. Chưa đạt thì em sửa và nộp lại.
- **Chứng chỉ chỉ cấp khi thi chứng chỉ đạt VÀ dự án tốt nghiệp được duyệt.**
- **Đổi 22/12, đợt 2 (chủ dự án):**
  - Khoá không có dự án chỉ cấp khi chủ khoá chọn rõ "chỉ cần thi đạt" (trước đó thiếu dự án là tự bỏ điều kiện: khoá quên đánh dấu vẫn cấp bằng điểm thi).
  - Mỗi chứng chỉ có hai PDF riêng, một thuần tiếng Việt, một thuần tiếng Anh, cùng mã (trước đó một bản song ngữ).
  - Đã chốt, làm ở các bước sau: dự án mở khi xong 80% bài thường; giữ bản dự án lúc nộp; duyệt từ 14/20; chủ trung tâm duyệt yêu cầu trước khi cấp; thông báo và email cho cả hai phía.
  - Đã làm (V154): mở dự án ở 80% bài (làm tròn xuống, 24 bài là 19), thẻ nộp hai bước, phải đạt yêu cầu tối thiểu mới nộp, giữ bản đã nộp cho người chấm, duyệt từ 14/20. Hai mức này là `platform_settings`.
  - Đã làm (V155): phụ huynh không tự nhận nữa mà gửi yêu cầu; chủ trung tâm xem tên, khoá, số bài, điểm thi, dự án trên một thẻ rồi cấp hoặc trả lại kèm lý do. Chứng chỉ đã cấp trước đó giữ nguyên. Điều kiện "học xong bài thường" vẫn do cổng đề chứng chỉ giữ (chưa làm hết bài thì không vào thi được), thẻ duyệt hiện số bài để chủ trung tâm thấy.
  - Đã làm (V156): chuông và thư cho em, phụ huynh ở từng mốc; thư gộp 30 phút và số đỏ menu cho chủ, giáo viên.

Riêng Scratch Jr (5–8 tuổi):

- Câu hỏi bằng hình và icon, có đọc to (mục 3.6).
- Không đếm ngược gây áp lực, chỉ có giới hạn mềm. Phụ huynh được ngồi cùng.
- Phần thực hành cần máy tính bảng hoặc máy tính, vì Sân khấu Bé dưới 768 px chỉ chơi được. Màn vào phòng thi phải báo trước điều này.

Chống gian lận (vừa đủ cho trẻ em):

- Ngân hàng câu có ít nhất 3 lần số câu của mỗi đề. Bốc ngẫu nhiên theo chặng và độ khó, đảo đáp án.
- Giờ tính ở server (đã có).
- Ghi số lần rời tab. Chỉ ghi để người chấm xem, không phạt tự động.
- Phần B chỉ tính bản làm trong phòng thi.
- Dự án tốt nghiệp: so `facts` với dự án mẫu và với bài của em khác để báo nghi trùng cho người chấm.

Thay đổi kỹ thuật (khoảng V97–V98):

- `lessons.exam_role`: `NONE`, `CHECKPOINT`, `MOCK`, `CERT`, `CAPSTONE`.
- `exam_rules`: điểm đạt, số lần tối đa, giờ chờ, cách tính lần (đầu/cao nhất), luật mở (jsonb), trọng số phần.
- Ngân hàng câu: hoạt động có `pool_tag` (chặng, độ khó). Cấu hình đề có `draw: [{tag, count}]`. Lần thi lưu danh sách câu đã bốc.
- Cho bài dự án vào phần thực hành của đề `CERT`: nới `checkExamRules` cho đúng trường hợp này; lần nộp dự án gắn `exam_attempt_id` và khoá sau khi hết giờ.
- Kiểm điều kiện mở bài thi ở server.
- Màn chấm dự án tốt nghiệp cho giáo viên (TEACHER, trung tâm từ host), có hàng chờ và hạn 3 ngày làm việc.

### 3.5. Chứng chỉ và trang xác thực (chốt 10/12)

Bảng `certificates` (khoảng V99):

- `public_code`: dạng `MP-SJR-7K3Q-9XWD`, ngẫu nhiên, bỏ các ký tự dễ nhầm.
- Học sinh, trung tâm, khoá, phiên bản khoá, ngôn ngữ.
- `holder_name`: phụ huynh nhập và xác nhận trước khi cấp (chọn họ tên đủ hay tên + chữ đầu họ), sửa được một lần.
- Xếp loại, điểm, lần thi, dự án tốt nghiệp.
- `show_project`: phụ huynh chọn có hiện dự án hay không.
- Ngày cấp, thu hồi (lý do, người thu hồi).

Cấp:

- Tự động khi đủ điều kiện.
- Thông báo trong app, kèm email cho phụ huynh có PDF.

PDF:

- Song ngữ Anh–Việt, nhúng font có dấu, dựng bằng `pdfbox` + `zxing` đã có.
- QR trỏ `https://app.moovpark.com/verify/<code>`.
- Mẫu chứng chỉ phải qua mockup và Figma trước (quy trình UI hiện hành).

Trang xác thực công khai:

- `/verify` có ô nhập mã. `/verify/<code>` hiện tên, khoá, xếp loại, ngày cấp, trạng thái (hợp lệ hay đã thu hồi), song ngữ.
- Dự án tốt nghiệp hiện dạng chỉ chơi, chỉ khi phụ huynh đồng ý.
- Không hiện tuổi, trường, email, ảnh.
- Mặc định `noindex`. Có ảnh OG để chia sẻ Facebook và Zalo. Có hạn mức IP khi tra mã.
- Trang này luôn nằm ở `app.moovpark.com`, kể cả khi trung tâm có tên miền riêng.

Quản trị: trung tâm cấp chứng chỉ (OWNER) và Moov admin tìm, xem, thu hồi chứng chỉ. Mọi thao tác ghi log.

### 3.5b. Parent Pulse: báo cáo cho phụ huynh (chốt 10/12: chỉ email)

- Thu email phụ huynh lúc mua (đơn) hoặc trong chế độ phụ huynh (PIN), kèm ngôn ngữ phụ huynh và đồng ý nhận thư. Lưu mã hoá như email học sinh, bảng mới trong module `student` (khoảng V101).
- Gửi khi: em xong một chặng (đủ 5 bài và thử thách chặng), nộp thi thử, có kết quả thi chứng chỉ, được cấp chứng chỉ. Gộp tối đa 1 thư mỗi ngày mỗi em.
- Nội dung theo ngôn ngữ phụ huynh: số bài xong, điểm thử thách chặng, khối trọng tâm em đã dùng, điểm thi thử theo phần và gợi ý ôn, thời gian học, 1–2 dự án nổi bật.
- Link chạy thử sản phẩm: link riêng tư có token ký, hết hạn 30 ngày, chỉ chơi, `noindex`, cho cả ba loại dự án. Cần trang chỉ chơi cho Sân khấu Khối và Sân khấu Bé (hiện chưa có link chơi ngoài app).
- Báo cáo tuần sẵn có chuyển sang gửi email phụ huynh khi đã có.
- **Không làm Zalo** (sếp chốt 10/12).

### 3.6. Đọc to cho Scratch Jr

- Lúc xuất bản khoá, dựng sẵn audio cho từng bước hướng dẫn và từng câu hỏi, theo từng ngôn ngữ của khoá. Dùng TTS của ai-service (cần endpoint mới, mục 6). Lưu vào `media_assets`.
- Ưu điểm so với đọc trực tiếp: giọng đều, nghe được offline (service worker cache), không tốn AI mỗi lượt.
- Nút loa trên mỗi đoạn. Với khoá Scratch Jr thì tự đọc.
- Thiếu audio thì dùng `speechSynthesis` của máy.
- Người soạn có thể thu âm giọng thật thay cho TTS.

### 3.7. AI Coding Buddy và AI Debug

**Cập nhật 19/12/2026 (chủ dự án chốt):** bỏ 30 lượt AI miễn phí kèm khoá, áp dụng cả quyền học đã cấp.

- Gợi ý, tìm lỗi mã và hỏi Buddy đều trừ Kim cương theo giá cấu hình (tối thiểu 1 Kim cương). Giá mặc định lần lượt là 1, 2, 2.
- Dùng trần ngày chung `ai.daily_cap`, vẫn qua công tắc AI và quyền phụ huynh.
- Lượt lỗi hoàn Kim cương, gửi lại cùng mã yêu cầu chỉ tính tiền một lần.
- Trang bán và cấu hình sản phẩm không còn quyền AI miễn phí. Lịch sử đơn và quyền học cũ vẫn được giữ.

Thứ tự làm:

1. **"Hỏi Buddy" trong trình soạn** (Sân khấu Bé, Sân khấu Khối, Xưởng App), mở rộng từ H1. Gửi tóm tắt khối, rubric và câu hỏi của em. Không cần tải file, vì bài làm trong app đã có cấu trúc khối.
2. **Tải `.sb3` và `.aia`** cho dự án làm ngoài app:
   - `.sb3` dùng `Sb3Inspector` đã có.
   - `.aia` là file zip gồm `.scm` (thiết kế) và `.bky` (khối, XML); cần bộ đọc mới.
   - Chỉ gửi bản tóm tắt cấu trúc cho AI. Có trần dung lượng. Không giữ file lâu.
3. **Ảnh chụp màn hình** làm sau cùng:
   - Cần mô hình đọc ảnh, tốn hơn, nên đếm vào trần ngày.
   - Nhắc em không chụp mặt. Xoá ảnh ngay sau khi xử lý.

### 3.8. Công cụ còn thiếu cho 60 bài

Sân khấu Khối (Scratch 3.0):

- B8 "Phim hoạt hình song ngữ" cần extension `text2speech` và `translate`.
  - Bản gốc gọi máy chủ của Scratch, mà iframe của mình không cho ra mạng.
  - Cách làm: proxy qua api tới ai-service, có trần lượt và lọc chữ. Thêm hai extension vào danh sách trắng của `Sb3Inspector`.
  - Hoặc đổi đề B8 sang âm thanh thu sẵn.
- B19 "Game tương tác Camera": **chốt thay đề** bằng game điều khiển bàn phím. Không làm `videoSensing`.
- B17 "Flappy Bird": **chốt đổi tên**, ví dụ "Chú chim vượt ống".
- Đổi ngôn ngữ khối theo ngôn ngữ học của em (Anh, Việt, Nhật, Hàn, Trung như đặc tả): kiểm bản vá TurboWarp hiện tại.

Xưởng App (App Inventor):

- B2 "Đóng gói APK": **chốt đổi** thành "Cài app của em lên điện thoại" (PWA + QR, đã có V86). Không làm xuất `.apk`.
- **Chốt giữ** B8, B9, B19 (giọng nói, la bàn và đếm bước, QR và vị trí). Cảm biến và mic chạy trên máy em; phụ huynh bật bằng PIN trước khi bài dùng được.
- B9 "La bàn và đếm bước": thêm OrientationSensor và Pedometer (DeviceMotion/DeviceOrientation; iOS phải chạm để xin quyền).
- B13 "Mê cung nghiêng": thêm AccelerometerSensor.
- B8 "Phiên dịch giọng nói": thêm SpeechRecognizer (Web Speech API) và khối dịch qua ai-service.
  - Chrome và Android chạy tốt, iOS Safari hạn chế.
  - Giọng nói đi tới máy chủ của Google hoặc Apple, cần ghi trong chính sách riêng tư.
- B19 "Quét QR và định vị": thêm BarcodeScanner và LocationSensor.
  - `BarcodeDetector` chỉ có trên Chrome Android; iOS cần thư viện JS.
  - Vị trí chỉ dùng trên máy, không gửi về server.
- Trên máy tính, cảm biến hiện bảng giả lập: thanh trượt độ nghiêng, nút "lắc", toạ độ mẫu.
- Đặc tả muốn giữ thuật ngữ gốc (Component, Properties, Blocks) kèm giải thích tiếng Việt. Cần kiểm tên thành phần trong Xưởng App đang để tiếng Anh hay đã dịch.

Sân khấu Bé (Scratch Jr):

- Khối đủ, vì là bản port ScratchJr gốc.
- Bộ hình của Moov (J0) phải đủ cho 20 đề: xe buýt, thú rừng, phi hành gia, đáy biển, đèn giao thông, thú cưng, nhạc cụ, bốn mùa, bóng đá, rạp xiếc, nhân vật cổ tích…
- B6 "Ban nhạc thú cưng" dùng khối phát âm thanh thu: kiểm thu âm đã bật chưa (S0-Jr cho phép tắt thu âm ở bản đầu).

### 3.9. Nội dung: biên soạn 60 bài

Giáo trình gốc chỉ phủ một phần đặc tả:

| Chương trình | Có trong giáo trình | Khớp với bài của đặc tả | Viết mới |
|---|---|---|---|
| Scratch Jr | Làm quen; 4 bài tập (xe qua thành phố, đua thú, hoàng hôn, buổi tối); chương "Thẻ tạo nhạc" (6 bài) | B1, B2, B11. Chương nhạc bỏ vì ScratchJr không có thẻ nhạc; đặc tả đã thay bằng B6. | Khoảng 17 bài |
| Scratch 3.0 | Làm quen (8 bài giao diện); 7 thủ thuật; 9 bài xây thế giới; game đuổi bắt | B1 (thủ thuật chữ), một phần B2, B3, B5, B6, B11 (đuổi theo ngôi sao) | Khoảng 14 bài |
| App Inventor | Làm quen (10 bài); HelloCodi; Magic 8 Ball; MoleMash; 10 phụ lục (sprite, âm thanh, đồng hồ, giọng nói, cảm biến, ngẫu nhiên, đa màn, va chạm, kéo) | B1, B3, B6, B11; phụ lục giúp B7, B8, B12, B13, B14, B16 | Khoảng 12 bài |

Giáo trình gốc viết cho App Inventor và ScratchJr thật (ảnh chụp màn hình của công cụ gốc). Phải viết lại theo giao diện Sân khấu Bé và Xưởng App.

Mỗi bài gồm:

- Mục tiêu và khối trọng tâm.
- Câu chuyện mở đầu.
- Hướng dẫn từng bước: tiếng Anh là bản gốc, kèm tiếng Việt.
- Dự án khởi đầu và đáp án mẫu.
- Rubric tự chấm.
- 3–5 câu hỏi nhanh và một thử thách mở rộng.
- Ghi chú cho phụ huynh.
- Riêng Scratch Jr: audio đọc to.

Mỗi khoá cần thêm:

- Ngân hàng ít nhất 120 câu, gắn tag chặng và độ khó.
- 3–5 đề thực hành cho thi chứng chỉ.
- 1 đề dự án tốt nghiệp kèm rubric 4 tiêu chí.

Quy trình:

1. Nháp phần chữ (bài CONTENT hướng dẫn từng bước, câu hỏi nhanh, ngân hàng đề) bằng AI sinh bài trong Studio. AI không sinh bài `BLOCK_STAGE`, `BLOCK_JR`: bài dự án người soạn làm tay.
2. Người soạn sửa và làm dự án mẫu (Sân khấu Bé và Xưởng App soạn ngay trong Studio; Sân khấu Khối tải `.sb3`).
3. Kiểm rubric bằng cách nộp đáp án mẫu và một bài sai.
4. AI dịch sang ngôn ngữ khác.
5. Một em đúng tuổi làm thử.
6. Xuất bản.

Ước lượng thô: khoảng 1 ngày công mỗi bài, cộng 5 ngày công ngân hàng đề mỗi khoá, tức khoảng 75 ngày công cho cả ba khoá. Đội nội dung làm song song với code ngay từ đầu.

## 4. Đề xuất nâng cấp (ngoài đặc tả)

Đã chốt 10/12: học thử (mục 3.2). Sếp không chọn: trung tâm khác bán lại ba khoá. Các ý còn lại chưa làm, xếp theo tác động lên doanh số và giữ chân, cao trước:

1. **Bài xếp lớp 5 phút** ở trang bán: hỏi tuổi, cho làm vài câu, gợi ý khoá phù hợp. Không hoàn tiền thì càng cần giúp phụ huynh chọn đúng khoá.
2. **Lộ trình liên thông**: xong khoá bé thì có ưu đãi lên khoá kế tiếp. Thư nhắc sắp hết hạn gợi ý nâng lên Combo.
3. **Mua tặng và gói anh chị em**: mã chuyển tay được (đã có trong luồng mua); thêm giảm giá cho em thứ hai cùng email phụ huynh.
4. **Parent Pulse có "10 phút làm cùng con"**: mỗi báo cáo kèm một hoạt động nhỏ không cần biết lập trình.
5. **Buổi nhận xét dự án tốt nghiệp với giáo viên thật** (video 10–15 phút): dịch vụ bán thêm.
6. **Hackathon theo quý cho Combo** (quà của gói Combo trong đặc tả):
   - Đề theo chủ đề, nộp dự án (dùng `free_projects` và trưng bày có duyệt).
   - Có giám khảo, giải thưởng, chứng nhận tham gia (dùng chung máy cấp chứng chỉ).
7. **Chứng chỉ chia sẻ được**: ảnh OG đẹp, nút "Thêm vào LinkedIn" cho học sinh lớn. Sau này phát thêm huy hiệu số theo chuẩn Open Badges.
8. **Bảng số liệu bán hàng** cho trung tâm và Moov: đơn, tỷ lệ học thử sang mua, tỷ lệ kích hoạt, tỷ lệ học xong chặng 1, tỷ lệ đạt chứng chỉ.
9. **Tài khoản phụ huynh riêng quản nhiều con**: việc dài hạn. Hiện phụ huynh dùng PIN trên từng tài khoản con.

## 5. Lát triển khai

Cách làm giữ như các nhóm trước: api rồi UI. Màn chưa có frame thì làm mockup HTML, đẩy lên Figma, chờ duyệt. Xong mỗi lát: `/code-review`, sửa hết, kiểm lại, commit, không push. Hỏi trước khi deploy.

| Lát | Việc | Migration (dự kiến) | Phụ thuộc |
|---|---|---|---|
| K0 (xong) | Mockup các màn: trang khoá và mua, trang thanh toán QR, trang cảm ơn, quản trị sản phẩm, đơn và cổng thanh toán, phòng thi (thử thách chặng, thi thử, thi chứng chỉ), mẫu chứng chỉ PDF, trang xác thực, email Parent Pulse. Tạo trung tâm bán lẻ của Moov (slug `future-education-group`) | — | — |
| K1a, K1b (xong 10/12) | api cửa hàng (module `shop`): sản phẩm, mã combo, đơn, `settle` chung, tự tạo và gửi mã, credit theo luật hiện hành (miễn cho trung tâm của Moov), quản trị đơn; VNPAY và PayPal của Moov qua `topup_orders kind = 'COURSE'` | V95, V96 | K0 |
| K2 (xong 10/12) | VietQR xác nhận tay: QR VietQR dựng ở server, nút "Đã nhận tiền", đơn quá hạn tự huỷ; tài khoản ngân hàng của trung tâm | V97 | K1 |
| K3 (xong 10/12) | web cửa hàng: trang khoá và gói, chọn cổng, trang cảm ơn, kích hoạt bằng link; quản trị sản phẩm, đơn, tài khoản nhận tiền | — | K1, K2 |
| K4a, K4b (xong 10/12), K4c (api xong 10/12, web 17/12) | K4a: nâng cấp lẻ lên Combo (V98). K4b: học thử, sản phẩm `TRIAL` giá 0 trỏ tới khoá học thử, mã gửi ngay vào email (V99; KHÁC kế hoạch cũ "loại quyền học `TRIAL` chặn bài ở server": khoá học thử chỉ chứa bài được thử nên không cần chặn). K4c: quyền AI Buddy kèm gói (30 lượt mỗi ngày) xong ở api (V113), web chưa làm | V98, V99, V113 | K1 |
| K5a, K5b, K5c (xong 10/12) | K5a: `exam_role`, `exam_rules`, mở bài thi và luật lần thi ở server (V100). K5b: ngân hàng câu và bốc đề (V101). K5c: dự án tốt nghiệp, màn chấm của giáo viên (V102) và phần thực hành trong đề `CERT` (V106, V107). Web Studio (`ExamRulesPanel`) và danh sách đề của học sinh xong | V100, V101, V102+ | K0 |
| K6 (xong api và web 10/12) | Chứng chỉ: bảng, cấp khi phụ huynh xác nhận tên, PDF, trang `/verify`, thu hồi (V103) | V103 | K5 |
| K7 (K7a, K7b xong 10/12, test xanh) | Parent Pulse qua email (mục 3.5b), link chạy thử chỉ chơi cho ba loại dự án | V104, V105 | K1, K5 |
| K8 (xong api và web 10/12, chưa chạy với TTS thật) | Đọc to cho Scratch Jr: audio dựng SAU khi xuất bản (job nền, xuất bản không chờ), nút loa, tự đọc, cache offline | V111 | ai-service TTS (endpoint ĐỀ XUẤT ở mục 6; api dùng bản `fake`) |
| K9a, K9 (xong 10/12) | K9a: Xưởng App thêm cảm biến nghiêng, la bàn, đếm bước, vị trí, quét mã, nhận giọng nói, bảng giả lập, cổng phụ huynh bật cảm biến (V108). K9 phần B8: proxy TTS/dịch cho extension `text2speech`, `translate` của Sân khấu Khối và khối `Translator` của Xưởng App (V112; api, web và patch khung TurboWarp xong; gói mới `b644dd6-d0b52d8d` đã dựng, CHƯA tải lên bucket) | V108, V112 | Cần ai-service có TTS và dịch câu ngắn |
| K9b (xong 10/12) | AI dịch đề và lời giải thích của ba loại bài dự án (thêm `BLOCK_STAGE`, `BLOCK_JR`, `APP_BUILDER` vào `TRANSLATE_TYPES` với phạm vi chỉ hướng dẫn; dự án mẫu và rubric giữ nguyên). Cần trước khi mở bán bản tiếng Anh | — | ai-service `activities/translate` nhận ba loại này |
| K10 (xong api và web 10/12, chưa thử sandbox) | Cổng riêng của trung tâm: VNPAY, PayPal, Stripe (khoá mã hoá, IPN và webhook theo trung tâm, mục 3.3) | V109 | K1, K3 |
| K11 (xong 10/12) | VietQR tự động qua SePay hoặc Casso | V110 | K2 |
| K12 (api xong 10/12, web 17/12) | AI Buddy trong trình soạn, rồi tải `.sb3` và `.aia`; ảnh chụp để sau cùng. Api xong (V113), web xong 17/12 (ai-service đã có `code/buddy` từ 12/12, chưa thử thật) | — | thử thật với ai-service |
| K13 | Nội dung ba khoá (đội nội dung, chạy song song từ K0) | — | K5 cho đề thi, K9 cho bài cần công cụ mới |
| K14 | Hackathon | sau | sau khi đã bán |

### Tiến độ

Chỉ ghi việc đã xong và đã kiểm tra.

**19/12 (V132):** bỏ lượt AI miễn phí kèm gói, kể cả quyền học cũ. Gợi ý/Buddy/tìm lỗi mã tính phí theo cấu hình, dùng trần chung. API xanh 121 test liên quan; web lint, typecheck và build Webpack xanh. E2E cập nhật, chưa chạy vì stack dev chưa bật. Chưa deploy.

> **Tổng kết 11/12 (commit `3cf9554`, chưa push, chưa deploy):** K0–K11 và phần code của K8, K9a, K9, K9b đã xong; full api test 0 lỗi (30m30s), web `lint`/`typecheck`/`build` xanh. Các dòng "chưa commit" bên dưới là ghi tại lúc làm, nay đã commit. K4c/K12 mới xong api, chưa có web. Gói TurboWarp mới đã dựng nhưng CHƯA tải lên bucket.

### Còn lại

1. **Chặn deploy:** tải `stage-b644dd6-d0b52d8d.tar.gz` và `stage-b644dd6-d0b52d8d-source.tar.gz` lên `moov-app-public/stage/`, rồi kiểm sha256 qua URL trong `web/stage.lock.json`. Sau đó bật `min_topup_exempt` và `shop_credit_exempt` cho trung tâm `future-education-group` trên prod.
2. **ai-service:** endpoint TTS (K8), dịch câu ngắn (K9), `activities/translate` nhận `BLOCK_STAGE`/`BLOCK_JR`/`APP_BUILDER` (K9b), chấm phát âm và `code/debug` (nợ cũ). Chưa có thì K8/K9/K9b chỉ chạy bản `fake` hoặc công tắc TẮT. `code/buddy` (K12) ai-service ĐÃ có từ 12/12 (kiểm source `main` và bản deploy ngày 17/12: trả 401 khi gọi không khoá, 404 với đường dẫn lạ); hợp đồng khớp `HttpAiGateway.buddy` khi đọc code, chưa gọi thật.
3. **K12 với ai-service thật:** web "Hỏi Buddy" xong 17/12 (K4c web, `AiBuddyEntitlementIT`, test HTTP của `BuddyController` cũng xong); còn chạy thử một lượt với `code/buddy` thật (cần khoá service của ai-service), rồi bật `ai.buddy_enabled` ở môi trường thử.
4. **K10/K11:** thử sandbox/tài khoản thật VNPAY, PayPal, Stripe, SePay/Casso; PayPal chưa có webhook và job đối soát; bank feed chưa có phát lại sự kiện; quét thử VietQR bằng app ngân hàng thật.
5. **Kiểm tay:** iPhone/Android cho Sân khấu Bé (phòng thi), cảm biến, quét QR, audio; iPad Safari; chưa có e2e giao diện Buddy/Translator.
6. **Nội dung và pháp lý:** K13 (60 bài, ngân hàng đề, bộ hình, audio), K14 (hackathon); điều khoản bán hàng/hoàn tiền, chính sách riêng tư, hợp đồng giáo viên chấm dự án.
7. **Nợ đã biết:** tiến độ khoá với đề có luật bốc câu (`exam_draw`) chưa chốt; audio TTS của chữ bị sửa/xoá không dọn; K8 chưa có công tắc tự đọc theo phụ huynh; Moov admin chưa tìm/thu hồi được chứng chỉ mọi trung tâm; nút "Nâng lên Combo" trong email nhắc hết hạn chưa có.

**K0, 10/12: mockup xong. Sếp chốt 10/12: không đẩy lên Figma, mockup HTML là bản duyệt.** Slug trung tâm bán lẻ: `future-education-group` (sếp chốt 10/12).

- `docs/design/v6/40-cua-hang-khoa-hoc.html` (7 khung): V6-01 trang khoá và Combo, V6-02 chọn gói và trả tiền, V6-03 chuyển khoản VietQR, V6-04 cảm ơn và mã kích hoạt, V6-05 quản trị sản phẩm và học thử, V6-06 quản trị đơn mua, V6-07 quản trị tài khoản nhận tiền.
- `docs/design/v6/41-thi-va-chung-chi.html` (11 khung): V6-08 thử thách chặng, V6-09 sảnh thi chứng chỉ, V6-10 chưa mở phòng thi, V6-11 phần B thực hành, V6-12 kết quả thi và dự án tốt nghiệp, V6-13 quản trị chấm dự án tốt nghiệp, V6-14 mẫu chứng chỉ PDF, V6-15 trang xác thực, V6-16 và V6-16b xác thực hợp lệ và đã thu hồi (mobile), V6-17 email báo cáo phụ huynh.
- `docs/design/v6/shop.css` là phần CSS dùng chung của hai file. Dựng và chụp bằng `docs/design/tools/build.py` rồi `shot.mjs` như các bản v3 và v5.
- Màn thi thử (thi thử 1 và 2) dùng lại V6-09 đến V6-12 với đề thi thử, không vẽ riêng.
- Chưa vẽ: màn quản trị danh sách chứng chỉ (V6 mới) và trang chọn quyền AI trong gói; làm khi tới K6 và K4.
- Khác kit v3: trình soạn khối trong V6-11 là khung giả để mockup, không phải giao diện thật của TurboWarp.

Trung tâm bán lẻ đã tạo trên prod (sếp tự đăng ký 10/12): tên "Future Education", slug `future-education-group`, địa chỉ học sinh `future-education-group.app.moovpark.com` (không phải `future-education`: sếp đăng ký ra slug này). Mockup còn ghi tên cũ ở vài chỗ mẫu, không ảnh hưởng.

Còn lại của K0: Moov admin bật `min_topup_exempt` cho trung tâm này (màn Moov admin, mục miễn mức nạp tối thiểu) và `shop_credit_exempt` (xem K1a). Cần làm trên prod sau khi K1a lên prod.

**K1a, 10/12: api cửa hàng xong, đã commit `3cf9554`, chưa deploy.** Tách K1 làm hai: K1a (dưới đây) và K1b (VNPAY, PayPal của Moov qua `topup_orders kind = 'COURSE'`).

- V95: `course_products`, `course_product_items`, `course_orders`, `code_batch_extra_courses`, `code_batches.source_ref` và `created_by` cho phép trống, `centers.shop_credit_exempt`, năm setting `shop.*`.
- `code.CodeIssuing` (Public API mới): tạo lô một mã không qua nhân viên, một hay nhiều khoá, `creditCost` để cửa hàng hỏi trước khi nhận tiền. `ActivationService` cấp quyền học cho mọi khoá của mã nhiều khoá, cùng một hạn, luôn cộng dồn.
- Module `shop`: sản phẩm (OWNER), cửa hàng công khai (danh sách, tạo đơn, trạng thái đơn bằng token), đơn quản trị (danh sách, "Đã nhận tiền", huỷ, gửi lại mã). Cổng duy nhất lúc này là `BANK_QR` (xác nhận tay).
- `PATCH /api/moov-admin/centers/{id}/shop-credit-exempt` (Moov admin): mã tạo từ đơn mua ở trung tâm đó không trừ credit.
- Kiểm tra: `ShopIT` (16 ca), `CodeEngineIT`, `ActivationIT`, `CodeDeliveryIT`, `CodeExportIT`, `ModularityTests` xanh. Chạy toàn bộ api: xem dòng cuối mục này.
**K1b, 10/12: VNPAY và PayPal của Moov cho đơn mua khoá, xong ở api, đã commit `3cf9554`, chưa deploy.**

- V96: `topup_orders.kind = 'COURSE'` với `course_order_id` (mỗi đơn mua tối đa một đơn cổng), `credits = 0`, thêm setting `shop.resends_per_hour_per_order`. Dùng chung IPN, đối soát và capture PayPal của nạp credit; nhánh `COURSE` chốt đơn mua trong cùng transaction.
- Chỉ trung tâm có `shop_credit_exempt` (trung tâm bán lẻ của Moov) chọn được VNPAY, PayPal; trung tâm khác chỉ chuyển khoản tới K10. PayPal cần giá USD của sản phẩm.
- Đơn qua cổng không bấm tay "Đã nhận tiền" được. Tiền về thì đơn đã huỷ hay quá hạn vẫn phát mã. Không phát được mã thì IPN trả `99`, cổng gọi lại.
- Kiểm tra: `CoursePaymentIT` (7 ca) cùng `ShopIT`, `TopupSettlementIT`, `TopupIT`, `PaypalTopupIT`, `AiTopupIT`, các test mã, `ModularityTests`: 249 test, 0 lỗi.
- Còn lại cho web (K3): trang `/payments/course/<id>` ở trang Moov (VNPAY về đó; cần chuyển sang host trung tâm), trang cảm ơn `/shop/orders/<id>` ở host trung tâm. Chưa thử sandbox VNPAY và PayPal thật.

**K2, 10/12: chuyển khoản VietQR xong ở api, đã commit `3cf9554`, chưa deploy.**

- V97: `center_payment_accounts` (BANK_QR), chụp tài khoản nhận tiền vào đơn (`course_orders.transfer_*`), setting `payment.bank_account_changes_per_hour`.
- Chủ trung tâm đặt tài khoản ở `/api/admin/payment-accounts` (chọn ngân hàng từ danh sách VietQR đối chiếu với api.vietqr.io; số tài khoản công khai, nhật ký chỉ ghi 4 số cuối). Chưa đặt thì cửa hàng không nhận đơn chuyển khoản.
- Đơn chuyển khoản trả thông tin chuyển khoản và chuỗi QR VietQR dựng ở server (`VietQr`, CRC-16 kiểm bằng giá trị chuẩn `29B1`); nội dung chuyển khoản `MOOV` + mã đơn. `GET /api/public/shop/payment-methods` cho trang mua.
- Đơn quá hạn tự huỷ: vẫn tính lúc đọc (quy tắc 9), hiện EXPIRED, không hiện QR; người bán vẫn xác nhận được nếu tiền đã về.
- Kiểm tra: `BankAccountIT` (4 ca), `VietQrTest` (4 ca) cùng các test shop và thanh toán xanh.
- Chưa đối chiếu mã QR với ứng dụng ngân hàng thật: cần quét thử bằng một tài khoản thật trước khi bán.

**K3, 10/12: web cửa hàng xong, đã commit `3cf9554`, chưa deploy.**

- Phụ huynh: `/buy` (chọn gói, form, cách trả tiền) và `/buy/orders/<id>` (QR VietQR, chờ cổng, mã kích hoạt) ở host trung tâm; trang trung chuyển VNPAY `/payments/course/<id>` ở trang Moov. Quản trị: `/admin/shop` (đơn mua), `/products`, `/payments`. Chuỗi vi và en.
- Bỏ ra ngoài K3 (làm ở K4): nút "Học thử", nâng cấp lên Combo, thẻ độ tuổi và gạch đầu dòng quyền lợi trong mockup V6-01 (api chưa có trường).
- Kiểm tra: `course-shop.spec.ts` (đặt tài khoản, sản phẩm, đơn chuyển khoản, QR, xác nhận tay, thấy mã, trình duyệt khác không thấy mã; desktop và phone) xanh; `npm run lint`, `tsc`, `npm run build` sạch.
- Việc cần người: quét thử mã QR bằng app ngân hàng thật, thử VNPAY và PayPal sandbox, soát lại chữ trên trang (điều khoản, chính sách bảo mật chưa có trang riêng cho phụ huynh ở host trung tâm: chữ "Điều khoản" trong ô tích chưa là liên kết).

- Chưa làm trong K1a: tự hết hạn đơn không có job (tính lúc đọc), web (K3), học thử và nâng cấp Combo (K4).

**K9a, 10/12: cảm biến cho Xưởng App xong, đã commit `3cf9554`, chưa deploy.**

- api: sáu thành phần ẩn mới trong danh sách cho phép của `AppProjects` (giá trị đo chỉ-chạy, không lưu trong thiết kế); V108 `student_parent_settings.sensors_enabled` (mặc định tắt) và `GET /api/student/workshop/sensors`; `PUT /api/student/parent/settings` thêm trường bắt buộc `sensorsEnabled`.
- web: `sensors.ts` (bộ đếm bước, hướng máy, gia tốc), `SensorPanel.tsx` (nút bật cảm biến, bảng giả lập, hộp quét mã, hộp nói), công tắc ở cài đặt phụ huynh, chuỗi vi và en. Máy thật chỉ chạy khi phụ huynh đã bật và em bấm bật; bảng giả lập luôn dùng được.
- Kiểm tra: `AppProjectsTest`, `WorkshopIT`, `ParentFamilyIT`, `ModularityTests` xanh; `e2e/app-sensors.spec.ts` (14 ca), các e2e thuần của Xưởng App xanh; `npm run lint`, `tsc`, `npm run build` sạch.
- Quét mã bằng camera chạy cả iOS (jsQR, QR); chính sách riêng tư có mục mới về cảm biến, camera, mic, vị trí (bản nháp chờ luật sư). `AppRunView.sensors` cho app đã xuất bản theo công tắc phụ huynh hiện tại; trưng bày và link chạy thử luôn tắt cảm biến thật.
- Chưa làm: thử tay trên iPhone và Android thật (cả quyền chuyển động của iOS); e2e giao diện của bảng cảm biến.
- Lưu ý khi làm: đổi trường bắt buộc của cài đặt phụ huynh làm tab mở từ trước bản này nhận 400 khi lưu cài đặt, cho tới khi tải lại trang (cùng cách các cờ cũ xử lý).

**K10, 10/12: cổng riêng của trung tâm xong ở api và web, đã commit `3cf9554`, chưa deploy, CHƯA thử với sandbox thật của VNPAY, PayPal, Stripe.**

- V109: `center_payment_accounts` thêm loại `VNPAY`, `PAYPAL`, `STRIPE` (TmnCode, client id bản rõ; khoá bí mật mã hoá AES-GCM bằng `PiiCipher`, AAD theo trung tâm và loại), bảng `center_gateway_payments` (đơn cổng của cổng riêng), `course_orders.gateway_owner` (`MOOV` hay `CENTER`, chụp lúc tạo đơn), sáu setting `payment.center_*` và `payment.stripe_webhook_tolerance_seconds`. Cổng của Moov (K1b) giữ nguyên cho trung tâm bán lẻ của Moov; trung tâm khác dùng cổng của chính họ, tiền về thẳng tài khoản của họ.
- Khoá bí mật chỉ ghi: không bao giờ ra API (chỉ "đã đặt" và 4 ký tự cuối), log hay `audit_log`; chỉ OWNER đặt; mỗi lần đặt hay gỡ ghi `audit_log`; đổi hay gỡ khi còn đơn của cổng đó đang chờ (cộng thời gian ân hạn) bị chặn. Stripe chỉ nhận restricted key `rk_` (secret key `sk_` bị từ chối), đặt signing secret của webhook ở bước sau.
- IPN VNPAY (`/api/public/payments/centers/{c}/vnpay/ipn`), quay về PayPal (`.../paypal/return/{đơn cổng}`, capture phía server) và webhook Stripe (`/api/public/payments/stripe/webhook/{c}`, kiểm `Stripe-Signature` HMAC-SHA256 có dung sai thời gian) đều tìm đơn theo mã đơn, đối chiếu đơn thuộc đúng trung tâm trong đường dẫn rồi mới kiểm chữ ký bằng khoá của trung tâm đó. Sai chữ ký, đơn lạ, đơn của trung tâm khác ra cùng một phản hồi. Chốt đơn đi qua MỘT hàm (`CenterGatewaySettlement.settle` rồi `OrderService.markPaid`): số tiền phải bằng đúng số tiền đã chụp, thông báo lặp vẫn một mã.
- Chọn cách trả tiền: `OrderService` chỉ nhận cổng trung tâm đã kết nối đủ (Stripe cần cả hai khoá) và, với PayPal và Stripe, sản phẩm có giá USD; `payment-methods` liệt kê đúng các cổng đó. Khách quay về host trung tâm `/buy/orders/<id>`.
- Web: `/admin/shop/payments` thêm ba thẻ kết nối (ô khoá chỉ ghi, "đã đặt ••••1234", hướng dẫn từng cổng kèm IPN URL và Webhook URL, quyền của restricted key); `/buy` hiện thêm Stripe. Chuỗi vi và en.
- Kiểm tra: `CenterGatewayIT` (20 ca), `StripeSignatureTest` (5 ca), `ModularityTests` xanh; các test cũ chạm vùng này (`CoursePaymentIT`, `BankAccountIT`, `ShopIT`, `UpgradeIT`, `TrialIT`, `TopupIT`, `TopupSettlementIT`, `PaypalTopupIT`, `VnPayGatewayTest`, `SettingValidatorTest`, `OriginCheckFilterTest`) xanh; web `npm run lint` và `tsc` sạch; e2e `center-gateways.spec.ts` và `course-shop.spec.ts` xanh (desktop và phone). Chưa chạy toàn bộ api.
- Chưa làm và chưa kiểm: (1) chưa chạy với sandbox hay tài khoản thật của VNPAY, PayPal, Stripe: cổng ngoài được thay bằng bản giả trong test, nên các tên trường và chữ ký thật chỉ đúng theo tài liệu; (2) không có webhook PayPal và không có job đối soát cho cổng riêng (VNPAY và Stripe tự gọi lại; PayPal chỉ chốt khi khách quay về, chưa capture thì chưa mất tiền); (3) không kiểm khoá với cổng lúc lưu (khoá sai chỉ lộ ra ở đơn đầu tiên, nên cần mua thử một đơn nhỏ); (4) VNPAY riêng dùng chung địa chỉ trang thanh toán và danh sách IP IPN của cấu hình Moov (`moovapp.vnpay`): khoá sandbox của trung tâm không chạy khi Moov trỏ bản thật; (5) không có hoàn tiền; (6) trung tâm bán lẻ của Moov vẫn đặt được khoá riêng nhưng không dùng tới khi còn `shop_credit_exempt`.

**K11, 10/12: tự xác nhận chuyển khoản qua SePay và Casso xong, đã commit `3cf9554`, chưa deploy.**

- V110: `center_bank_feeds` (kết nối của trung tâm, khoá xác thực mã hoá), `bank_feed_events` (mỗi giao dịch xử lý một lần, kết quả khớp đơn), ba setting `payment.bank_feed_*`. `CourseOrderSettlement.findBankTransfer` cho `payment` tìm đơn chuyển khoản theo mã đơn mà không đọc bảng của `shop`.
- Webhook `POST /api/public/payments/bank-feed/{feedId}`; SePay xác thực bằng `Authorization: Apikey`, Casso bằng `secure-token` (chữ ký V2 của Casso không làm vì tài liệu không nêu thuật toán). Khớp mã đơn, tài khoản và số tiền thì chốt đơn qua đường sẵn có; lệch thì chỉ ghi sự kiện cho người bán xem tay.
- Web: thẻ "Tự xác nhận chuyển khoản" ở `/admin/shop/payments` (khoá chỉ ghi, nút tạo ngẫu nhiên, hướng dẫn, danh sách giao dịch lệch).
- Kiểm tra: `BankFeedIT` (10 ca), `BankFeedParserTest` (4 ca).
- Chưa làm: thử với SePay hay Casso thật; thông báo cho chủ trung tâm khi có giao dịch lệch; đối soát bù khi webhook mất (Casso nói giữ lại sự kiện tới 7 ngày để phát lại).

**K8, 10/12: đọc to cho Scratch Jr xong api và web, đã commit `3cf9554`, chưa deploy, CHƯA chạy với TTS thật.**

- V111: `media_assets.source` thêm `TTS` và `RECORDED`, job `TTS` trong `ai_studio_jobs` (không giữ chỗ "mỗi trung tâm một job", thay bằng mỗi khoá một job: xem AGENTS.md mục "Đọc to cho Scratch Jr"), chín setting `read_aloud.*`. Số migration là V111 (bảng trên ghi V103 là số dự kiến cũ).
- Xuất bản KHÔNG chờ audio: `CoursePublishService` phát sự kiện `CoursePublished` sau commit, module `ai` xếp job `TTS`, worker dựng từng đoạn chữ (ngoài transaction, làm tiếp được, không gọi TTS lần hai cho chữ đã có audio). LỆCH so với mục 3.6: snapshot bất biến nên KHÔNG chứa id audio; snapshot schema 16 chỉ có cờ `readAloud: true` (khoá có bài `BLOCK_JR`), audio tra lúc phát theo hash chữ thuần của đề (`media_assets.source = 'TTS'`, `source_ref = "<ngôn ngữ>:<hash>"`). Bản cũ không có cờ chạy y như trước.
- Cổng AI: `AiGateway.synthesizeSpeech` (`off` bỏ qua tính năng, `fake` WAV nhỏ tất định, `http` gọi endpoint ĐỀ XUẤT `POST /api/moov-app/tts`, hợp đồng ở mục 6). Audio lưu như media thường (loại nhận từ nội dung, trần byte, quota), thư viện media của giáo viên không hiện.
- Studio: dòng trạng thái dưới tên khoá (đang dựng x/y, đã sẵn sàng, còn thiếu, hết lượt trong ngày, TTS tắt) và nút "Dựng lại". Em: nút loa cạnh mỗi khối chữ của khoá Scratch Jr, tự đọc khi mở bài (chỉ sau cử chỉ, tôn trọng `prefers-reduced-motion`, nút "Tự đọc" bật tắt nhớ trên máy), không có audio thì `speechSynthesis`; service worker giữ `/api/public/read-aloud/` ở cache riêng để học offline (ngoại lệ có chủ ý của luật "không cache `/api/*`", không bao giờ `/api/student`).
- Chỗ cho giọng thật: `source = 'RECORDED'` cùng `source_ref` được ưu tiên hơn TTS lúc phát; CHƯA có giao diện thu âm và chưa có API ghi nó.
- Kiểm tra: `ReadAloudIT` (11 ca), `ReadAloudTextTest` (3), `HttpAiGatewayTest` (thêm 3 ca TTS), `SettingValidatorTest`, `ModularityTests`, `ProductionConfigGuardTest`, và các test cũ chạm vùng này (`ExamStudioIT`, `StudioTreeIT`, `CenterWorldIT`, `CourseLanguagesIT`, `ActivityIT`, `MediaIT`, `MediaSharedIT`, `LibraryIT`, `StudioIT`, `StudioCourseIT`, `AiIT`, `JrIT`, `LearningIT`, `ExamIT`, `ExamPracticalIT`, `StudentLanguageIT`; bốn test đầu đổi `schema` từ 15 thành 16). Web: `npm run typecheck`, `npm run lint` (phần đã sửa), `npm run build` xanh.
- Chưa làm và chưa kiểm: (1) ai-service CHƯA có endpoint TTS, api chưa gọi nó lần nào (chỉ máy chủ giả trong `HttpAiGatewayTest`); tên trường, mã lỗi, loại audio, độ dài và độ chậm của engine thật đều theo đề xuất ở mục 6; (2) chưa thử trên máy thật iPhone và Android (nút loa, `speechSynthesis`, tự đọc sau cử chỉ, phát từ blob) và chưa thử offline thật bằng service worker (chỉ chạy ở bản production; không có e2e mới); (3) chưa có công tắc "tự đọc" theo phụ huynh (chỉ công tắc nền tảng `read_aloud.autoplay_enabled` và nút của em, vì thêm cột vào `student_parent_settings` chạm vùng K9a đã commit `3cf9554`); (4) audio của chữ đã bị sửa hay xoá không bị dọn (file nhỏ, KHÔNG tính quota sau review K8, giáo viên không xoá tay được vì thư viện ẩn chúng); (5) chỉ đọc khối chữ của đề (`prompt`, `blocks` của CONTENT và PASSAGE), chưa đọc lựa chọn của trắc nghiệm hay câu con của bài đọc; (6) ngôn ngữ chỉ `vi` và `en` như schema khoá hiện tại; (7) `schema.d.ts` đã sinh lại sau K9/K9b/K12 (có `AiBuddyView`, `StageTranslationView`, `aiBuddyIncluded`); kiểu viết tay của Studio như `aiGenerate.ts` vẫn giữ; (8) khoá nhiều ngôn ngữ mà bài chưa dịch thì em thấy chữ gốc, chỉ nghe audio của chữ gốc nếu ngôn ngữ em chọn trùng ngôn ngữ gốc, còn không thì máy đọc, và giọng của máy theo ngôn ngữ em chọn chứ không theo ngôn ngữ thật của chữ chưa dịch (api chưa gắn ngôn ngữ thật cho từng khối).
- **Sau review K8 (10/12):** audio TTS KHÔNG tính vào quota của trung tâm (`media_assets.source = TTS` là dòng không đếm; `media_usage` giữ bất biến với các dòng còn lại) vì Moov trả tiền và thư viện của giáo viên không hiện file; job dựng theo PHẦN (`read_aloud.texts_per_run`, mặc định 10 chữ mỗi lượt) để không giữ worker hàng chục phút, có trần ký tự MỘT job (`read_aloud.max_chars_per_job`, cộng cả các lần thử lại); lỗi xác định của một chữ (audio sai loại, quá lớn, phản hồi hỏng) ghi vào `result.permanent` và không thử lại (không trả tiền TTS lại), khác lỗi tạm; bộ phát có bộ đếm giờ cho `speechSynthesis` (trình duyệt không bắn `onend`) và bộ nhớ blob có trần; service worker giữ audio trong cache riêng có trần số file VÀ tổng byte (`moov-read-aloud-v1`, 400 file / 40 MB). `ReadAloudIT` kiểm cả ca job chia phần và ca audio không đếm quota.

**K9b, 10/12: AI dịch bài dự án xong ở api và web, đã commit `3cf9554`, chưa deploy, chưa chạy với ai-service thật.**

- `StudioJobService.TRANSLATE_TYPES` thêm `BLOCK_STAGE`, `BLOCK_JR`, `APP_BUILDER` (web `aiGenerate.ts` có bản sao `TRANSLATE_TYPES` + `PROJECT_TYPES`). Ba loại dự án chỉ dịch PHẦN HƯỚNG DẪN: `content.ProjectTexts.projection` chỉ gửi `prompt` (khối chữ `TEXT`) và `explanation`; `overlay` ghép chữ AI trả vào BẢN GỐC theo từng khối (cùng số khối, cùng loại khối), bỏ mọi trường khác AI trả; dự án mẫu, rubric, id, media giữ nguyên. `CourseTextService` dùng cùng `ProjectTexts` khi giáo viên sửa bản dịch và khi bản gốc đổi (bản dịch bài dự án không bao giờ đổi đáp án hay rubric).
- Dịch khoá `LANGUAGE` vẫn chỉ lấy tên và `explanation`; với ba loại dự án thì `apply` đi đường `ProjectTexts` (không qua `alignIds` của thẻ từ). Web: màn dịch ghi thêm dòng "Bài dự án ... chỉ dịch đề bài và lời giải thích" (chuỗi `plan.projects`).
- Test: `ProjectTextsTest` (4 ca: chỉ gửi đề + lời giải thích, ghép chữ vào bản gốc, lệch khung thì giữ đề gốc, đúng ba loại), `StudioCourseIT` (dịch bài dự án chỉ-hướng-dẫn và dự án mẫu không đi qua AI), `FakeAiGateway` dịch được ba loại. Chưa chạy với ai-service thật: `activities/translate` phải nhận ba loại này (mục 6).

**K9 phần B8 và Translator, 10/12: proxy đọc to/dịch cho Sân khấu Khối và Xưởng App xong ở api, web và patch khung; gói TurboWarp mới đã dựng, CHƯA tải lên bucket; đã commit `3cf9554`, chưa deploy.**

- API (V112, `ai.stage_speech_enabled` / `ai.stage_translate_enabled` mặc định TẮT, `stage_ai.*`): `StageAiController` (`GET /api/student/stage/ai-status`, `POST /speech`, `POST /translate`), học sinh từ phiên, trung tâm từ host, hai lượt gọi qua `StudentDevices.requireActive`. `StageAiService` đi qua đúng các cổng của `AiPipeline` nhưng KHÔNG gọi `AiPipeline.run`: miễn Kim cương (Moov trả), không ghi `ai_requests`, không dùng `ai.cooldown_seconds` / `ai.daily_cap` chung với gợi ý; có bộ đếm RIÊNG theo IP, theo em mỗi phút và mỗi ngày (`stage_ai.ip_per_minute`, `per_minute`, `per_day`), lọc chữ trẻ em (`FreeTextPolicy`), trần `stage_ai.max_chars`, danh sách ngôn ngữ `stage_ai.languages`. Lỗi AI trả lại lượt đã giữ (trừ lượt IP).
- Web: `features/workshop/aiProxy.ts` gọi hai endpoint bằng cookie của em; `features/activities/stage/stageAiBridge.ts` là phía cửa sổ cha (kiểm `event.source`, giới hạn 2 lượt cùng lúc, từ chối tin sai dạng, trả `ArrayBuffer` chuyển quyền sở hữu); `stageHost.ts`/`Stage Player` truyền `proxyCalls` CHỈ khi có phiên của em (trưng bày, dự án tự do, link chạy thử không có). Xưởng App: thành phần ẩn `Translator` (`Result`, `Translate(chữ, ngôn ngữ)`, sự kiện `AfterTranslate`) trong `model.ts`/`interpreter.ts`, `RunnerView` nhận hàm `translate`, `AppBuilderPlayer`/`AppPreviewScreen` truyền `translateText` khi có phiên.
- Khung TurboWarp: `tools/stage-build/patches-vm/0001-moov-ai-bridge.patch` thay lời gọi máy chủ TurboWarp/Scratch của `text2speech` và `translate` bằng `postMessage` lên cửa sổ cha (`scratch-vm/src/util/moov-ai.js`), thêm giọng `vi-VN` cho `text2speech`; `patches/0001` mở danh sách extension cho `text2speech` và `translate`; `build.sh` áp `patches-vm` SAU `npm ci` và tính các patch này vào phiên bản. `Sb3Inspector.ALLOWED_EXTENSIONS` thêm hai extension (dự án dùng chúng vẫn lưu và chấm được).
- Test: `StageAiIT` (công tắc, khoá còn hạn, phụ huynh, lọc chữ, trần phút/ngày/IP tách khỏi gợi ý, hoàn lượt khi AI lỗi, không dữ liệu cá nhân, A/B), `Sb3InspectorTest`/`StageIT` (extension mới được nhận, extension lạ vẫn bị từ chối); e2e thuần `stage-ai-bridge.spec.ts`, `app-translator.spec.ts`.
- Gói TurboWarp mới: `b644dd6-d0b52d8d`, sha256 `d24244d56ddedaec12e7249ca79b34b2cf5b9b77c5428cf86332672b0cdba546`; gói nguồn sha256 `1ab5bd681064ba41f9e5ac5d45842d0b0c188c37556b54e3ab6ef1c8bf874d36`. `web/stage.lock.json` đã trỏ phiên bản này (URL bucket dự kiến); `node scripts/copy-stage.mjs` giải nén được từ `tools/stage-build/dist/`, và webpack của khung đã chạy xanh với patch `moov:ai`.
- Chưa làm và chưa kiểm: (1) CHƯA tải hai gói lên bucket `moov-app-public/stage/` (máy này không có `gsutil`/credentials GCS), nên `STAGE_REQUIRED=1` của Docker sẽ tải URL chưa có cho tới khi người triển khai tải lên; bản dev dùng `dist/` nên vẫn mở được; (2) ai-service CHƯA có TTS/dịch câu ngắn (mục 6), hai công tắc đang TẮT; (3) chưa thử trên máy thật; (4) chưa có e2e giao diện của khối Translator trong Xưởng App.

**K4c và K12, 10/12 (api) và 17/12 (web): quyền AI Buddy kèm gói và "Hỏi Buddy" xong ở api (commit `3cf9554`) và web, chưa deploy. Công tắc `ai.buddy_enabled` vẫn TẮT.**

- V113: `course_products`/`course_orders`/`code_batches`/`enrollments` thêm `ai_buddy_included`, `ai_buddy_daily_cap` (sản phẩm -> đơn -> lô mã -> quyền học; nhiều mã cùng khoá lấy trần lớn nhất; cờ chỉ có nghĩa khi quyền học còn hạn). Setting `ai.buddy_enabled` (TẮT), `ai.cost_buddy` (2), `ai.buddy_included_daily_cap` (30), `ai.buddy_question_max_chars` (300), `ai.buddy_upload_max_bytes`, `ai.buddy_uploads_per_hour`, `ai.buddy_image_*`. `ai_requests.feature` có `BUDDY`.
- `AiPipeline`: khoá kèm Buddy không trừ Kim cương cho gợi ý, tìm lỗi mã và Buddy; bước 5 dùng trần RIÊNG theo ngày (`ai-day-buddy`), các cổng công tắc/phụ huynh/IP/giờ nghỉ giữ nguyên. `AiStudentController.ai-status` trả `buddyEnabled`, `buddyIncluded`, `buddyDailyCap`, `buddyLeft`, `buddyCost`. `BuddyService`/`BuddyController`: hỏi về dự án ĐÃ LƯU (JSON), tải `.sb3`/`.aia` (chỉ tóm tắt cấu trúc, file chỉ nằm trong bộ nhớ), ảnh chụp (vẽ lại, bỏ metadata, tính nhiều lượt; mặc định TẮT); `AiaInspector` đọc `.aia`; `BuddyQuestions` lọc câu hỏi có liên hệ; `BuddyImages` chuẩn hoá ảnh; `HttpAiGateway.codeBuddy` gọi `POST /api/moov-app/code/buddy`.
- Test: `BuddyUnitTest` (lọc câu hỏi, ảnh chụp), `AiaInspectorTest` (đọc `.aia`). `AiBuddyEntitlementIT` (17/12: khoá thường trừ Kim cương và dính `ai.daily_cap`; khoá kèm gói miễn Kim cương, trần riêng của gói hay `ai.buddy_included_daily_cap`, lỗi AI trả lại lượt, gửi lặp cùng `requestId`, hết hạn, công tắc phụ huynh và nền tảng; HTTP của `BuddyController`: phiên, khoá và bài lạ, câu hỏi có liên hệ, file `.aia` hỏng, thiếu câu hỏi, ảnh chụp tắt). K4c web xong 17/12: ô "Kèm AI Buddy" và trần lượt mỗi ngày ở `/admin/shop/products` (`ProductsScreen`), dòng "Kèm AI Buddy: không giới hạn, dùng hợp lý (tối đa N lượt mỗi ngày)" ở trang `/buy` (`BuyScreen`), e2e trong `course-shop.spec.ts`. K12 web xong 17/12: nút "Hỏi Buddy" cạnh nút Gợi ý ở ba loại bài dự án (`features/activities/buddy/BuddyButton.tsx`, gắn ở `ActivityRunner`, KHÔNG có ở phòng thi vì phòng thi dùng `ActivityPlayer`), mở tờ hỏi đáp (hộp `<dialog>`): câu hỏi, các lượt đáp trong lần làm bài, dòng lượt còn lại hay Kim cương trừ; ô gửi file `.sb3` (Sân khấu Khối), `.aia` (Xưởng App) và ảnh chụp (chỉ khi `ai.buddy_image_enabled`; tính `buddyImageUses` lượt; Sân khấu Bé không nhận file). Trạng thái theo khoá: `useAiBuddyStatus` gọi `/api/student/ai/status?courseId=`. e2e `buddy.spec.ts` (5 test, desktop và phone: khoá thường, khoá kèm gói, ẩn khi tắt, gửi `.aia` hợp lệ, gửi ảnh PNG thật tính 3 lượt). `AiBuddyEntitlementIT` có thêm (15 test): `.aia` và `.sb3` hợp lệ chỉ tới AI dưới dạng tóm tắt cấu trúc (không số điện thoại, email, tên thành phần hay tên nhân vật, không lưu file), Sân khấu Bé từ chối file, ảnh chụp được vẽ lại, tính `ai.buddy_image_uses` lượt (trừ 6 Kim cương hay 3 lượt của gói), quá cỡ và không phải ảnh bị từ chối. `inspect.mjs --app` (17/12) chạy trên bản chụp tĩnh của tờ hỏi đáp (script không đăng nhập được): chỉ còn báo thiếu `h1` (trang bài học có `h1` sr-only, tờ là hộp thoại con dùng `h2` như tờ Gợi ý) và font chưa nạp (do bản chụp tĩnh). Chưa chạy với ai-service thật (endpoint `code/buddy` đã có, chưa có khoá service để thử): chỉ với cổng `fake`. Sau `/code-review` 17/12: trần `ai.buddy_question_max_chars` tối đa 300 (khớp ai-service); ảnh PNG vẽ lại quá 2 MB bị từ chối trước khi gọi AI; `+` trong query là dấu cách; mã `requestId` giữ khi mạng lỗi; học thử không kèm Buddy ở quản trị. LƯU Ý: đường `/buddy/upload` và `/buddy/image` đặt câu hỏi của em ở query string (để api đọc SAU các cổng): Caddy và api hiện KHÔNG bật access log; nếu sau này bật thì phải che query của hai đường này.

Thứ tự đề xuất để bán sớm:

1. K0, rồi K1 + K2 + K3 + K4, cùng lúc nội dung chặng 1–2 của cả ba khoá. Đủ để trung tâm của Moov mở bán (VNPAY, VietQR tay, PayPal) và cho học thử.
2. K5 + K6 + K7 phải xong **trước khi em đầu tiên học tới thi thử 1**. Nếu em học 2 bài mỗi tuần thì còn khoảng 5 tuần sau ngày mở bán.
3. K8 phải xong trước khi mở bán khoá cho bé 5–8 tuổi. K9 xong trước chặng 2 của hai khoá kia. K9b trước khi bán bản tiếng Anh.
4. K10 (cổng riêng của trung tâm khác), K11, K12 sau khi trung tâm của Moov đã bán ổn.

Số migration ở trên là dự kiến, lấy số kế tiếp lúc làm.

## 6. Phụ thuộc ai-service

- TTS nhiều ngôn ngữ: dựng audio cho hướng dẫn và câu hỏi (K8), extension `text2speech` (K9). **Hợp đồng đề xuất cho K8** (ai-service CHƯA có endpoint này; api đã viết theo hợp đồng và chạy với bản `fake`, chưa gọi ai-service thật lần nào):
  - `POST /api/moov-app/tts`, cùng khoá và header như các endpoint `/api/moov-app/*` khác (`X-Api-Key` và `x-ai-service-key`, `X-Request-Id` là uuid mờ của lượt).
  - Thân JSON `{"text": "...", "language": "vi", "voice": "tuỳ chọn", "speed": 0.9}`. `text` là chữ thuần một đoạn (api đã bỏ markdown và công thức, tối đa `read_aloud.max_chars_per_text` ký tự, trần cứng 1000). `language` là `vi` hoặc `en` (mã của khoá; về sau fr, ja, ko theo nhóm FR/JA/KO). `voice` bỏ trống là giọng mặc định (api hiện không gửi). `speed` là hệ số so với tốc độ thường, 0.5 đến 1.5 (api gửi 0.9: `read_aloud.speed_percent`, trẻ nhỏ đọc chậm hơn một chút). Api KHÔNG gửi gì khác: không id khoá, trung tâm hay học sinh.
  - Phản hồi 200: BYTE audio trong thân, `Content-Type: audio/wav`, `audio/mpeg` hoặc `audio/mp4`. Api không tin Content-Type này: loại thật nhận từ nội dung file (wav, mp3, m4a; ogg không nhận vì iOS không phát), tối đa 5 MiB (api chỉ đọc 6 MiB), nên engine nên trả file ngắn (đoạn tối đa 1000 ký tự, vài chục giây) mono, 22 kHz trở xuống.
  - Lỗi: 4xx, 5xx với thân `{"error": {"code": "LANGUAGE_NOT_SUPPORTED", "message": "..."}}` như các endpoint khác. Mã đề xuất: `INVALID_REQUEST` (400, chữ rỗng hay quá dài), `LANGUAGE_NOT_SUPPORTED` (400), `VOICE_NOT_FOUND` (400); 402 hết credit của tài khoản Moov (api coi là `NO_CREDIT`, dừng job, không thử lại), 401 hoặc 403 sai khoá (`NOT_CONFIGURED`, dừng job). Mã khác hay 5xx: api thử lại job tối đa 3 lần (chờ 2, 4 phút).
  - Thời gian: api chờ tối đa 30 giây mỗi lượt (kết nối 3 giây), chỉ gọi từ job nền, MỘT lượt mỗi đoạn chữ, tuần tự. Mỗi khoá Scratch Jr tối đa 300 đoạn và 30.000 ký tự mỗi lần xuất bản (setting); api không gọi lại cho chữ đã có audio, nên xuất bản lại khoá gần như không tốn thêm.
  - Chưa cần: dịch, lọc chữ trẻ em (chữ là đề bài do giáo viên của trung tâm soạn), nhiều giọng, SSML.
- Dịch câu ngắn cho extension `translate` và khối dịch của Xưởng App (K9). Có trần lượt và lọc chữ trẻ em.
- `activities/translate` nhận ba loại bài dự án, chỉ dịch hướng dẫn (K9b).
- Loại prompt Coding Buddy cho ba công cụ khối, nhận tóm tắt khối và rubric (K12, mở rộng H1).
- Đọc ảnh chụp khối lệnh (K12, sau cùng).
- Tuỳ chọn: lời nhận xét trong Parent Pulse theo ngôn ngữ phụ huynh (K7). Không có thì dùng mẫu cố định.
- `CODE_DEBUG` vẫn đang chờ endpoint (đã ghi ở plan GĐ3 mục 7).

## 7. Việc ngoài code

- Xin KIDSTEAM bản PDF đủ (mục 2 và mục 3 bị mất).
- Khoá VNPAY live của Moov, tài khoản ngân hàng nhận VietQR của Moov.
- Điều khoản bán hàng có câu "không hoàn tiền", hoá đơn điện tử, chính sách riêng tư cập nhật (mic, cảm biến, vị trí, email phụ huynh). Luật sư xem.
- Luật sư xem tên khoá: tên Moov riêng, có được nhắc "dựa trên ý tưởng Scratch" không.
- Đội nội dung: 60 bài (B2 App và B19 Scratch viết theo đề mới, B17 đổi tên), ngân hàng đề, bộ hình J0, audio.
- Giáo viên Moov chấm dự án tốt nghiệp của ba khoá, hạn 3 ngày làm việc.
- Trang hướng dẫn cho trung tâm: kết nối VNPAY (đăng ký IPN URL với VNPAY), PayPal, Stripe (tạo restricted key), SePay hoặc Casso.

## 8. Quyết định đã chốt (10/12)

| # | Câu hỏi | Chốt |
|---|---|---|
| 1 | Nơi học của học sinh mua lẻ | Trung tâm thường (`kind = CENTER`) của Moov, tên "Future Education", slug `future-education-group` (chốt 10/12) |
| 2 | Tên khoá | Tên Moov riêng; chỉ nhắc Scratch khi luật sư đồng ý |
| 3 | Luật thi chứng chỉ | 40% lý thuyết + 60% thực hành, đạt từ 70, tối đa 3 lần, cách 24 giờ, tính lần cao nhất, mở khi xong mọi bài học và nộp mọi đề khác (đổi 22/12) |
| 4 | Thanh toán | Trung tâm của Moov: VNPAY, VietQR, PayPal của Moov. Trung tâm khác: QR ngân hàng, VNPAY, PayPal, Stripe của chính họ |
| 5 | Phạm vi bán hàng | Cửa hàng khoá chung cho mọi trung tâm |
| 6 | Xác nhận VietQR | Tay trước, tự động (SePay hoặc Casso) sau |
| 7 | Bán quốc tế ở trung tâm của Moov | PayPal của Moov |
| 8 | Thời hạn | Theo tháng: 6 và 12 |
| 9 | Nâng cấp lên Combo | Giá Combo trừ số đã trả cho gói lẻ còn hạn; hạn 12 tháng từ ngày nâng cấp |
| 10 | Hoàn tiền | Không hoàn tiền |
| 11 | Học thử | Có, trung tâm tự bật theo khoá |
| 12 | Thử thách chặng | Có |
| 13 | Chấm dự án tốt nghiệp, điều kiện chứng chỉ | Giáo viên của trung tâm bán khoá, 3 ngày làm việc; chứng chỉ cần thi đạt VÀ dự án được duyệt |
| 14 | Trang xác thực | Phụ huynh chọn tên hiện và có hiện dự án không; không index |
| 15 | AI Coding Buddy | Tính Kim cương theo mục 3.7 (19/12) |
| 16 | Bài B2 App (APK) | Đổi thành cài app PWA |
| 17 | Bài cần camera, giọng nói, vị trí | Giữ App B8, B9, B19 (phụ huynh bật); thay Scratch B19 bằng game bàn phím |
| 18 | Kênh Parent Pulse | Chỉ email, không Zalo |
| 19 | Việc nhỏ | Đổi tên bài "Flappy Bird": có. Trung tâm khác bán lại ba khoá: không |

Còn mở: bản PDF đủ của KIDSTEAM (nếu mục 3 có luật thi hay chứng chỉ khác thì báo lại để chỉnh).

## 9. Kiểm tra

Api:

- `CourseProductIT`: giá, combo, sản phẩm tắt, trung tâm A không sửa được sản phẩm của B.
- `CoursePurchaseIT`: IPN tạo đúng một mã kể cả khi IPN gửi lại; xác nhận tay VietQR; email trong outbox; mua tặng; nâng cấp và bù trừ; credit trừ đúng 1 (miễn ở trung tâm của Moov); cửa hàng tắt khi hết credit; trung tâm A không thấy đơn của B.
- `CenterPaymentAccountIT`: khoá không bao giờ ra API hay log; IPN và webhook kiểm bằng khoá của đúng trung tâm của đơn; chặn đổi khoá khi còn đơn chờ.
- `TrialIT`: học thử không cần mã, bài ngoài phần thử bị chặn ở server.
- `ComboActivationIT`: tạo 3 enrollments; khoá đang còn hạn thì cộng dồn.
- `ExamGatingIT`: `EXAM_LOCKED`; bốc đề; giờ chờ giữa các lần; tính lần cao nhất; phần thực hành trong đề `CERT`.
- `CertificateIT`: cấp khi đủ hai điều kiện, mã duy nhất, thu hồi, trang xác thực không lộ dữ liệu riêng.
- `ParentPulseIT`: sự kiện, gộp thư, ngôn ngữ, token link hết hạn, không gửi khi phụ huynh chưa đồng ý.
- `AiBuddyEntitlementIT`: trừ Kim cương và dùng trần ngày chung kể cả khoá từng kèm gói (cập nhật 19/12).
- `ModularityTests`. `npm run gen:api` khi đổi DTO.

Web:

- `npm run lint`, `typecheck`.
- E2e mới: `purchase.spec.ts` (VNPAY giả), `exam-cert.spec.ts`, `verify.spec.ts`, `parent-pulse.spec.ts`.
- Mở rộng `app-builder.spec.ts` (cảm biến qua bảng giả lập).

Kiểm tay:

- Mua thật một đơn nhỏ trên prod.
- Mở PDF chứng chỉ trên điện thoại, quét QR.
- iPad Safari và Android cho Sân khấu Bé (phòng thi), cảm biến và quét QR của Xưởng App.

**K4a và K4b, 10/12: nâng cấp lên Combo và học thử, xong ở api và web, đã commit `3cf9554`, chưa deploy.** K4c (quyền AI Buddy kèm gói) xong ở api (V113) và web (17/12); xem mục "K4c và K12" bên dưới.

- V98: `course_orders.kind` (`NEW`, `UPGRADE`), `student_id`, `credit_minor`, `credited_order_ids`. Giá nâng cấp = giá Combo trừ số tiền đã trả cho các gói lẻ còn hạn của CHÍNH em đó, qua cửa hàng của CHÍNH trung tâm, không thấp hơn 5.000đ; mỗi gói lẻ chỉ trừ cho một đơn nâng cấp còn sống. Chỉ chuyển khoản hoặc VNPAY. Trả xong thì mã Combo được tạo và kích hoạt luôn cho em (`CodeIssuing.issueAndActivate`), mọi khoá có hạn tối thiểu 12 tháng kể từ hôm nay, khoá có hạn dài hơn thì giữ.
- V99: sản phẩm `TRIAL` (giá 0, một khoá), đơn `TRIAL`/`FREE`, mỗi email một lần cho mỗi sản phẩm, setting `shop.trials_per_day_per_ip`. KHÁC kế hoạch ở mục 3.2: không làm loại quyền học `TRIAL` chặn bài ở server. Trung tâm soạn một khoá học thử chỉ có vài bài đầu và bán nó như sản phẩm giá 0; không có bài nào ngoài phần thử để chặn, nên không thêm cổng kiểm tra vào hơn mười chỗ phục vụ bài học. Đánh đổi: khoá học thử là khoá riêng (tiến độ học thử không chuyển sang khoá đầy đủ) và trung tâm phải soạn thêm một khoá.
- Web: thẻ "Nâng lên Combo" trong chế độ phụ huynh (`ParentUpgrade`), phần "Học thử miễn phí" ở `/buy`, trang đơn "Mã học thử đã sẵn sàng" và "Đã nâng cấp", loại sản phẩm "Học thử" ở quản trị.
- Kiểm tra: `UpgradeIT` (4 ca), `TrialIT` (4 ca), `ShopIT`, `CoursePaymentIT`, `BankAccountIT`, `SettingsAndAuditIT`, `ModularityTests` xanh; `tsc`, `npm run lint` sạch; e2e `course-shop.spec.ts` xanh trên desktop và phone (4 ca, gồm học thử). Chưa có e2e cho thẻ nâng cấp ở chế độ phụ huynh (cần mở khoá PIN); api đã được `UpgradeIT` kiểm. Toàn bộ test api sau K4 chạy ở bước kế tiếp.
- Nợ còn lại: nút "Nâng lên Combo" trong email nhắc hết hạn; nút mua hiện khi hết bài học thử; thanh toán Combo cho trung tâm không miễn credit trừ credit của cả ba khoá.

**K5a và K5b, 10/12: luật phòng thi và bốc đề, xong ở api và web, đã commit `3cf9554`, chưa deploy.** Số migration của K5, K6, K7 ở bảng trên đã dời vì V99 dùng cho học thử.

- V100: `lessons.exam_role` (`CHECKPOINT`, `MOCK`, `CERT`) và `lessons.exam_rules` ({điểm đạt, số lần tối đa, giờ chờ, số bài phải xong, có cần thi thử}), setting `exam.cert_pass_score` (70), `exam.cert_max_attempts` (3), `exam.cert_wait_hours` (24), `exam.cert_min_lessons_done` (16). Đề `CERT` chưa có luật thì lấy mặc định từ các setting này lúc lưu. Vai trò và luật đi vào bản xuất bản (snapshot schema 15), nên một lần thi giữ đúng luật lúc nó bắt đầu.
- Server chặn lần thi MỚI (`ExamService.gate`): hết lượt 409 `EXAM_ATTEMPTS_EXHAUSTED`; chưa tới giờ thi lại 409 `EXAM_WAIT`; chưa đủ bài đã xong (chỉ tính bài học thường, không tính đề thi) hay chưa làm thi thử 403 `EXAM_LOCKED`. Lần thi đang làm dở vẫn mở lại được. Khoá không có đề `MOCK` nào thì điều kiện "đã làm thi thử" bỏ qua. `GET /api/student/exams` trả thêm `rules` mỗi đề: vai trò, điểm đạt, số lần đã dùng, điểm phần trăm cao nhất, đã đạt chưa, lý do bị khoá.
- 22/12 (V149): đề vai trò `CERT` không còn dùng `minLessonsDone`, `requiresMock` (xoá setting `exam.cert_min_lessons_done`); `ExamService.certGate` đòi xong mọi bài học thường trừ dự án tốt nghiệp và nộp mọi đề khác. Màn "AI tạo đề thi" có ô "Đề thi chứng chỉ": đề đặt cuối chương cuối, lấy chữ của mọi chương, luật mặc định; AI chỉ soạn câu lý thuyết, phần thực hành giáo viên thêm tay.
- Khác kế hoạch ở mục 3.4: không có trường "cách tính lần (đầu hay cao nhất)". Thi chứng chỉ luôn tính lần cao nhất (K6 dùng `bestPercent`); đề khác không giới hạn và không đổi cách tính XP.
- V101: bốc đề. Thẻ nhóm của từng bài tập và luật "lấy n câu từ nhóm này" nằm ở cấu hình đề (`lessons.exam_draw`), KHÔNG gắn vào bài tập (khác kế hoạch ở mục 3.4: ghi `pool_tag` trên hoạt động): tránh sửa hơn mười chỗ của bài tập. Bài không gắn thẻ luôn có mặt; thẻ không có luật thì lấy hết. Mỗi lần thi bốc ngẫu nhiên MỘT lần lúc bắt đầu (`SecureRandom`) và lưu `exam_attempts.activity_ids`: mở lại, lưu nháp (bài chưa bốc là 404 `ACTIVITY_NOT_FOUND`) và chấm đều theo danh sách này. Xuất bản bị từ chối (409 `EXAM_CONFIG_MISMATCH`) khi nhóm không đủ câu cho luật bốc. Chưa làm: đảo thứ tự đáp án, bốc theo độ khó riêng, khuyến nghị "ngân hàng gấp 3 lần số câu" (chỉ là lời khuyên cho giáo viên, UI nên nhắc).
- Kiểm tra: `ExamRulesIT` (5 ca), `ExamDrawIT` (3 ca), `ExamIT`, `ExamIeltsIT`, `SettingsAndAuditIT`, `ModularityTests` xanh.
- Web: `ExamRulesPanel` ở màn soạn đề (vai trò, luật thi, thẻ nhóm từng câu, số câu bốc mỗi nhóm; lưu bằng chính endpoint `exam-config`). `ExamConfigPanel` (giờ, thang điểm) gửi kèm vai trò, luật, bốc đang lưu vì api ghi đè cả cấu hình; nếu không thì lưu bảng giờ làm mất chúng. Danh sách đề của học sinh hiện vai trò, điểm đạt, số lần đã thi, điểm cao nhất, đã đạt, và lý do bị khoá thay nút Làm bài. e2e `exam-rules-studio.spec.ts`. Chưa có frame Figma cho `ExamRulesPanel` (dựng theo panel hiện có); chưa làm e2e cho thẻ khoá ở danh sách đề của học sinh (api đã có `ExamRulesIT`).
- Còn lại của K5: K5c (phần thực hành trong đề `CERT`, dự án tốt nghiệp, màn chấm của giáo viên).

**K5c (dự án tốt nghiệp), 10/12: xong ở api và web, đã commit `3cf9554`, chưa deploy. Phần B thực hành xem mục "K5c phần B" bên dưới (đã xong).**

- V102: `lessons.capstone` (tối đa một bài mỗi khoá, không áp cho đề thi; xuất bản kiểm có bài dự án, 409 `CAPSTONE_INVALID`), bảng `capstone_submissions` (mỗi em mỗi khoá một dòng), setting `capstone.working_days` (3), `capstone.submits_per_hour` (10). Snapshot schema 15 có `capstone: true` ở bài học.
- Api: `PUT /api/admin/courses/{c}/lessons/{l}/capstone` (TEACHER); học sinh `GET` và `POST /api/student/courses/{c}/capstone` (nộp nằm ở module `workshop` vì nó giữ dự án; cần còn hạn và đã lưu dự án); giáo viên `GET` và `PUT /api/admin/reports/capstones`. Chấm bốn tiêu chí 1 đến 5, duyệt hoặc trả về (bắt buộc nhận xét). Hạn là 3 ngày làm việc (bỏ thứ bảy, chủ nhật; chưa tính ngày lễ; múi giờ Việt Nam). `learning.Capstones.approved(...)` là điều kiện cấp chứng chỉ ở K6.
- Quyết định: dự án đi kèm bài nộp là bản em đang lưu kèm version lúc nộp (không chụp lại); KHÔNG bắt rubric tự động tối thiểu trước khi nộp (kế hoạch 3.4 có ghi), chỉ cần đã lưu dự án.
- Web: `CapstoneToggle` (Studio, trình soạn bài học), màn `/admin/capstones` (mục menu "Dự án tốt nghiệp"), `CapstoneCard` trong bảng khoá học của học sinh.
- Kiểm tra: `CapstoneIT` (4 ca), các test snapshot (đổi `schema` 14 thành 15), `SettingsAndAuditIT`, `ModularityTests` xanh; `tsc`, lint sạch. Chưa có e2e cho dự án tốt nghiệp.
- Code review K5 (10/12): đã sửa nhóm đủ-điều-kiện-mở của đề chứng chỉ (`min(minLessonsDone, số bài học thường có bài tập)`, tránh khoá vĩnh viễn khoá ngắn), bài nộp đang chờ chấm cập nhật cả bài dự án theo bản xuất bản mới, thẻ nhóm mồ côi ở `ExamRulesPanel`, lần nộp đầu song song (409 `CAPSTONE_BUSY`), đề khoá vẫn có link xem kết quả.
- **Chưa xử lý, cần chốt:** tiến độ khoá với đề có luật bốc. `LearningService.summary`, `ParentReports` và `HomeService` đếm mọi bài tập của đề, nhưng mỗi lần thi chỉ có bài đã bốc được trả lời, nên thanh tiến độ và bản đồ khoá không bao giờ đủ 100% nếu có đề bốc câu. Đề xuất: với bài học đề có luật bốc, số bài tập tính = bài không thẻ + tổng số câu bốc từ mỗi nhóm; bài học xong khi số bài đã làm đạt con số đó.

**K6, 10/12: chứng chỉ xong ở api và web, đã commit `3cf9554`, chưa deploy.**

- V103: bảng `certificates` (mỗi em mỗi khoá một dòng, kể cả đã thu hồi; tên khoá chụp lúc cấp), setting `certificate.good_from` (80), `certificate.excellent_from` (90), `certificate.verifies_per_minute` (30), `certificate.issues_per_hour` (10). Mã công khai `MP-XXXX-XXXX-XXXX` (bảng chữ cái bỏ I, L, O, 0, 1), khác ví dụ `MP-SJR-...` ở mục 3.5 (không mã khoá trong mã).
- Module mới `certificate`. Đủ điều kiện = đề chứng chỉ có điểm cao nhất từ điểm đạt của đề (`learning.CertificateEvidence`) VÀ dự án tốt nghiệp được duyệt (`learning.Capstones`, bỏ qua nếu khoá không có dự án tốt nghiệp). Xếp loại theo điểm cao nhất: Đạt từ điểm đạt, Giỏi từ 80, Xuất sắc từ 90.
- **Khác kế hoạch ở mục 3.5:** không "tự động cấp". Chứng chỉ cần tên người nhận do phụ huynh nhập, nên cấp lúc phụ huynh xác nhận ở chế độ phụ huynh (`POST /api/student/parent/certificates/{courseId}`; server kiểm điều kiện, không tin client). Không có email kèm PDF (hàng đợi email chưa có đính kèm); phụ huynh tải PDF trong chế độ phụ huynh. **Đổi 22/12 (V155):** phụ huynh chỉ gửi yêu cầu; chủ trung tâm duyệt thì mới cấp.
- Phụ huynh: xem điều kiện còn thiếu, nhận chứng chỉ, tải PDF, sửa tên MỘT lần (409 `CERTIFICATE_NAME_LOCKED` sau đó), bật tắt hiện dự án. Công khai: `GET /api/public/certificates/{code}` không đăng nhập, hạn mức IP, `X-Robots-Tag: noindex`; trả tên, khoá, xếp loại, đơn vị cấp, ngày cấp, trạng thái (VALID, REVOKED) và `showProject`; KHÔNG có điểm, tuổi, trường, email, ảnh. Chủ trung tâm (OWNER): `GET /api/admin/certificates`, `POST .../{id}/revoke` kèm lý do; thu hồi xong PDF không tải được và không cấp lại tự động. Chưa làm: Moov admin tìm và thu hồi chứng chỉ mọi trung tâm.
- PDF A4 ngang song ngữ (Be Vietnam Pro nhúng, QR vector tới `app.moovpark.com/verify/<mã>`), dựng theo mockup v6, kiểm bằng mắt trên ảnh chụp trang. Chữ lạ (emoji, CJK) thành `?`, tên dài tự thu nhỏ.
- Web: thẻ "Chứng chỉ" trong chế độ phụ huynh (`ParentCertificates`), `/verify` và `/verify/<mã>` ở trang Moov (song ngữ, noindex, chưa hiện dự án vì trang chơi dự án là K7), màn `/admin/certificates` cho chủ trung tâm (mục menu "Chứng chỉ"). Chưa có frame Figma cho màn quản trị.
- Kiểm tra: `CertificateIT` (3 ca: điều kiện, cấp, PDF, sửa tên một lần, trang xác thực, thu hồi, A/B, trung tâm khác), `CertificatePdfTest`, `ModularityTests`, `SettingsAndAuditIT` xanh; `tsc`, lint sạch; e2e `verify.spec.ts` xanh. Chưa có e2e cho thẻ chứng chỉ ở chế độ phụ huynh.

**K7a và K7b, 10/12: Parent Pulse qua email và link chạy thử, xong ở api và web; full api test 0 lỗi, web build xanh, đã commit `3cf9554`, chưa deploy.**

- K7a (V104): email phụ huynh nhập ở chế độ phụ huynh, đồng ý rõ ràng, che khi đọc lại; job mỗi 30 phút gộp sự kiện (xong chặng, thử thách chặng, thi thử, thi chứng chỉ) thành một thư, tối đa một thư mỗi 24 giờ, theo ngôn ngữ phụ huynh, kèm gợi ý "10 phút làm cùng con". Không gửi bù sự kiện trước lúc đồng ý. Thẻ "Email báo cáo cho phụ huynh" ở chế độ phụ huynh.
- K7b (V105): link `/play/<token>` chỉ chơi, theo dự án ĐANG lưu của em (khác mục 3.5b ghi "token ký": dùng token ngẫu nhiên, DB giữ băm, không cần khoá ký và thu hồi được), hết hạn 30 ngày, noindex, chỉ mở ở host của trung tâm, hạn mức IP; chữ dự án Xưởng App kiểm lại mỗi lần mở. Thư kèm tối đa 2 link của chặng vừa xong.
- Chưa làm: báo cáo tuần chuyển sang email phụ huynh, thu email lúc mua (đơn), link bỏ đăng ký một chạm trong thư, e2e cho thẻ email phụ huynh và trang `/play`.

**K5c phần B, 10/12: phần thực hành của đề chứng chỉ và báo nghi trùng, xong ở api và web, đã commit `3cf9554`, chưa deploy.** Đóng nốt K5c.

- V106: setting `exam.practical_weight` (60). Bài dự án (Xưởng App, Sân khấu Khối, Sân khấu Bé) nằm trong đề vai trò `CERT`; giờ thực hành là giờ của phần chứa bài (không thêm cột giờ). Cửa sổ làm dự án do `learning.ExamPractical` quyết: chỉ khi lần thi đang mở và phần chứa bài đang mở; hết giờ hay nộp rồi thì khoá. Mỗi lần thi mới xoá dự án và các bản cũ của em ở bài đó (phần B chỉ tính bản làm trong phòng thi). Lúc nộp đề, dự án chấm từ bản ĐÃ LƯU ở server (không từ câu trả lời client).
- Điểm đề = 40% lý thuyết + 60% thực hành, lưu theo thang 10000 (hai số lẻ) nên điểm đạt so đúng (69,6 không thành 70), mọi chỗ đọc điểm phần trăm (lần cao nhất, chứng chỉ, báo cáo phụ huynh) vẫn đúng. Kết quả có `weighted` và màn kết quả hiện cách tính.
- **Khác mục 3.4:** trọng số là setting chung (`exam.practical_weight`), không đặt riêng từng đề; không có `practicalMinutes` riêng (dùng giờ của phần). Dự án thực hành là bài của chính đề, nên không cần `exam_attempt_id` trên bảng dự án: cửa sổ làm bài và việc xoá dự án mỗi lần thi thay cho nó.
- V107: dấu vân tay (MD5) của dự án tốt nghiệp lúc nộp; hàng chờ chấm báo "Nghi trùng với n bài của em khác" (cùng trung tâm và khoá, em khác, cùng dấu vân tay). Chỉ báo, không chặn. Chưa so với dự án mẫu của bài (hai em nộp đúng dự án mẫu chưa sửa sẽ cùng bị báo trùng nhau).
- Test: `ExamPracticalIT` (3 ca), `CapstoneIT` (thêm ca trùng). Chưa có e2e cho phòng thi có phần thực hành (cần dựng đề CERT có bài dự án).
