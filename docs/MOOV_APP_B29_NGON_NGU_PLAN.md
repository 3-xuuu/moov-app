# B29, U21: giao diện tiếng Trung, Pháp, Tây Ban Nha, Indonesia

> Lập 28/12/2026. Chủ dự án duyệt hướng làm và 3 điểm chốt bên dưới ngày 28/12. Bắt đầu code 28/12.
> Chiều 28/12 chủ dự án mở rộng: chứng chỉ đủ 6 tiếng, làm lại trang bán khoá cho khách toàn cầu, gửi việc cho bên AI.
> Thay bộ Pháp, Nhật, Hàn ở plan GĐ3 mục 4.8. Nhật và Hàn để sau.

## Đã chốt với chủ dự án (28/12)

- Bốn tiếng mới: Trung (`zh`), Pháp (`fr`), Tây Ban Nha (`es`), Indonesia (`id`).
- Tiếng Trung là giản thể. Đài Loan, Hồng Kông mặc định tiếng Anh.
- Điều khoản và Chính sách bảo mật để tiếng Anh ở 4 tiếng mới, vì bản gốc còn chờ luật sư duyệt.
- Dịch luôn khu quản trị trung tâm trong đợt này.
- Chứng chỉ có đủ 6 tiếng (thay mức 2 bản Việt và Anh chốt 22/12).
- Trang bán khoá làm lại cho phụ huynh mọi nước, đủ 6 tiếng (lát L6).
- Đã được phép mở issue cho bên AI để thêm 4 tiếng ở phần AI trả lời và dịch khoá.
- Agent Sonnet 5.6 viết code và dịch. Opus 5.6 lên plan và duyệt.

## Phạm vi

**Dịch**

- Web, khoảng 7.500 chuỗi mỗi tiếng (đếm 28/12: `en.json` có 8.520 chuỗi, trừ Moov admin 914 và trang pháp lý 65): app học sinh, chế độ phụ huynh, mua khoá, trang công khai, khu quản trị trung tâm, báo lỗi.
- Api: thư, thông báo đẩy, thẻ mã in, chứng chỉ.
- Trang bán khoá (`features/public-site/courses`).

**Giữ Việt và Anh**

- Khu Moov admin: chỉ người của Moov dùng. Chọn tiếng khác thì hiện tiếng Anh.
- Nội dung khoá học và phần AI trả lời em: chờ bên AI. Trong lúc chờ, em chọn tiếng mới thì nhận xét của AI là tiếng Anh, khoá học hiện bản tiếng Anh nếu có. AI xong thì làm lát L7.

## Thiết kế

**Api**

- Migration V181 nới CHECK ngôn ngữ ở 5 bảng: `centers`, `staff_users`, `students`, `family_accounts`, `student_parent_contacts`. Không đụng các CHECK ngôn ngữ của khoá học (`courses`, `enrollments`, `exam_attempts`, `course_templates`, `media_assets`).
- Danh sách ngôn ngữ giao diện nằm MỘT chỗ. Thay các `@Pattern("vi|en")` và các chỗ `"en".equals(locale) ? "en" : "vi"` liên quan tới giao diện, thư và thông báo. Chỗ nào là ngôn ngữ khoá học thì giữ nguyên.
- `EmailTemplates` và `PushMessages` bỏ `boolean en`, `boolean vi`: chữ chuyển ra file theo từng tiếng. Bản Việt và Anh phải ra đúng chữ như trước.
- Thẻ mã in và chứng chỉ có thêm 4 tiếng. Font chữ Trung là Noto Sans SC, bộ 8.105 chữ thông dụng, vì tên học sinh, trung tâm và khoá do người dùng gõ. PDF chỉ nhúng chữ dùng tới.
- Bẫy phải rà hết: `"en".equals(x) ? "en" : "vi"` làm 4 tiếng mới ra tiếng Việt. Chỗ chỉ có Việt và Anh thì tiếng mới ra tiếng Anh. Web cũng vậy.
- Trước khi chuyển chữ của thư, có test giữ nguyên văn bản Việt và Anh.
- `CenterLanguages`, chỉ áp cho trung tâm mới đăng ký:
  - FR, BE, CH, LU, MC: Pháp.
  - Tây Ban Nha và các nước Mỹ Latinh nói tiếng Tây Ban Nha: Tây Ban Nha.
  - ID: Indonesia. CN: Trung.
  - Nước khác giữ như cũ. Trung tâm đang có không bị đổi tiếng.

**Web**

- Thêm `zh`, `fr`, `es`, `id` vào `locales`. Nút đổi ngôn ngữ hiện chỉ hợp với 2 tiếng (`LocaleSwitch` nhảy sang tiếng còn lại), đổi thành danh sách chọn.
- `messages/<tiếng>.json`: khoá nào thiếu thì lấy bản Anh.
- Định dạng ngày và tiền theo tiếng đang dùng; Blockly dùng gói chữ có sẵn (`zh-hans`, `fr`, `es`, `id`); giọng đọc và nhận giọng nói của trình duyệt theo tiếng đang dùng.
- Tra từ: ngôn ngữ đích mặc định theo giao diện (danh sách đã có đủ 4 tiếng).
- Chữ Trung dùng font có sẵn trên máy, không tải thêm.
- Kiểm trình soạn Sân khấu Khối và Sân khấu Bé có đủ 4 tiếng không. Thiếu thì hiện tiếng Anh.

