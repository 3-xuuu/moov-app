# Yêu cầu AI service: dàn bài không trộn nội dung giữa các tài liệu

Ngày: 23/12/2026. Người nhận: dev `moovpark-ai-service`. Đối chiếu với `origin/main` `c975f61`.

## Vấn đề

Giáo viên tải một lúc 3 file (`Term 1.pdf`, `Term 2.pdf`, `Term 3.pdf`) để tạo một khoá và muốn mỗi chương chỉ dạy một term. Hiện không có gì bảo đảm điều đó (kết luận từ đọc code, chưa tái hiện với model thật):

1. Một khối có thể chứa **cuối file này và đầu file kia**, vì `cutBlocks` không coi dòng tên file là ranh giới.
2. Prompt dàn bài không biết nguồn gồm nhiều tài liệu.
3. `readSpan` chỉ kiểm khối nằm trong khoảng hợp lệ, **không kiểm thứ tự**. Bài 5 lấy khối đứng trước bài 2 vẫn được nhận.

Bài tập của mỗi bài học chỉ được viết từ `source_range` của bài đó, nên gán sai khối là ra bài tập sai term.

## Phạm vi

- Chỉ sửa AI service. **Không đổi hợp đồng API**: request giữ `source.text`, response giữ `source_range {start, end}` (vị trí UTF-16 trong `source.text` gốc, `end` không tính).
- moov-app không phải sửa gì cho hai việc này, deploy riêng được.

## Định dạng nguồn moov-app đang gửi

Khi giáo viên chọn **từ 2 file trở lên**, mỗi file có một dòng tên đứng trước, các phần nối bằng một dòng trống:

```
--- Term 1.pdf ---
<chữ của file 1>

--- Term 2.pdf ---
<chữ của file 2>
```

- Tên file tối đa 100 ký tự, đã bỏ đường dẫn và ký tự điều khiển. Tên dài hơn được rút ngắn nhưng giữ đuôi file (từ bản moov-app đi cùng tài liệu này).
- Chỉ có 1 file thì không có dòng tên.
- Link và chữ dán (nếu có) nối sau file cuối, không có dòng tên. Coi chúng thuộc tài liệu cuối.
- File dài có thể đã bị cắt đuôi cho vừa 100.000 ký tự. Dòng tên vẫn còn.

## Việc 1: ranh giới tài liệu

**`src/evaluation/course-outline.ts`, `cutBlocks`**

- Coi dòng tên file là ranh giới cứng, giống cách đang xử lý `<!-- trang n -->`: không khối nào chứa dòng này hay vắt qua nó.
- Nhận dạng chặt để không nhầm với gạch ngang trong giáo trình, ví dụ: `^--- .+\.(pdf|docx|pptx|xlsx|txt|md|csv|html?) ---[ \t]*$` (không phân biệt hoa thường).

**`labelledSource`**

- Trước khối đầu của mỗi tài liệu, chèn một dòng không đánh số để model thấy ranh giới, ví dụ `=== Tài liệu 2/3: Term 2.pdf ===`. Che PII tên file như các khối (`scrubSource`).

**`prompts/course-outline.system.md`** (khi nguồn có nhiều tài liệu)

- Một bài học không lấy khối từ hai tài liệu.
- Số chương ≥ số tài liệu: mỗi chương chỉ lấy từ **một** tài liệu, các chương theo đúng thứ tự tài liệu, tài liệu nào cũng có ít nhất một chương.
- Số chương < số tài liệu: một chương được gộp các tài liệu **liền nhau**, không được cắt một tài liệu cho hai chương.
- Hướng dẫn của giáo viên (`instructions`) về việc chia chương được ưu tiên.

**`toSkeleton`**

- Kiểm ba luật đầu ở trên. Sai thì ném lỗi "soft" để model làm lại (cơ chế sẵn có trong `callJson`).
- Lượt cuối vẫn sai: **sửa `blocks` tại chỗ** theo mục "Không bao giờ để thiếu `blocks`" bên dưới.

