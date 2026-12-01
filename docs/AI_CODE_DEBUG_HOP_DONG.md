# AI Code Debugger: hợp đồng vào và ra cho ai-service

Tài liệu này mô tả endpoint mà `moovpark-ai-service` cần làm để tính năng "Nhờ AI tìm lỗi" của bài lập trình bằng chữ (`CODE_TEXT`, Python và JavaScript) chạy được. Phía moov-app đã làm xong và đang tắt (`ai.code_debug_enabled`). Endpoint có rồi thì bật được.

Code phía moov-app: `api/src/main/java/com/moovpark/moovapp/ai/internal/HttpAiGateway.java` (hàm `codeDebug`), `CodeDebugService.java`, `CodeLeaks.java`. Test khẳng định hợp đồng: `HttpAiGatewayTest`.

## Trả lời 5 câu hỏi của bên AI

Các câu 1, 2 và 5 là sự thật đọc từ code moov-app. Câu 3 và 4 là đề xuất, chờ chủ dự án chốt.

### 1. Trình duyệt chạy code bằng gì?

- **Python:** Pyodide `0.29.3`, tương ứng **Python 3.13.2**. Chạy trong Web Worker tạo từ Blob, bên trong iframe `sandbox="allow-scripts"`.
- **JavaScript:** **QuickJS-wasm** (`quickjs-emscripten 0.32.0`). Không phải Web Worker và không phải V8 hay Node. Hết giờ thì QuickJS tự ngắt đúng hạn.
- **Giới hạn chạy:**
  - Mỗi test chạy trong một namespace mới, không giữ trạng thái giữa các test.
  - Giờ chạy mỗi test bị kẹp trong khoảng 0,1 đến 10 giây (bài đặt 1 đến 10 giây).
  - Đầu ra tối đa 5.000 ký tự đầu.
  - JS có giới hạn bộ nhớ 32 MB và stack 512 KB.
- **Để AI chạy lời giải mẫu y hệt trình duyệt:** chạy cùng hai engine này (Pyodide 0.29.3 và QuickJS 0.32.0, hai gói npm ghim phiên bản) trong Node ở phía AI. Python hay JS cài sẵn trên máy sẽ khác ở chi tiết, ví dụ `console.log` và `readline` của JS là hàm do trình chạy tự thêm.
- Code chạy nằm ở `web/public/runner/runner.js`.

### 2. Đọc đầu vào thế nào?

- **JavaScript:** `readline()` trả từng dòng. Hết dữ liệu thì trả **`null`**. Chỉ có `console.log` để in. Không có `print`, `require`, `process`.
- **Python:** đã chạy thử với Pyodide 0.29.3 trong Node.
  - `input()` dùng được. Hết dữ liệu thì ném `EOFError`.
  - `sys.stdin.read()`, `sys.stdin.readline()` và `for line in sys.stdin` đều dùng được.
- **Cách tách dòng:** đầu vào được tách theo `\n` (chuẩn hoá `\r\n`), mỗi dòng nhận thêm một `\n` ở cuối. Nếu đầu vào kết thúc bằng `\n` thì có thêm một dòng rỗng, nên `sys.stdin.read()` trả thêm một `\n` thừa. Ví dụ `'a\nb\n'` thành `'a\nb\n\n'`. Khi so đầu ra, hệ thống chuẩn hoá kiểu xuống dòng, khoảng trắng cuối dòng và cuối đầu ra.
- **Thư viện chuẩn:**
  - Python chỉ có stdlib. `import numpy` báo lỗi vì không nạp gói ngoài.
  - Không có mạng: `urllib` bị ngắt kết nối.
  - Không có file thật, vì Python chạy trong wasm.

### 3. Chạy code do AI viết ở phía AI (đề xuất)

- Chạy trong tiến trình Node con, dùng chính Pyodide và QuickJS ở câu 1. Cách này không cần cài Python vào image của ai-service, chỉ cần Node và hai gói npm đã ghim phiên bản. Kết quả giống trình duyệt, nên bài AI báo đúng thì bấm "Chạy thử" cũng đúng.
- Thêm các lớp bảo vệ ngoài engine: không có biến môi trường, giới hạn thời gian và bộ nhớ cho tiến trình con, tiến trình chạy bằng người dùng không có quyền.
- Container chạy code riêng với `network: none` an toàn hơn nhưng phức tạp hơn, vì ai-service phải đưa code vào và nhận kết quả mà không có mạng (qua volume dùng chung hoặc `docker exec`).
- `infra/docker-compose.yml` của moov-app không chứa ai-service. ai-service nằm ở repo `moovpark-ai-service`, nên người deploy repo đó sửa docker-compose. Người đó chưa được xác định, cần chủ dự án chỉ định.
- **Cần chốt:** chọn tiến trình con trong image hay container riêng, và ai sửa compose trên server.

