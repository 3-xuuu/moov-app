# jr-build

Bản port ScratchJr gốc ("Sân khấu Bé", loại bài `BLOCK_JR`). Xem plan GĐ3 mục 4.11 và `docs/MOOV_APP_NHOM_10_CHI_TIET.md` mục J. Gồm J0 (bộ hình riêng của Moov) và phần dựng của J2; phần web ở `web/src/features/activities/jr/`, `web/jr.lock.json`, `web/scripts/copy-jr.mjs` (chép vào `web/public/jr/<phiên bản>/`).

- Nguồn: `scratchfoundation/scratchjr` (BSD-3-Clause), commit ghim `ff15b0f5f0eb404c87a7554e43e18992f50bd32d` (biến `SHA` ở `build.sh`; bản 1.2.0).
- Tên người dùng thấy: "Sân khấu Bé". Không còn tên ScratchJr, logo hay hình Scratch Cat trên màn (`art/verify-dist.mjs` kiểm).

## Cấu trúc

| Thư mục/tệp | Là gì |
|---|---|
| `build.sh` | Kéo đúng commit ghim vào `work/`, áp `patches/`, chép `files/`, dựng bộ hình (`art/`), `npm ci --ignore-scripts`, webpack (`NODE_OPTIONS=--openssl-legacy-provider`), lắp `dist/jr/`, kiểm, gói. Cần mạng (GitHub, npm), Node 20+; khoảng 2 phút lần đầu, vài chục giây khi `node_modules` còn. |
| `patches/*.patch` | Sửa tệp có sẵn của ScratchJr (`git apply`). Xem bảng dưới. |
| `files/` | Tệp thêm, chép nguyên vào cây ScratchJr: `settings.json` (thay bản gốc), `moov-jr-shim.js`, `moov-jr-loader.js`, logo SVG. |
| `art/` | Bộ hình và âm thanh gốc của Moov (nguồn SVG, `manifest.json`, `gen-sounds.mjs`, `build-art.mjs`, `i18n/vi.base.json`, `LICENSE-ART.md`). |
| `NOTICE.txt` | Thông báo giấy phép đi kèm bản phân phối (chép vào `dist/jr/`). |
| `test/` | `run-check.cjs` (Playwright), `parent.html`, `serve.py`, `inspect-project.sh` (JrInspector thật), `android-touch-check.cjs`. |
| `work/`, `dist/` | Thư mục dựng, không vào git. |

```bash
bash tools/jr-build/build.sh
node tools/jr-build/test/run-check.cjs tools/jr-build/dist/jr chromium /tmp/jr-shots   # hoặc webkit; thoát khác 0 khi sai
node tools/jr-build/art/build-art.mjs --check                                          # chỉ kiểm bộ hình, không dựng
```

Kết quả: `dist/jr/` (sẵn sàng chép vào `web/public/jr/`) và `dist/jr-<phiên bản>.tar.gz`; `<phiên bản>` là 7 ký tự đầu của commit cộng 8 ký tự băm của `build.sh`, `patches/`, `files/` và `art/` (README không tính). Biến `JR_REPO` đổi nơi clone (chỉ để thử).

## Patch của Moov

