# Nhóm 16: Mã giảm giá và yêu cầu xuất hoá đơn

Chủ dự án yêu cầu 28/12/2026. Opus lên plan và duyệt từng lát, Sonnet viết code. Nhánh `feat/promo-invoice`, worktree `.worktrees/moov-app-promo`.

## Tiến độ

| Lát | Nội dung | Trạng thái |
|---|---|---|
| P1 | api: module `promo`, gắn vào 3 đường tạo đơn | xong, đã duyệt; phần "bỏ dở đơn rồi đặt lại" làm ở đầu P2 (`schema.d.ts` sinh lại ở P3) |
| P2 | api: module `invoice`, gắn vào 3 loại đơn | xong, đã duyệt; phần "có nhận hoá đơn không" làm ở đầu P3 (`schema.d.ts` sinh lại ở P3) |
| P3 | web: màn quản trị (Moov admin, trung tâm) | xong, đã duyệt; P1 đến P3 đã qua `/code-review`, sửa hết các lỗi tìm ra |
| P4 | web: chỗ người mua nhập mã, điền hoá đơn; e2e | xong, đã duyệt; đã qua hai lượt `/code-review`, sửa hết các lỗi tìm ra |

Migration: P1 là **V185**, P2 là **V186** (V183 của trang pháp lý, V184 của hộp thư nhân sự Nhóm 17, đều đã ở main). Kiểm lại số ngay trước khi push.

## Phạm vi

Tiền của ai thì người đó phát mã và xuất hoá đơn:

| Khoản tiền | Bảng đơn | Mã giảm giá do | Hoá đơn do |
|---|---|---|---|
| Trung tâm nạp code | `topup_orders` `CENTER_CREDIT` | Moov admin | Moov |
| Phụ huynh mua Kim cương | `topup_orders` `STUDENT_AI` | Moov admin | Moov |
| Phụ huynh mua khoá | `course_orders` `NEW` | chủ trung tâm | trung tâm (kể cả Future Education) |

Không làm trong nhóm này:

- Mã giảm 100% (đơn 0 đồng). Trung tâm muốn tặng khoá thì phát mã kích hoạt như trước.
- Mã giảm cho đơn nâng cấp Combo (giá đã trừ tiền gói lẻ), học thử, gói hạn mức mua bằng code.
- Ô mã giảm giá và hoá đơn ở link trả tiền con gửi (`/ai-pay`). Trả xong, phụ huynh xin hoá đơn được ở chế độ phụ huynh.
- Tự phát hành hoá đơn điện tử, tự tính thuế VAT. App chỉ nhận yêu cầu; người bán xuất ở phần mềm hoá đơn của họ rồi ghi số vào app.
- Lưu file PDF hoá đơn.

## Mã giảm giá (module `promo`)

Module mới, sở hữu `promo_codes`, `promo_redemptions`. Phụ thuộc `center` (`CenterAccess`), `platform`, `shared`. `payment` và `shop` gọi nó; nó KHÔNG gọi ngược.

### Bảng `promo_codes`

- `center_id` NULL là mã của Moov. `scope`: `CENTER_CREDIT`, `STUDENT_AI`, `COURSE`. CHECK: `(center_id IS NULL) = (scope <> 'COURSE')`.
- `code`: chữ hoa, `^[A-Z0-9-]{4,24}$`, chuẩn hoá trim và chữ hoa trước khi tra. Duy nhất trong mã của Moov (`WHERE center_id IS NULL`) và trong từng trung tâm.
- `name`: ghi chú nội bộ, không ra trang mua.
- `discount_type`: `PERCENT` (`percent`, trần giảm tuỳ chọn `max_discount_vnd`, `max_discount_usd_cents`) hay `AMOUNT` (`amount_vnd` và/hoặc `amount_usd_cents`; mã chỉ dùng được với tiền tệ có số tiền).
- `min_order_vnd`, `min_order_usd_cents`: tuỳ chọn, so với giá TRƯỚC giảm.
- `target_ids` jsonb, `[]` là áp cho tất cả. `COURSE`: id sản phẩm. `CENTER_CREDIT`: id trung tâm được dùng. `STUDENT_AI`: phải rỗng. Tối đa 50.
- `starts_at`, `ends_at` tuỳ chọn; `max_uses` tuỳ chọn; `max_uses_per_buyer` mặc định 1, NULL là không giới hạn; `active`.
- `created_by`, `created_at`, `updated_at`.