### 4. Xưởng App: rubric và Button, Label có sẵn

- Đúng như bên AI nói. Server đếm mọi loại thành phần có trong dự án của học sinh, chỉ bỏ `Screen` (`AppProjects.java`, dòng "Screen1 luôn có"). Học sinh bắt đầu từ dự án mẫu, nên Button và Label có sẵn trong mẫu được tính vào rubric và học sinh nhận điểm phần này mà không cần làm gì.
- Server không phân biệt thành phần học sinh tự thêm với thành phần có sẵn trong mẫu.
- **Đề xuất:** rubric chỉ đòi những thành phần không có trong màn hình khởi đầu, ví dụ một `Image` hay `TextBox` mà em phải tự thêm. Hoặc để màn hình khởi đầu chỉ có `Screen1`.
- **Cần chốt:** chủ dự án chọn một trong hai hướng.

### 5. API giải thích lỗi code (code/debug)

- Phía moov-app đã nối sẵn: app học sinh có nút "Nhờ AI tìm lỗi", moov-app gọi qua `AiGateway.codeDebug`. Tính năng đang **tắt** (`ai.code_debug_enabled`) cho tới khi ai-service có endpoint.
- Cần có endpoint trước khi bật tính năng ở production, tức trước go-live của giai đoạn 3.
- Request và response mong muốn nằm ở các mục dưới đây.

## Endpoint

`POST {base-url}/api/moov-app/code/debug`

Header:

| Header | Giá trị |
|---|---|
| `X-Api-Key` | khoá của Moov (cùng giá trị với `x-ai-service-key`) |
| `x-ai-service-key` | khoá của Moov |
| `X-Request-Id` | uuid của lượt, dùng để chống trùng |
| `Content-Type` | `application/json` |

Moov gọi qua HTTPS. Moov chờ tối đa 20 giây, nên ai-service nên tự cắt ở khoảng 15 giây.

## Request