## Việc 2: thứ tự khối

**`toSkeleton`**

- Xét các bài học có `blocks` theo thứ tự trong khoá (qua mọi chương): khối đầu và khối cuối của bài sau **không nhỏ hơn** của bài trước.
- Hai bài kề nhau dùng chung khối ranh giới vẫn hợp lệ (prompt đang cho phép).
- Sai thì ném lỗi "soft" kèm tên bài và hai cặp số khối, để model sửa đúng chỗ.
- Lượt cuối vẫn sai: **sửa `blocks` tại chỗ** theo mục dưới.

## Không bao giờ để thiếu `blocks` khi nguồn có nhiều tài liệu

Bài thiếu `source_range` thì moov-app chia đều **cả nguồn** theo vị trí bài học, không biết ranh giới file, nên bài tập có thể lấy từ term khác. Vì vậy ở lượt cuối, bài nào sai hay không có `blocks` hợp lệ (model bỏ trống, ghi số ngoài khoảng) đều được điền lại:

- Tài liệu của bài: tài liệu của chương đó (các bài khác trong chương đang dùng; chương chiếm hai tài liệu thì lấy tài liệu có nhiều khối hơn).
- Khối đầu: khối cuối của bài hợp lệ liền trước trong cùng tài liệu; không có thì khối đầu của tài liệu.
- Khối cuối: khối đầu của bài hợp lệ liền sau trong cùng tài liệu; không có thì khối cuối của tài liệu.
- Kết quả phải luôn thoả `đầu ≤ cuối` và nằm trọn một tài liệu.

Nguồn chỉ có một tài liệu thì giữ cách hiện tại (bỏ `blocks` sai).

**Lưu ý khi viết:** `callJson` chỉ có 2 lượt, và lỗi "soft" nào ném trước thì các kiểm sau nó không chạy. `value` trả về ở lượt cuối phải là dàn bài **đã làm sạch `blocks`**, kể cả khi lỗi được ném là lỗi ngôn ngữ hay trùng tên. Nên làm sạch trước rồi mới chạy các kiểm khác.

**Nên xem thêm (nhận xét từ đọc prompt, chưa đo):** `course-outline.system.md` vừa dặn "Follow the source's own order" vừa dặn "Go from easier to harder across modules and lessons". Câu sau có thể khiến model đảo thứ tự tài liệu. Đề nghị chỉ áp dụng nó khi không có `source_text`.

## Tiêu chí nghiệm thu

Thêm vào `test/moov-app-course-outline.test.ts`:

- [ ] Nguồn 3 tài liệu: không khối nào chứa dòng tên file hay vắt qua hai tài liệu.
- [ ] Nguồn 1 tài liệu (không có dòng tên): các khối y như trước khi sửa.
- [ ] Dòng `--- ghi chú ---` trong giáo trình không bị coi là ranh giới.
- [ ] Bài học vắt hai tài liệu: lượt 1 báo lỗi; lượt 2 vẫn sai thì `source_range` nằm trọn một tài liệu.
- [ ] Khối lệch thứ tự: lượt 1 báo lỗi; lượt 2 vẫn sai thì bài đó được điền `source_range` nằm giữa hai bài kề, đúng tài liệu.
- [ ] Nguồn nhiều tài liệu: không bài nào thiếu `source_range`, kể cả khi model bỏ trống `blocks`.
- [ ] Lỗi ngôn ngữ và lỗi khối cùng lúc: kết quả lượt cuối vẫn sạch khối sai.

Chạy thử với model thật:

- [ ] 3 file khác chủ đề rõ rệt, 3 chương: chương k chỉ có `source_range` trong file k.
- [ ] 3 file dài ngắn chênh nhau (ví dụ 10k, 40k, 20k ký tự), 6 chương: không chương nào lấy hai file, file nào cũng có chương.