Sau khi tạo chỉ sửa được `name`, `active`, `starts_at`, `ends_at`, `max_uses`, `max_uses_per_buyer`. Mức giảm và phạm vi không đổi được: giá người mua đã thấy phải đúng là giá họ trả. Muốn khác thì tạo mã mới. Mã chưa ai dùng thì xoá được; đã có lượt dùng thì chỉ tắt (409 `PROMO_IN_USE`).

### Bảng `promo_redemptions`

`promo_id`, `order_kind`, `order_id` (UNIQUE cặp này), `buyer_key` (varchar 64), `currency`, `discount_minor`, `held_until`, `paid_at`, `released_at`, `created_at`.

Một lượt được tính là đã dùng khi `paid_at IS NOT NULL`, hoặc `released_at IS NULL AND held_until > now()`. Tính lúc đọc, không có job (quy tắc 9).

`buyer_key`: id trung tâm (nạp code), id học sinh (Kim cương), blind index của email (mua khoá). Không bao giờ là email bản rõ.

### Public API `promo.PromoCodes`

- `quote(Use use)`: kiểm mã, trả `Applied(promoId, code, listMinor, discountMinor, payableMinor)`. Không ghi gì.
- `reserve(Use use, String orderKind, UUID orderId, Instant heldUntil)`: `Propagation.MANDATORY`; khoá dòng `promo_codes` `FOR UPDATE`, kiểm lại mọi điều kiện, ghi redemption. Hai người cùng giành lượt cuối thì đúng một người được.
- `confirm(orderKind, orderId)`: đặt `paid_at`. Không ném lỗi, gọi lặp không sao, đơn không có mã thì không làm gì. Tiền về trễ sau khi hết giữ chỗ vẫn tính (có thể vượt `max_uses` vài lượt, chấp nhận: tiền đã thu thì phải giao hàng).
- `release(orderKind, orderId)`: đơn bị huỷ, trả lại lượt.
- `reclaim(orderKind, orderId, heldUntil)`: `Propagation.MANDATORY`, người gọi đang giữ khoá dòng đơn; khoá dòng mã. Đơn không có mã hay đã trả: true, không ghi. Còn giữ: kéo dài tới `heldUntil` nếu muộn hơn. Đã trả lại hay hết giữ: đếm lượt đang dùng trừ chính đơn này, còn chỗ theo `max_uses` và `max_uses_per_buyer` thì giữ lại, không thì false. Chỉ xét hai giới hạn đó (ngày, công tắc, đơn tối thiểu đã chốt lúc tạo đơn).

**Đơn giảm giá không được trả thêm khi lượt đã sang người khác, trừ khi tiền không từ chối được nữa** (chốt sau review P1 và P2). Hỏi `reclaim` trước khi: phát thêm link cổng cho đơn khoá (gửi lặp cùng `requestId`; hết chỗ là 409 `PROMO_USED_UP`), capture PayPal (cổng Moov và cổng riêng; hết chỗ thì không capture, PayPal đã thu rồi thì vẫn chốt, chưa thu thì đơn cổng sang `EXPIRED`), tự khớp chuyển khoản (SePay, Casso; hết chỗ thì ghi sự kiện `PROMO_LIMIT` cho người bán xem tay). Vẫn nhận không hỏi: IPN VNPAY, webhook Stripe, đối soát querydr (tiền đã thu), và nút "Đã nhận tiền" của người bán.

Bốn chỗ đi kèm (chốt sau review các bản sửa):

