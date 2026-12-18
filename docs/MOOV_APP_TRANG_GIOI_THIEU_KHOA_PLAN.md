# Trang giới thiệu khoá cho phụ huynh (marketing)

Trang công khai `app.moovpark.com/parents/<trung-tâm>/courses/<khoá>`: phụ huynh đọc con học gì, học xong được gì, chứng chỉ gì, rồi bấm "Đăng ký ngay" (sang `/buy` của trung tâm) hay để lại thông tin tư vấn. Khoá được bán bằng mã kích hoạt và con học trên app, nên trang KHÔNG có khai giảng, sĩ số, địa điểm, họp phụ huynh.

## Hướng đã chọn (chủ dự án duyệt 18/12)

Dùng chung cho mọi trung tâm thuê Moov App:

1. Phần tự dựng từ dữ liệu khoá (tên, tuổi, chặng, tên bài, gói và học phí, có thi chứng chỉ / dự án tốt nghiệp hay không). API `GET /api/public/shop/centers/{slug}/courses/{courseId}/landing` (`CourseCatalog.landing`, chỉ tên, không có đáp án).
2. Phần chung của Moov (nỗi lo của phụ huynh, quyền lợi, FAQ): `features/public-site/courses/data.ts`.
3. Phần riêng của trung tâm (ảnh, giáo viên chấm bài, đánh giá thật, điện thoại/Zalo): nhập ở Studio, mỗi khoá một form (bước 2, chưa làm). Ảnh dùng thư viện media và kho công khai sẵn có, qua bộ xử lý ảnh an toàn như ảnh bìa trung tâm.
4. Mục nào trống thì ẩn trên trang công khai, không hiện `[CẦN ĐIỀN]`.
5. Moov admin gỡ được trang của một trung tâm (như `directory_blocked`), chữ do trung tâm nhập qua `FreeTextPolicy`.

Future Education dùng bản viết tay của 3 khoá (`COURSES` trong `data.ts`, khớp theo id khoá trên prod) cho tới khi có bước 2.

## Tiến độ

| Bước | Việc | Trạng thái |
|---|---|---|
| 0 | Trang 3 khoá Future Education (bản viết tay), form tư vấn lưu vào Moov App (V123 `course_inquiries`, `InquiryService`, tab "Đăng ký tư vấn" ở `/admin/shop`, thư báo `course-inquiry`), link từ trang trung tâm | Code xong 18/12, chưa commit, chưa deploy |
| 1 | Trang tự dựng cho khoá bất kỳ: API `landing`, `genericCourse`, trang trung tâm tự liệt kê link tới khoá đang bán | Code xong 18/12 (`CourseLandingIT`), chưa xem bằng dữ liệu thật |
| 2 | Form Studio (`/admin/shop/landings`): ảnh, giáo viên chấm, cảm nhận, liên hệ, bật/tắt trang; mục trống thì ẩn trên trang công khai (V124 `course_landings`, `LandingService`, `LandingImageProcessor`, Caddy `@landing_upload`) | Code xong 18/12 (`CourseLandingIT`), chưa xem trên trình duyệt với dữ liệu thật, chưa commit |
| 3 | Màn Moov admin đặt `course_landings.blocked` (cột đã có, API đã chặn trang khi blocked; chưa có màn), nhắc "còn thiếu gì", ảnh chụp màn hình sản phẩm tự động, ảnh chia sẻ theo khoá | Chưa làm |

## Còn mở

- Trung tâm thuê tự đăng ảnh và đánh giá thì Moov có duyệt trước không? Mặc định: không duyệt trước, Moov admin gỡ sau.
- Số điện thoại: mỗi trung tâm tự nhập ở Studio. Future Education chưa nhập thì trang không hiện số (số Moov Park trong `contact.ts` không còn được dùng trên trang khoá).
- Trang Future Education: giáo viên chấm bài, ảnh, cảm nhận, điện thoại do chủ trung tâm nhập ở Studio; chưa nhập thì ẩn. Không còn nhãn `[CẦN ĐIỀN]` trên trang công khai.