| Patch | Làm gì |
|---|---|
| `0001-moov-editor-only` | `app.js` chỉ còn trang soạn (bỏ lobby, trang nhà, trợ giúp, cài đặt, phụ huynh, câu hỏi ngôn ngữ, video giới thiệu, màn trợ giúp `inapp`); `editor.html` đổi tiêu đề, `lang="vi"`, nạp shim rồi bộ nạp trước bundle. |
| `0002-moov-library-sounds` | Hình thu nhỏ trong bộ chọn lấy thẳng từ SVG (bản gốc dùng `pnglibrary/` dựng sẵn, không có trong repo); `media.json` mang theo `sounds` của từng nhân vật và nhân vật mới có đúng những âm thanh đó (`pop.mp3` gốc thành `moov-pop.wav`); hộp thông tin dự án chạy được khi không có phần chia sẻ. |
| `0003-moov-fonts-logo` | Roboto cộng chuỗi phông hệ thống (Verdana không kèm: 404; Roboto kèm chỉ có tập con latin nên chữ Việt có dấu rơi xuống phông hệ thống); logo thành `moov-logo.svg` ("Sân khấu Bé" trắng; ngôn ngữ khác xem dưới). |
| `0004-moov-locales` | Dữ liệu vùng cho `intl` và `intl-messageformat` của đúng 6 ngôn ngữ (vi, en, zh giản thể, fr, es, id); ngôn ngữ lấy từ `window.MoovJr.lang` (trang cha chọn), không theo trình duyệt hay cookie. |
| `0005-moov-exit-present-loading` | Nút nhà lưu rồi báo `jr-exit` cho trang cha (không điều hướng); chế độ chỉ chơi vào thẳng toàn màn hình; màn nạp có chữ "Sân khấu Bé". |
| `0006-moov-no-eval-no-inline` | CSP của `/jr/` (web) không có `unsafe-eval` hay `unsafe-inline`: bỏ script inline `window.scratchJrPage` của `editor.html` (shim đặt thay) và thay `eval` của `lib.js` `preprocess` (biểu thức `${...}` trong CSS) bằng bộ tính chỉ nhận năm dạng có trong `css/*.css` (`css_vh(n)`, `css_vw(n)`, `n * scaleMultiplier`, `[-]scaleMultiplier`, `Math.max(n, Math.ceil(n * scaleMultiplier))`); dạng khác ném lỗi. |

Ngôn ngữ (B29 L8): trang cha gửi `opts.lang` trong `jr-init`. Không gửi (web cũ) thì tiếng Việt; giá trị lạ thì tiếng Anh; gói cũ bỏ qua `lang` nên web mới vẫn chạy (tiếng Việt). Chuỗi giao diện ở `art/i18n/<vi|en|zh|fr|es|id>.base.json` (ghi chú của khối, tên mặc định, "Đang lưu..."); tên nhân vật và nền (tiếng Anh, dùng chung) sinh từ `art/manifest.json`; `build-art.mjs` ghi `localizations/<ngôn ngữ>.json`. Logo và màn nạp: `files/editions/free/src/assets/moov-{logo,loading}[-<ngôn ngữ>].svg` (vi không có đuôi). Tên trình soạn và tên dự án mặc định ở `moov-jr-loader.js`. Chữ Trung dùng phông hệ thống (không kèm phông CJK). `verify-dist.mjs` báo lỗi nếu thiếu ngôn ngữ, lệch khoá hay lệch biến `{...}` so với `vi.json`.

## Bộ hình (J0)

Mọi hình và âm thanh là tác phẩm gốc của Moov, xem `art/LICENSE-ART.md` (không quét, không AI, không nguồn lạ).