- Tự khớp chuyển khoản KHÔNG hỏi `reclaim` cho đơn do người bán huỷ: người mua không tạo ra được trạng thái đó, và "Đã nhận tiền" từ chối đơn người bán huỷ, nên để `PROMO_LIMIT` thì không ai giao được.
- Đơn chuyển khoản có mã còn chờ trả: phản hồi tạo đơn và trang đơn công khai trả `promoHeldUntil` (không có mã thì null). Hết giữ thì trang đơn không trả `transfer` nữa và `promoHeld: false`; đọc đơn không bao giờ kéo dài hạn giữ (trang hỏi lại liên tục). Gửi lặp `requestId` khi lượt còn giữ thì trả nguyên `promoHeldUntil`, không gia hạn (không thì một đơn chưa trả khoá mã tới hết hạn đơn). Lượt đã hết giữ thì giành lại tính vào `shop-order:ip` và `shop-order:email` như một đơn mới (429 `RATE_LIMITED`), rồi `reclaim` thêm `promo.transfer_hold_minutes`, không quá hạn đơn; hết chỗ là 409 `PROMO_USED_UP`. Tiền vẫn về sau đó thì đi qua `reclaim` như trên.
- Gửi lặp chỉ giành lại lượt cho đơn mà đọc DƯỚI KHOÁ vẫn còn chờ trả và chưa hết hạn, và phản hồi dựng từ dòng đó (đơn vừa huỷ hay vừa trả thì không hồi sinh lượt, không đưa QR). Báo có ngân hàng và capture PayPal thì không xét trạng thái đơn.
- Đơn cổng PayPal đã `FAILED` hay `CANCELLED` (PayPal không còn cho duyệt): không `reclaim`, không capture, không đổi đơn, chỉ hỏi PayPal; tiền đã thu thì vẫn chốt.
- Capture trả 422 `INSTRUMENT_DECLINED` (PayPal chưa thu, khách chọn thẻ khác trên cùng link): đơn còn `PENDING`, chỉ phần giữ của CHÍNH lần capture đó bị bỏ. Capture giữ lượt ở cột riêng `promo_redemptions.capture_until` và không đụng `held_until` hay `released_at`; một lượt đang dùng khi `paid_at` có, hoặc chưa trả lại và `held_until > now()`, hoặc `capture_until > now()`. Bị từ chối thì `capture_until = NULL` chỉ khi nó còn đúng bằng giá trị lần này ghi (lần capture sau, hay lần gửi lặp vừa gia hạn `held_until`, giữ nguyên). PayPal trả hỏng hay huỷ thì cũng bỏ `capture_until` của lần đó. Hết giờ chờ hay trả lời không rõ thì để nguyên, nó tự hết hạn. Còn một khe đã biết: hai lần capture cùng một đơn mà lần SAU bị từ chối trước khi lần TRƯỚC có trả lời thì lần trước mất phần giữ; tiền vẫn được chốt, rủi ro chỉ là người khác lấy lượt cuối trong khoảng đó.
- PayPal bị từ chối capture vì mã hết lượt: `promoRefused: true` ở trang đơn công khai (cổng Moov và cổng riêng), đơn nạp code (`GET /api/admin/topups...`, `GET /api/public/payments/topups/{id}`) và đơn Kim cương (`GET /api/public/payments/ai/{id}`). Gửi lặp `requestId` của đơn khoá đó là 409 `PROMO_USED_UP`, không bao giờ đưa lại link cũ (đơn cổng đã đóng hẳn, kể cả khi mã có chỗ lại).
- Gửi lặp đơn khoá qua VNPAY giữ lượt trọn một đời link MỚI: link cũ có thể hết hạn ngay trước khi đăng ký và được thay bằng link mới. Giữ dư vài phút không sao. Vì vậy mỗi lần gửi lại như thế tính vào `shop-order:ip` như một đơn mới (429 `RATE_LIMITED`); không tính theo email (bấm "Tiếp tục thanh toán" vài lần không được bị chặn cả ngày). Đơn không có mã gửi lại không tốn gì.

`Use(scope, centerId, targetId, code, currency, listMinor, buyerKey)`; `buyerKey` null ở `quote` thì bỏ qua giới hạn theo người mua.

**Người mua bỏ dở đơn rồi đặt lại (chốt sau khi duyệt P1).** Đơn chưa trả vẫn giữ lượt, không tự nhả: nhả ngầm thì một người giữ nhiều đơn giảm giá cùng lúc rồi trả hết, vượt số lượt. Cách ra:

- Nạp code, Kim cương (giữ tối đa bằng hạn thanh toán, 15 phút): người mua hết lượt mà còn lượt đang GIỮ thì trả 409 `PROMO_HELD` kèm `details.until`, thay cho `PROMO_ALREADY_USED`. VNPAY báo hỏng hay khách lùi ra mà link chưa hết hạn thì gửi lặp `requestId` trả lại đúng link đó (trừ đơn lệch số tiền). PayPal báo hỏng hay huỷ thì link đó chết: không trả lại, và lượt mã được nhả ngay để đơn mới dùng được (mọi lần capture đều qua `reclaim`).
- Mua khoá: đơn sống tới 72 giờ nhưng lượt mã chỉ giữ tới hạn link cổng (VNPAY, PayPal: `payment.checkout_minutes`; cổng riêng: `payment.center_gateway_window_minutes`, Stripe tối thiểu khoảng 30 phút), chuyển khoản giữ `promo.transfer_hold_minutes` (60). Người mua tự huỷ đơn mua mới chưa trả của mình, `POST /api/public/shop/orders/{id}/cancel` (header `X-Order-Token`): đơn chuyển khoản và PayPal trả lượt ngay; đơn VNPAY, Stripe giữ tới hạn link vì link vẫn trả được. Lỗi vẫn là `PROMO_ALREADY_USED`, chữ nói cả hai khả năng (đã dùng, hoặc có đơn chưa trả đang giữ), không nói email nào đang có đơn.

Mã lỗi (đều có chữ ở 6 ngôn ngữ, xem CI "every API error code"): 404 `PROMO_NOT_FOUND` (không có, đang tắt, hay của trung tâm khác: cùng một lỗi), 409 `PROMO_NOT_STARTED`, `PROMO_EXPIRED`, `PROMO_USED_UP`, `PROMO_ALREADY_USED` (quá lượt của người mua), `PROMO_MIN_ORDER` (kèm `details.minMinor`, `details.currency`), `PROMO_NOT_APPLICABLE` (sai sản phẩm, sai trung tâm, sai tiền tệ, hay giảm ra 0).

### Tính tiền

- Tính theo đơn vị nhỏ nhất, chỉ số nguyên. VND: mức giảm làm tròn XUỐNG tới 1 đồng (`amount_minor` luôn chia hết cho 100). USD: làm tròn xuống tới 1 cent.
- Số phải trả không thấp hơn setting `promo.min_payable_vnd` (10000) và `promo.min_payable_usd_cents` (100): mức giảm bị kẹp lại, không từ chối.
- `percent` từ 1 tới setting `promo.max_percent` (90).

### Gắn vào đơn

- `topup_orders` và `course_orders` thêm `promo_code varchar(24)`, `discount_minor bigint NOT NULL DEFAULT 0`. `amount_minor` và `amount_vnd` vẫn là số THỰC TRẢ, nên IPN, đối soát, doanh thu, khoản trừ khi nâng cấp Combo không phải sửa. Giá gốc = `amount_minor + discount_minor`. CHECK `discount_minor >= 0` và `(promo_code IS NULL) = (discount_minor = 0)`.
- `reserve` nằm CÙNG transaction với câu INSERT đơn. `confirm` nằm cùng transaction chốt đơn (`TopupService.confirm` với `CENTER_CREDIT`, `STUDENT_AI`; `OrderService.issue` với đơn khoá). `release` ở `OrderService.cancel`.
- Thứ tự khoá: dòng trung tâm hay ví trước, dòng mã sau; với đơn đã có: dòng đơn trước, dòng mã sau (`reclaim`). Chốt đơn không khoá dòng `promo_codes`.
- Gửi lặp cùng `requestId`: mã giảm giá khác với đơn cũ là 409 `IDEMPOTENCY_KEY_REUSED`; giống thì trả đơn cũ với giá đã chụp, không kiểm mã lại, không tốn lượt nữa.
- Đơn nâng cấp và học thử có mã giảm giá: 400 `PROMO_NOT_APPLICABLE`.
- Số credit và Kim cương nhận được không đổi khi có mã; mức nạp tối thiểu vẫn tính theo credit.