```json
{
  "language": "python",
  "code": "a = int(input())\nprint(b)",
  "error": "NameError: name 'b' is not defined",
  "task": "Đọc một số nguyên a và in ra a nhân đôi.",
  "failedTests": []
}
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `language` | string | `"python"` hoặc `"javascript"` (chữ thường). Python là Pyodide 0.29.3, tương ứng Python 3.13.2. JavaScript chạy bằng QuickJS, chỉ có `console.log` và `readline()`. |
| `code` | string | Mã học sinh đang viết. Bắt buộc, không rỗng, tối đa 20.000 ký tự. Số dòng bắt đầu từ 1. |
| `error` | string | Thông báo lỗi lúc chạy, tối đa 2.000 ký tự. **Có thể rỗng** khi mã chạy được nhưng đầu ra sai. Khi chạy quá giờ, `error` là một câu tiếng Việt nói mã chạy quá lâu. |
| `task` | string | Đề bài dạng chữ (markdown), ghép từ các khối chữ của đề, ngăn cách bằng dòng trống. Có thể rỗng. |
| `failedTests` | array | Các test **không ẩn** học sinh đang trượt, tối đa 5 phần tử. Luôn có mặt, rỗng khi chưa có test nào trượt hoặc mã bị lỗi (lúc đó đã có `error`). |

Mỗi phần tử của `failedTests`:

```json
{ "input": "3\n4", "expected": "7", "actual": "34" }
```

| Trường | Ý nghĩa |
|---|---|
| `input` | Đầu vào của test (tối đa 2.000 ký tự). Học sinh vốn đã thấy. |
| `expected` | Đầu ra mong đợi (tối đa 2.000 ký tự). Học sinh vốn đã thấy ở test không ẩn. |
| `actual` | Đầu ra thật của mã học sinh, chưa chuẩn hoá, cắt còn tối đa 2.000 ký tự. |

Quy tắc: server Moov tự lấy `input` và `expected` từ đề bài, nên client không giả được. Test ẩn không bao giờ được gửi. Chỉ các test mã chạy xong mà đầu ra khác `expected` (sau khi chuẩn hoá xuống dòng và khoảng trắng cuối dòng) mới có mặt.

Đúng 5 trường trên, không có trường nào khác. **Không có lời giải mẫu** và không có dữ liệu cá nhân nào của học sinh hay trung tâm.

Lưu ý khi viết prompt:

- Python: `error` là phần cuối của traceback của Pyodide, tối đa 800 ký tự cuối. Số dòng trong traceback tính trên mã học sinh.
- JavaScript: `error` là `message` của lỗi QuickJS, tối đa 800 ký tự.
- Chỉ các test không ẩn đang trượt được gửi (`failedTests`). Test ẩn và các test đang đúng không được gửi.
- Request không có trường ngôn ngữ giao diện. Học sinh dùng tiếng Việt, nên `explanation` nên viết bằng tiếng Việt. Nếu cần trả theo ngôn ngữ khác thì báo để thêm trường `locale`.

## Response

```json
{
  "explanation": "Biến b chưa được khai báo ở đâu cả. Em đọc số vào biến a, nên dòng in ra cần dùng đúng tên biến đó.",
  "line": 2
}
```

| Trường | Kiểu | Quy tắc |
|---|---|---|
| `explanation` | string | Bắt buộc, không rỗng. Giải thích lỗi bằng lời. Dài quá 1.200 ký tự thì Moov cắt. |
| `line` | integer hoặc null | Dòng lỗi trong `code`, từ 1 trở lên. Không chỉ ra được thì để `null` hoặc bỏ trường. Giá trị 0, số âm hay không phải số nguyên thì Moov bỏ (coi là `null`). |

Thân phản hồi phải là một JSON object. Mọi thứ khác bị coi là `BAD_RESPONSE`. Trường lạ trong phản hồi (ví dụ `meta` với model và số token) được bỏ qua: Moov chỉ đọc `explanation` và `line`, và không lưu hay ghi log phần còn lại.

## Luật nội dung: chỉ giải thích, không đưa lời giải

Đây là quy tắc của dự án: AI không được lộ đáp án.

- AI chỉ được nói lỗi nằm ở đâu và vì sao. Gợi ý hướng sửa bằng lời là được. Không viết ra đoạn mã hoàn chỉnh giải bài.
- Moov kiểm tra ngay khi nhận phản hồi (`CodeLeaks`). Câu trả lời bị coi là lộ lời giải nếu chứa nguyên lời giải mẫu, hoặc chứa từ hai dòng đáng kể của lời giải mẫu (ít nhất một nửa số dòng đáng kể).
- Dòng có sẵn trong mã học sinh hay mã khởi đầu được phép trích lại, ví dụ để nói "dòng này sai".
- Câu trả lời bị chặn thì lượt đó thất bại và học sinh được hoàn credit. AI không nên tự sinh ra lời giải đầy đủ.

## Lỗi

ai-service trả HTTP lỗi thì Moov đọc mã lỗi từ thân JSON `{"error": {"code": "TEN_LOI"}}`. Mã chỉ gồm chữ HOA và gạch dưới, tối đa 40 ký tự. Các trường hợp khác:

| HTTP | Moov hiểu là |
|---|---|
| 402 | `NO_CREDIT` (Moov hết credit ở ai-service) |
| 401, 403 | `NOT_CONFIGURED` (sai khoá hay chưa cấu hình) |
| Lỗi khác có mã hợp lệ | dùng đúng mã đó |
| Lỗi khác, không có mã | `UPSTREAM_ERROR` |
| Thân không phải JSON object | `BAD_RESPONSE` |
| Thiếu `explanation` hoặc rỗng | lỗi, hoàn credit |

Mọi lỗi đều làm lượt thất bại và học sinh được hoàn credit. Moov không đưa thân phản hồi lỗi vào nhật ký, vì thân có thể chứa mã của học sinh.

## Trùng lặp và quyền riêng tư

- Cùng `X-Request-Id` gửi lại: Moov không gọi lại AI nếu lượt trước đã xong, nên AI không cần xử lý trùng, nhưng nên idempotent theo `X-Request-Id` nếu tiện.
- Mã của học sinh chỉ đi tới ai-service. Đề nghị không lưu `code` và `error` vào nhật ký, vì mã học sinh gõ có thể chứa tên hay số điện thoại em tự nhập.

## Luồng tổng thể (để biết vì sao có các giới hạn)

1. Học sinh bấm "Nhờ AI tìm lỗi" trong bài lập trình bằng chữ. App gọi `POST /api/student/courses/{courseId}/activities/{activityId}/debug` với `{requestId, code, error, failedTests}`. `failedTests` chỉ có mã test và đầu ra thật; Moov tự tra đầu vào và đầu ra mong đợi.
2. Moov kiểm tra khoá học còn hạn, bài đúng loại `CODE_TEXT` và không nằm trong đề thi, phụ huynh cho phép, hạn mức, rồi trừ `ai.cost_code_debug` credit (mặc định 2).
3. Moov gọi endpoint trong tài liệu này, kiểm tra lộ lời giải, rồi trả cho app `{requestId, explanation, line, balance}`.

## Ví dụ Python và JavaScript

```json
{ "language": "javascript", "code": "const n = Number(readline());\nconsole.log(n + 2)", "error": "", "task": "Đọc số n, in ra n nhân đôi, mỗi lần một dòng.", "failedTests": [ { "input": "5", "expected": "10", "actual": "7" } ] }
```

Ở ví dụ này `error` rỗng nghĩa là mã chạy được nhưng đầu ra sai. `failedTests` cho biết test nào sai và sai thế nào, nên AI nên dựa vào đó cùng `task` để chỉ chỗ sai.