- 64 nhân vật (`art/src/characters/*.svg`): Mèo, Chó, Thỏ, Ếch, Cá, Vịt, Heo, Gấu, Bé gái, Bé trai, Rô-bốt, Tên lửa, Ô tô, Quả bóng, Ngôi sao, Cây, Sư tử, Voi, Cánh cụt, Cú, Bướm, Ong, Rùa, Cá heo, Khủng long, Kỳ lân, Công chúa, Hiệp sĩ, Phù thuỷ, Người ngoài hành tinh, Hành tinh, Mây, Ngựa, Bò sữa, Cừu, Khỉ, Hổ, Gấu trúc, Cáo, Hươu, Sóc, Nhím, Dơi, Cá mập, Bạch tuộc, Cua, Cá ngựa, Cá sấu, Rắn, Ốc sên, Bọ rùa, Nhện, Rồng, Tiên, Cướp biển, Phi hành gia, Đầu bếp, Bác sĩ, Nhà thám hiểm, Hoạ sĩ, Tàu hoả, Thuyền, Máy bay, Xe đạp. Phẳng, viền xanh đen 3px, màu tương phản cao. Mỗi nhân vật chỉ một hình: ScratchJr không có khối đổi trang phục (chỉ có "vẽ lại" bằng trình vẽ), nên không có biến thể.
- 32 nền 480x360 (`art/src/backgrounds/*.svg`): Trống (trắng), Đồng quê, Trong nhà, Bãi biển, Vũ trụ, Khu rừng, Thành phố, Sân chơi, Sa mạc, Tuyết, Dưới biển, Mặt trăng, Lâu đài, Rừng nhiệt đới, Phố đêm, Cầu vồng, Lớp học, Thư viện, Nhà bếp, Phòng ngủ, Vườn hoa, Núi cao, Bờ sông, Đảo nhỏ, Đồng cỏ, Hang động, Núi lửa, Sân vận động, Nhà ga, Bến cảng, Phòng thí nghiệm, Hoàng hôn.
- 40 âm thanh `moov-*.wav` (pop, boing, ding, whoosh, cheer, laser, beep, drum, honk, bubble, bell, chime, clap, click, coin, fanfare, jump, meow, splash, powerup, tada, alarm, buzz, tick, boom, twinkle, flute, guitar, piano, xylophone, whistle, rain, wind, thunder, siren, sparkle, bloop, swoosh, bird, robot), WAV 16 bit, 22050 Hz, tổng hợp bằng toán trong `gen-sounds.mjs` (cùng phiên bản Node thì ra cùng kết quả; giữa các phiên bản Node khác nhau không bảo đảm giống từng byte vì Math.sin/exp không chuẩn hoá tới từng bit: `build-art.mjs` in sha256 của từng WAV ra log dựng để đối chiếu, nên dựng bản phát hành bằng một phiên bản Node cố định, hiện dựng thử với Node 22). Mỗi nhân vật mặc định có `moov-pop.wav` cộng hai tiếng hợp tính, hiện thành 3 khối phát âm trong nhóm xanh lá.
- Tên tệp thư viện là `moov-<tên>.svg` (khớp mẫu `LIBRARY_NAME` của `JrInspector`: dự án chỉ ghi tên, không chép hình vào `files`).
- Ràng buộc của ScratchJr với SVG (bộ vẽ lại `SVG2Canvas.js` đọc từng phần tử, không kế thừa): chỉ thẻ `path ellipse circle rect polygon polyline line`, lệnh đường `M L H V C S Q T Z` (không cung `A`), không `transform`, `defs`, gradient, `clipPath`, `opacity`, `text`, `style`, `class`. `art/svg-flatten.mjs` kiểm những điều này, trải `fill/stroke` từ `<svg>/<g>` xuống từng hình và gói trong `<g id="<tên tệp>">`. Nên nguồn viết gọn (thuộc tính ở `<svg>`), tệp ra đầy đủ.
- `<rect rx>` được đổi thành `path` có góc bo (trước 25/12 `rx` bị bỏ mà không báo nên góc bo ra góc vuông); thuộc tính nào bộ vẽ không dùng được thì `svg-flatten.mjs` báo lỗi. Soi hình thì soi bản đã chuẩn hoá, không soi tệp nguồn.
- Nhân vật nhìn nghiêng thì quay mặt sang PHẢI (khối "tiến" đi sang phải). Sửa hình thì giữ nguyên `viewBox`: dự án đã lưu chỉ ghi tên tệp và kích thước, đổi cỡ là hình bị méo.
- Thêm nhân vật hay nền: bỏ SVG vào `art/src/...`, thêm một dòng vào `art/manifest.json`, chạy `node art/build-art.mjs --check`. Sân khấu Khối dùng chung bộ hình: sửa xong chạy cả `node tools/stage-build/sync-art.mjs` rồi dựng lại CẢ HAI gói.

## Hợp đồng với trang cha (J2)

`dist/jr/editor.html` là trang DUY NHẤT (không có `index.html`, `home.html`). Chạy trong `<iframe sandbox="allow-scripts">` (origin mờ). Máy chủ `/jr/` PHẢI trả `Access-Control-Allow-Origin: *` (ảnh `crossOrigin` từ origin mờ) và CSP `script-src 'self'` không `unsafe-eval`, không `unsafe-inline` (giá trị ở `web/next.config.mjs`; `test/serve.py` trả cùng giá trị, đổi một nơi thì đổi cả hai). Giao thức `postMessage` ghi ở đầu `files/editions/free/src/moov-jr-loader.js`; mẫu trang cha ở `test/parent.html`:

- con → cha `jr-ready {sid}` (lặp mỗi giây tới khi cha trả lời); cha → con `jr-init {sid, state, opts}`; `opts = {mode: 'edit'|'look', home: boolean, lang?: string}`.
- con → cha `jr-loaded {sid}` khi trình soạn đã nạp xong dự án (shim nhận `AndroidInterface.notifyEditorDoneLoading` của `Project.js`): các lần ghi trước đó và ngay sau đó là trình soạn tự ghi lúc mở.
- con → cha `jr-save {sid, state}` sau mỗi câu lệnh ghi (cha chỉ nhận `sid` mới nhất; con tự lưu mỗi 8 giây khi có thay đổi). `state = {tables:{projects,usershapes,userbkgs}, seq, files, cookies}`.
- cha → con `jr-flush {sid, id}`: lưu ngay; con trả `jr-flushed {sid, id}` sau khi đã gửi `jr-save`. Dùng trước khi nộp bài.
- con → cha `jr-exit {sid}`: em bấm nút nhà (đã lưu, trình soạn vẫn mở). `home:false` giấu nút.
- Dự án mở là dự án chưa xoá, `mtime` mới nhất trong `state`; `state` rỗng thì tạo "Dự án 1" trống (nhân vật Mèo mặc định). Dự án mẫu của giáo viên: cha đặt sẵn một hàng `projects` có `json` ở `state` trước `jr-init`.
- `mode:'look'` (điện thoại: chỉ chơi, không soạn): trình soạn vào thẳng toàn màn hình, sân khấu rộng vừa khung, chỉ còn cờ xanh và chuyển trang. Soạn cần khung rộng từ 768 css px: trang J2 tự quyết (trình soạn bố trí cho 4:3; khung hẹp bị cắt).
- Xuất dự án cho máy chủ (`moov-jr v1`, `JrInspector`): `{v:1, project: JSON.parse(row.json), files}` với `files` CHỈ gồm tệp mà `project` tham chiếu (tên 32 chữ số hex, hình em tự vẽ). `state.files` còn chứa hình thu nhỏ `<id>_<md5>.png` của dự án: KHÔNG đưa vào (JrInspector từ chối tên đó). Hình thư viện không bao giờ nằm trong `state.files` (shim bỏ qua `duplicateAsset` của `svglibrary/`); `run-check.cjs` dựng đúng dạng này và chạy `JrInspector` thật trên nó.
- Thu âm và camera tắt (`io_getsettings` trả `NO`).

## Kiểm (`test/run-check.cjs`)

Chromium và WebKit (Playwright của `web/`): mở thẳng dự án gài sẵn không qua lobby; không chữ ScratchJr, không phần tử lobby; không yêu cầu mạng lỗi, không `pageerror` (máy chủ thử trả CSP của bản thật nên vi phạm CSP là lỗi); bộ chọn có đủ nhân vật và nền theo `art/manifest.json` (nguồn duy nhất: kiểm tra, `settings.json` `defaultSprite` và `verify-dist` đều đọc từ đó), ảnh tải được; chọn Chó, đổi nền; hộp thông tin dự án; `jr-flush`; nạp lại iframe vẫn còn dự án; cờ xanh chạy (x 240 → 432) và khối phát âm tải được WAV; nút nhà gửi `jr-exit`; `mode:'look'` ở khung 390x844; `JrInspector` thật chấp nhận dự án xuất ra (`test/inspect-project.sh` thoát 3 khi thiếu java/javac hay bộ jar Jackson cùng phiên bản trong cache Gradle (`GRADLE_USER_HOME` hoặc `JACKSON_DIR`): chỉ mã 3 được bỏ qua, mọi lỗi khác là FAIL; đặt `JR_REQUIRE_JAVA=1` để thiếu công cụ cũng là FAIL). Ảnh chụp lưu vào thư mục thứ ba. Chưa kiểm: iPad Safari và máy tính bảng Android thật, âm thanh nghe được, offline (J3 cache khung `/jr/` ở service worker; bundle chỉ có cache HTTP, mất mạng hẳn thì chưa mở được), xoay dọc ở chế độ soạn. 