### Endpoint

- Moov admin: `GET/POST /api/moov-admin/promo-codes`, `PATCH/DELETE /{id}`, `GET /{id}/redemptions` (đơn, tiền giảm, ngày; không có thông tin người mua).
- Trung tâm (OWNER, trung tâm lấy từ host): cùng bộ ở `/api/admin/shop/promo-codes`. Không có ở trung tâm MOOV.
- Người mua tự huỷ đơn khoá chưa trả: `POST /api/public/shop/orders/{id}/cancel`, token sai là 404 `ORDER_NOT_FOUND`, đã trả là 409 `ORDER_ALREADY_PAID`, đơn nâng cấp là 409 `ORDER_NOT_CANCELLABLE` (huỷ rồi đặt đơn khác sẽ trừ gói lẻ hai lần khi cả hai được trả), gọi lặp không sao. Tiền về sau khi huỷ vẫn theo luật cũ (cổng và đối soát tự động vẫn phát mã); đơn chuyển khoản do người mua huỷ (`course_orders.cancelled_by_buyer`) người bán vẫn bấm "Đã nhận tiền" được, đơn người bán tự huỷ thì không.
- Báo giá: `POST /api/admin/topups/promo-quote {credits, code}`; `POST /api/student/parent/ai-credit/promo-quote {credits, provider, code}` (`ParentMode.requireUnlocked`); `POST /api/public/shop/promo-quote {productId, provider, code}`.
- Tạo đơn: ba body hiện có thêm `promoCode` tuỳ chọn. Client cũ không gửi thì chạy y như trước.
- Hạn mức dò mã: setting `promo.checks_per_minute` (10), theo IP ở trang công khai, theo trung tâm hay học sinh ở hai đường kia. Đơn tạo KÈM mã cũng qua hạn mức này, không thì tạo đơn thành đường dò mã.
- Trần số mã: `promo.max_codes_per_center` (100).
- Nhật ký: `promo.create`, `promo.update`, `promo.delete`.

## Yêu cầu xuất hoá đơn (module `invoice`)

Module mới, sở hữu `invoice_requests`, `invoice_center_settings`. Phụ thuộc `center`, `staff` (liên hệ chủ trung tâm), `notification`, `platform`, `shared`. `payment` và `shop` gọi nó.

### Bảng `invoice_requests`

- `seller` (`MOOV`, `CENTER`), `center_id`, `order_kind`, `order_id` (UNIQUE cặp), `order_ref`, `description`, `currency`, `amount_minor` (thực trả), `discount_minor`.
- `buyer_type` (`COMPANY`, `PERSONAL`), `country`, `locale`, `details_enc` bytea.
- `status` (`REQUESTED`, `ISSUED`, `REJECTED`), `paid_at`, `invoice_no`, `invoice_url`, `reject_reason`, `handled_by`, `handled_at`, `created_at`, `updated_at`.
- CHECK: `ISSUED` phải có `invoice_no` và `paid_at`.

`details_enc` là một JSON `{name, taxCode, address, email, note}` mã hoá AES-GCM (AAD `invoice_requests.details`). Lý do mã hoá cả khối: mã số thuế của cá nhân ở Việt Nam là số định danh cá nhân. Không vào log, `audit_log`, hay payload thư (trừ địa chỉ nhận thư).

### Luật