**Trang bán khoá cho khách toàn cầu (L6)**

- Chữ viết cứng trong `CoursePage.tsx`, `InquiryForm.tsx` và phần tiêu đề trang chuyển vào `messages`, đủ 6 tiếng. Câu viết lại cho phụ huynh mọi nước, không dịch sát bản Việt.
- Form tư vấn hiện chỉ nhận số di động Việt Nam, nên khách nước khác không gửi được. Đổi thành: số điện thoại quốc tế hoặc email, có một trong hai là được. Cần migration.
- Zalo chỉ hiện với khách ở Việt Nam. Khách nước khác dùng email và form.
- Ngoài Việt Nam không hỏi tên của con, chỉ hỏi tuổi. Có link tới Chính sách bảo mật.
- Ghi rõ khoá dạy bằng tiếng nào, để khách không tưởng bài học có tiếng Pháp hay Trung.
- Giá: VND ở Việt Nam, USD ở nước khác, như hiện nay.
- Tìm kiếm Google: ngôn ngữ không nằm trên URL nên Google chỉ thấy một bản. Thêm `?lang=` cho trang phụ huynh và trang khoá, khai báo các bản ngôn ngữ (hreflang) ở trang và sitemap.
- Câu "không hoàn phí sau khi nhận mã" cần luật sư xem trước khi bán ở EU. Agent không tự đổi chính sách.

**Cách dịch**

- Có bảng từ chung trước khi dịch: Kim cương, năng lượng, chuỗi ngày, chặng, trung tâm, tên các khu.
- Xưng hô: với em thì thân mật (tu, tú, kamu, 你); với phụ huynh và trung tâm thì lịch sự (vous, usted, Anda, 您).
- Dịch từ bản Anh, đối chiếu bản Việt khi câu Anh mơ hồ. Giữ nguyên tham số `{name}`, thẻ `<b>`, dấu `|` và cú pháp ICU.

## Lát làm

| Lát | Nội dung | Trạng thái |
|---|---|---|
| L0 | Bảng từ và cách xưng hô cho 4 tiếng | Xong 28/12 (`ebea17a8`) |
| L1 | Api: V181, danh sách ngôn ngữ, thư, thông báo đẩy, thẻ in, font chữ Trung | Xong 28/12 (`51e8b61d`, chữ 4 tiếng `c9863bc5`) |
| L2 | Web: ô chọn ngôn ngữ, định dạng, Blockly, tra từ, `check-i18n` cho 6 tiếng | Xong 28/12 (`5766a87e`) |
| L3 | Dịch phần học sinh và phụ huynh, báo lỗi, mua khoá (4 agent song song) | Xong 28/12 (`0289f79e`, `42d20dbc`, `beafcd12`, `14e05bff`) |
| L4 | Dịch trang công khai và khu quản trị trung tâm (4 agent song song) | Xong 28/12 (`7a1e3de4`, `eccb702a`, `da173d8c`, và bản Indonesia) |
| L6 | Trang bán khoá cho khách toàn cầu; làm sau L2, trước L4 để dịch chung một lượt | Web xong 28/12 (`533da5db`); api xong 28/12 (`5b57d111`, V182: form nhận email, số điện thoại quốc tế, nước, ngôn ngữ). Deploy api trước web |
| L5 | Duyệt code và bản dịch, e2e, `AGENTS.md`, `gen:api`, mở PR | Xong 28/12, chưa mở PR (chờ chủ dự án). Test api 2.451 ca, e2e 1.040 ca, quét 53 trang mỗi tiếng ở điện thoại và máy tính. Chưa có người bản ngữ đọc lại; chưa thử máy tính bảng thật |
| L8 | Sân khấu Bé (`tools/jr-build`): gói hiện chỉ có tiếng Việt, cả giao diện tiếng Anh cũng ra tiếng Việt. Dựng lại gói có tiếng Anh và 4 tiếng mới; chủ dự án tải gói lên | Dựng xong 28/12, gói `jr-ff15b0f-c0f989b2.tar.gz`; đã tải lên và khớp sha256, `web/jr.lock.json` đã đổi. Chưa thử iPad, máy tính bảng thật |
| L7 | App gửi 4 tiếng mới cho AI; lưu và chọn khoá học ở 4 tiếng mới | Một phần 30/12: dịch khoá sang 4 tiếng, lưu và chọn bản dịch (V191). Chưa làm: gửi 4 tiếng mới ở phần AI trả lời em |

## Kiểm

- `check-i18n`: thiếu khoá, sai tham số hay câu lỗi cú pháp thì CI đỏ. Khu Moov admin và trang pháp lý được phép thiếu ở 4 tiếng mới.
- Test api, lint, typecheck, build.
- e2e các màn chính ở 4 tiếng, trên điện thoại và máy tính. Bắt chữ tràn nút.
- Mở thử thẻ in và thư có chữ Trung.

## Điều phải giữ

- `main` đã có V178, V179, V180 nên migration của B29 là V181.
- Làm ở worktree riêng (`.worktrees/moov-app-i18n`, nhánh `feat/ui-languages`).
- Sau khi xong, thêm chuỗi mới là phải thêm đủ 6 tiếng. Ghi vào `AGENTS.md`.
- Đây là bản dịch AI. Trước khi bán ở nước nào thì người bản ngữ đọc lại tiếng đó.
- Không push `main`, không deploy khi chủ dự án chưa bảo.