### Máy tính bảng Android giả lập (cảm ứng thật)
`test/android-touch-check.cjs` chạy trên Chrome Android của AVD tablet (`moovtab`, 2560x1600 @320dpi): kéo khối cờ xanh và khối "tiến" bằng `adb swipe`, bấm cờ xanh, bấm nhà, đọc kết quả qua CDP; toạ độ lấy từ DOM. Các bước dựng AVD và biến môi trường (`PLAYWRIGHT_DIR`, `ADB`, `CDP_URL`, `CHROME_TOP_PX`) ở đầu file. Lưu ý: nếu máy có `ANDROID_HOME` trỏ SDK khác thì emulator báo "Broken AVD system path": đặt cả `ANDROID_HOME` và `ANDROID_SDK_ROOT` về SDK chứa system image. Lần chạy này bắt được lỗi thật mà Playwright trên máy tính không thấy: trình soạn khởi động HAI lần khi trang tải chậm (giao diện nhân đôi, lưới chồng sân khấu), do bộ nạp gọi `window.onload()` tay dù trình duyệt chưa bắn sự kiện `load`; đã sửa (`moov-jr-loader.js` chỉ gọi tay khi `document.readyState === 'complete'`) và kịch bản kiểm đúng một nút nhà. Chưa thay được iPad Safari.

## Cỡ gói

`dist/jr`: 7,0 MB chưa nén, `jr-*.tar.gz` khoảng 3,5 MB (ngân sách 5 MiB gzip, `build.sh` dừng nếu vượt). Trong đó `app.bundle.js` 642 KiB (gzip 160 KB), `assets/paint` 3,1 MB và `assets/ui` 1,7 MB (PNG/SVG của trình vẽ và giao diện), bộ hình riêng của Moov: SVG 40 KB, WAV 231 KB. Đã bỏ video giới thiệu (12 MB), màn lobby, trợ giúp và các ngôn ngữ khác.

## Dựng và bản dựng

- Phiên bản = 7 ký tự đầu commit + 8 ký tự băm của `build.sh`, `NOTICE.txt`, `patches/`, `files/`, `art/` (README và `test/` không tính). `build.sh` đặt lại `origin` của `work/` mỗi lần dựng; `dist/jr/moov-jr.json` ghi `upstream.url` là địa chỉ GitHub của ScratchJr, trừ khi đặt `JR_REPO` (khi đó là giá trị đó và `"override": true`).
- Gói `.tar.gz` ghi ra tên tạm, kiểm 5 MiB rồi mới thay gói cũ: vượt ngân sách thì dừng và không để gói nào vượt trong `dist/`.
- `verify-dist.mjs` còn kiểm: `defaultSprite` và âm thanh mặc định (`moov-pop.wav`, ghi cứng trong `patches/0002`) khớp `art/manifest.json`; không còn logo và màn nạp của bản gốc (`pinfologo.png`, `loading.png`, `fliplogo2.svg`, build.sh xoá chúng), mọi tệp tên có "logo" ngoài danh sách cho phép là lỗi.
- `verify-dist.mjs` cũng fail khi trang HTML có script inline hay thuộc tính `on*=`, hoặc `app.bundle.js` còn `eval(` (CSP của `/jr/`).
- Sau khi dựng: ghi `version` và `sha256` (in ở cuối log) vào `web/jr.lock.json`, `url` là `https://storage.googleapis.com/moov-app-public/jr/jr-<phiên bản>.tar.gz`; tải gói lên đúng `url` đó TRƯỚC khi build image prod (`JR_REQUIRED=1`).
- Âm thanh tổng hợp bằng số thực của Node: dựng bản phát hành bằng một phiên bản Node cố định (đã dựng với Node 22); `build-art.mjs` in sha256 của từng WAV ra log dựng.

## Giấy phép

BSD 3-Clause của ScratchJr buộc giữ nguyên thông báo bản quyền khi phân phối nhị phân: `dist/jr/LICENSE-ScratchJr.txt` là bản chép nguyên văn `LICENSE` của commit ghim ("Copyright (c) 2016, Massachusetts Institute of Technology. All rights reserved."), `NOTICE.txt` liệt kê thêm intl (MIT), intl-messageformat (BSD-3), snapsvg (Apache-2.0), Roboto (Apache-2.0, `assets/fonts/LICENSE.txt`) và nêu rõ phần Moov đã sửa. Nhãn hiệu: không dùng tên và hình Scratch Cat, Gobo, Pico, Nano, Tera, Giga (`TRADEMARK` của ScratchJr); trang giấy phép trong app (J3, `web/src/features/activities/jr/JrLicense.tsx`) hiện đoạn bản quyền trên nguyên văn và link hai file này.