- Điền lúc tạo đơn (`invoice` tuỳ chọn trong body tạo đơn) hoặc sau khi trả tiền, trong `invoice.request_window_days` (7) ngày từ `paid_at`, quá là 409 `INVOICE_WINDOW_CLOSED`.
- Người bán chỉ thấy yêu cầu của đơn ĐÃ TRẢ (`paid_at IS NOT NULL`).
- Gửi lại (PUT) thì ghi đè khi chưa `ISSUED` (409 `INVOICE_ALREADY_ISSUED`); đang `REJECTED` thì quay về `REQUESTED`.
- `COMPANY`: tên, mã số thuế, địa chỉ, email bắt buộc. `PERSONAL`: tên, email bắt buộc; mã số thuế và địa chỉ tuỳ chọn.
- Mã số thuế khi `country = VN`: `^\d{10}(-\d{3})?$` hoặc `^\d{12}$`. Nước khác: `^[A-Za-z0-9 ./-]{4,32}$`. Lỗi: 400 `INVOICE_TAX_CODE_INVALID`, `INVOICE_DETAILS_INVALID` (kèm `details.field`).
- Đơn khoá: trung tâm tắt nhận yêu cầu (`invoice_center_settings.enabled`, mặc định bật) thì trang mua ẩn phần hoá đơn, gửi lên là 409 `INVOICE_NOT_AVAILABLE`. Yêu cầu đã có vẫn xử lý được.
- Đơn khoá CHƯA trả thì người mua rút được yêu cầu: `DELETE /api/public/shop/orders/{id}/invoice` (`X-Order-Token`, cùng luật 404, khoá dòng đơn như `PUT`, 204, gọi lặp không sao). Đã trả là 409 `ORDER_ALREADY_PAID`, đơn đã huỷ là 409 `INVOICE_NOT_AVAILABLE`; yêu cầu đã trả hay đã xuất không bao giờ bị xoá.
- Học thử không có hoá đơn. Đơn nâng cấp Combo thì có.
- Công tắc chung `invoice.enabled` (true).
- Người bán xuất hay từ chối phải gửi `detailsVersion` của bản đang xem (tăng mỗi lần người mua sửa); khác là 409 `INVOICE_CHANGED`, không ghi và không gửi thư. Web giữ đúng phiên bản người bán đã mở: query hỏi lại mà ra bản mới thì hiện bản mới kèm cảnh báo, giữ chữ đang gõ, và khoá nút ghi, từ chối tới khi người bán bấm xác nhận.
- Yêu cầu của đơn không bao giờ trả bị xoá sau `invoice.unpaid_keep_days` (30) ngày kể từ lần sửa cuối (job `UnpaidInvoicePurger`).

### Public API `invoice.InvoiceRequests`

- `save(Order order, Details details)`: MANDATORY; dùng cho cả hai lúc.
- `orderPaid(orderKind, orderId)`: đặt `paid_at`, xếp thư báo người bán. Không ném lỗi nghiệp vụ, gọi lặp không gửi thư hai lần.
- `summary(orderKind, Collection<UUID> orderIds)`: một câu SELECT cho cả trang danh sách đơn.
- `available(centerId, seller)`.

### Endpoint

- Người bán: `GET /api/moov-admin/invoices?status=&page=&size=`, `GET /{id}` (có thông tin người mua), `POST /{id}/issue {detailsVersion, invoiceNo, invoiceUrl?}`, `POST /{id}/reject {detailsVersion, reason}` (cả hai trả `buyerNotified`; `GET /{id}` trả `detailsVersion`). Trung tâm: cùng bộ ở `/api/admin/shop/invoices` (OWNER, chỉ dòng `seller = CENTER` của chính mình), thêm `GET/PUT /settings {enabled}`. Moov admin chỉ thấy `seller = MOOV`.
- `issue` trên yêu cầu đã `ISSUED` là sửa số hoá đơn gõ nhầm.
- Người mua: `DELETE /api/public/shop/orders/{id}/invoice` (rút yêu cầu của đơn chưa trả); `PUT /api/admin/topups/{id}/invoice`; `PUT /api/student/parent/ai-credit/orders/{id}/invoice`; `PUT /api/public/shop/orders/{id}/invoice` (header `X-Order-Token`, sai là cùng 404 `ORDER_NOT_FOUND`). Ba API đọc đơn trả thêm `invoice {status, invoiceNo, invoiceUrl, rejectReason, canRequest}`; không trả lại chi tiết đã điền ở đường công khai.
- Web hỏi trước khi có đơn (chốt sau khi duyệt P2): `InvoiceOptions {available, windowDays}`, `available` là công tắc chung và với đơn khoá là công tắc của trung tâm. Trả ở trường `invoice` của `GET /api/admin/topups/options`, ở `GET /api/student/parent/ai-credit/invoice-options` (cần mở khoá phụ huynh) và `GET /api/public/shop/invoice-options` (trung tâm từ host, hạn mức như các API đọc công khai của cửa hàng). `available` false thì form ẩn phần hoá đơn.
- Hạn mức `invoice.saves_per_hour` (10) theo đơn. Thư kết quả của đơn do trung tâm bán có thêm trần theo người nhận `invoice.mails_per_recipient_per_hour` (10): quá trần thì vẫn ghi kết quả, chỉ không gửi thư (`buyerNotified` false).
- Nhật ký: `invoice.issue`, `invoice.reject`, `invoice.settings` (chỉ id và số hoá đơn).

### Thư (6 ngôn ngữ)

- `invoice-requested`: gửi chủ trung tâm khi đơn đã trả có yêu cầu; chỉ có mã đơn và link tới màn quản trị. Với Moov gửi tới setting `invoice.moov_notify_email` (trống thì không gửi).
- `invoice-issued`, `invoice-rejected`: gửi người mua, qua `EmailOutbox.branded`.
- **Chống lừa đảo:** ai cũng đăng ký trung tâm và tự bấm "Đã nhận tiền" được, nên thư của đơn `seller = CENTER` KHÔNG BAO GIỜ kèm `invoice_url` (chỉ hiện link ở trang đơn). `invoice_no` theo `^[A-Za-z0-9/-]{1,32}$`, `reject_reason` qua `FreeTextPolicy` (tối đa 200 ký tự). `invoice_url` chỉ `https`, tối đa 500 ký tự.

## Web

Theo màn sẵn có: dùng lại component, token màu và cách gọi api của màn bên cạnh; mọi nút cao từ 44px; có trạng thái tải, rỗng, lỗi; chạy được ở 390px. Chữ đủ 6 file `web/messages/*.json` (khu Moov admin theo quy ước hiện có của khu đó).

- **P3 quản trị.** Component danh sách và form mã dùng chung cho hai khu (`web/src/features/promo/`), khác nhau ở phạm vi và chỗ chọn đối tượng (sản phẩm hay trung tâm); tương tự `web/src/features/invoice/`. Moov admin: mục `Mã giảm giá` và `Yêu cầu hoá đơn` ở menu. Trung tâm: hai tab mới ở `ShopTabs`. Form mã có câu xem trước, ví dụ "Giảm 20%, tối đa 100.000đ, đơn từ 500.000đ". Màn hoá đơn mở mặc định ở "Chờ xuất", có nút chép từng trường. Danh sách đơn mua và đơn nạp hiện mã và số tiền giảm. Setting mới vào `limits.ts`.
- **P4 người mua.** Ô "Mã giảm giá" (nhập, bấm Áp dụng, hiện giá gốc gạch, tiền giảm, số phải trả, nút bỏ mã) và phần "Yêu cầu xuất hoá đơn" (tick mới mở form) dùng chung cho `/buy`, form nạp code, màn mua Kim cương ở chế độ phụ huynh. Đổi gói hay cách trả tiền thì báo giá lại. Đổi mã hay thông tin hoá đơn thì sinh `requestId` mới. Gặp `PROMO_ALREADY_USED` ở `/buy` mà trình duyệt còn giữ đơn chưa trả dùng mã đó (`PROMO_USED_UP` cũng vậy: lượt cuối đang giữ cho đơn của chính mình) thì cho mở lại hoặc huỷ đơn cũ; đơn đó đã trả thì lời báo ở lại, kèm link, để không trả lần nữa; trang đơn chờ trả có nút "Huỷ đơn" kèm cảnh báo đừng huỷ nếu đã chuyển tiền. Gặp `PROMO_HELD` thì hiện giờ hết giữ và nút trả tiếp đơn cũ. Trang đơn, lịch sử nạp và lịch sử Kim cương có trạng thái hoá đơn và nút xin hoá đơn. Thông tin hoá đơn KHÔNG lưu vào `localStorage` (`saveOrder` lưu nguyên yêu cầu: phải bỏ `invoice` ra).
- **P4 đã làm thêm, ngoài đoạn trên.** Màn Kim cương đổi từ mỗi gói một nút "Mua gói này" sang chọn gói (radio), ô mã, phần hoá đơn và MỘT nút "Trả <số tiền>", vì mã áp cho một gói cụ thể. Ví của trung tâm có thêm danh sách "Đơn nạp code" (trước đó không có chỗ xem lại đơn). Thẻ nâng cấp lên Combo có phần hoá đơn, không có ô mã. Đơn vừa tạo có số tiền khác số đã hiện thì không chuyển đi ngay: dòng tổng, lời báo và nút cùng hiện số của đơn, đòi bấm lần nữa. Đơn nâng cấp: chỉ sửa hoá đơn thì giữ `requestId` và ghi qua `PUT .../invoice` của đơn trước khi đi trả (api không cho đơn nâng cấp thứ hai khi còn đơn chưa trả); sửa thứ khác thì dẫn tới đơn chưa trả đã lưu trên máy. Ô còn mã chưa bấm "Áp dụng" thì không đặt đơn. Câu "Trung tâm đã huỷ đơn này" đổi thành "Đơn này đã bị huỷ" vì người mua tự huỷ được.

## Test bắt buộc

- P1 `PromoIT`: tính tiền (phần trăm, số tiền, trần giảm, kẹp mức tối thiểu, làm tròn, USD); từng mã lỗi; hai đơn song song giành lượt cuối; hết giữ chỗ thì trả lượt; huỷ đơn trả lượt; tiền về trễ vẫn tính; IPN lặp không tính hai lần; gửi lặp `requestId`; IPN phải khớp số tiền ĐÃ GIẢM ở cả ba loại đơn (và cổng riêng của trung tâm, VietQR); đơn không có mã chạy như trước; A/B giữa hai trung tâm; mã Moov không dùng được ở cửa hàng khoá và ngược lại.
- P2 `InvoiceIT`: đơn chưa trả không hiện với người bán; điền sau khi trả, quá hạn; ghi đè, đã xuất thì khoá; mã số thuế; A/B; Moov không thấy đơn của trung tâm; thư `CENTER` không có link; dữ liệu trong DB, nhật ký, outbox không có bản rõ; token sai là 404.
- **P4 sau review lần hai.** Lời báo đã huỷ đơn ở `/buy` ở lại qua lượt hỏi lại giá, tới khi đổi mã hay đặt đơn; huỷ đúng đơn vừa đổi giá thì bỏ nút "tiếp tục trả". Lượt đọc lại hỏng không thay màn đang có dữ liệu bằng trang lỗi (trang mua, form và ví nạp code, trang trả về của cổng, link trả tiền Kim cương). Thẻ nâng cấp tìm đơn chưa trả theo học sinh đang đăng nhập (ghi `studentId` cùng đơn), gói nào cũng được, không đưa đơn của anh chị em. Sửa hoá đơn của đơn đã tạo: giống lần ghi trước thì không gọi; ghi hỏng thì vẫn mời trả tiền; bỏ tích thì `DELETE` trước khi đi trả, hỏng thì đứng lại.
- P4 e2e `promo-invoice.spec.ts`: mua khoá bằng chuyển khoản có mã và hoá đơn, chủ trung tâm xác nhận tiền, xuất hoá đơn, phụ huynh thấy số hoá đơn; chủ trung tâm nạp code có mã của Moov. Thêm: hết thời gian giữ mã (và lượt cuối đã sang đơn khác), huỷ đơn rồi dùng lại mã, Kim cương kèm mã, chữ của trạng thái `promoRefused` (giả câu trả lời đọc đơn, vì dev không gọi PayPal). Sau review: lượt cuối đang giữ cho đơn của mình, thử mã quá nhiều, giá đổi giữa chừng (bốn form), học sinh đăng nhập mua kèm mã, nâng cấp kèm hoá đơn, thẻ gói nạp không tràn, trung tâm tính USD (báo giá Kim cương USD giả, vì api đòi PayPal đã cấu hình).

## Chờ chủ dự án

- Hạn xin hoá đơn sau khi trả tiền (đang đặt 7 ngày) và cách ghi thuế: hỏi kế toán.
- Trang Chính sách bảo mật (PR #60) cần thêm một dòng về thông tin xuất hoá đơn.
