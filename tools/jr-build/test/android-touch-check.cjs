/* Kiểm "Sân khấu Bé" trên Chrome Android THẬT (tablet giả lập) bằng cảm ứng thật của adb, đọc trạng thái qua CDP.
 * Luồng: trang cha (parent.html?auto=1) mở thẳng vào dự án trống -> kéo khối cờ xanh và khối "tiến" vào vùng script bằng adb swipe ->
 * bấm cờ xanh, nhân vật phải đi -> bấm nút nhà (lưu, jr-exit) -> trang cha giữ dự án đã lưu có đúng 2 khối. Toạ độ tính từ DOM, không ghi cứng.
 * Chuẩn bị (xem ghi chú trong README: "Máy tính bảng Android giả lập"):
 *   export ANDROID_HOME=$SDK ANDROID_SDK_ROOT=$SDK     # ANDROID_HOME đặt sai sẽ làm emulator báo "Broken AVD system path"
 *   $SDK/emulator/emulator -avd moovtab -no-window -no-audio -gpu swiftshader_indirect -no-snapshot &
 *   adb root; adb shell "echo 'chrome --disable-fre --no-first-run' > /data/local/tmp/chrome-command-line"
 *   python3 test/serve.py dist/jr 18765 &
 *   adb shell am start -a android.intent.action.VIEW -d 'http://10.0.2.2:18765/parent.html?auto=1' com.android.chrome
 *   adb forward tcp:9222 localabstract:chrome_devtools_remote
 *   node test/android-touch-check.cjs
 * Biến môi trường: PLAYWRIGHT_DIR (mặc định web/node_modules/playwright cạnh kho), ADB (mặc định $ANDROID_SDK_ROOT/platform-tools/adb, rồi `adb` trong PATH),
 *   CDP_URL (mặc định http://127.0.0.1:9222), CHROME_TOP_PX (chiều cao thanh Chrome phía trên khung nhìn, tính bằng điểm ảnh thật; mặc định 242 cho AVD pixel_tablet 2560x1600).
 * Không có đường dẫn riêng của máy nào trong file này. Thoát 0 nếu mọi kiểm tra đúng, 1 nếu sai (in "FAIL: ..."). */
const path = require('path');
const fs = require('fs');
const { execFileSync } = require('child_process');
const pw = require(process.env.PLAYWRIGHT_DIR || path.resolve(__dirname, '../../../web/node_modules/playwright'));
const sdkAdb = process.env.ANDROID_SDK_ROOT ? path.join(process.env.ANDROID_SDK_ROOT, 'platform-tools', 'adb') : '';
const ADB = process.env.ADB || (sdkAdb && fs.existsSync(sdkAdb) ? sdkAdb : 'adb');
const TOP = Number(process.env.CHROME_TOP_PX || 242);
const adb = (...a) => execFileSync(ADB, a, { stdio: 'pipe' });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let failed = false;
const fail = (m) => { console.error('FAIL: ' + m); failed = true; };

(async () => {
  const browser = await pw.chromium.connectOverCDP(process.env.CDP_URL || 'http://127.0.0.1:9222');
  let page;
  for (const p of browser.contexts().flatMap((c) => c.pages())) {
    if (p.url().includes('parent.html') && p.frames().some((f) => f.url().includes('editor.html'))) page = p;
  }
  if (!page) throw new Error('không thấy tab đang hiện parent.html với iframe editor');
  const frame = () => page.frames().find((f) => f !== page.mainFrame());
  const dpr = await page.evaluate(() => devicePixelRatio);
  // Toạ độ giữa của phần tử (css px trong khung) -> điểm ảnh màn hình thật
  const centerOf = async (expr) => {
    const r = await frame().evaluate((e) => { const el = eval(e); const b = el.getBoundingClientRect(); return { x: b.x + b.width / 2, y: b.y + b.height / 2 }; }, expr);
    return { x: Math.round(r.x * dpr), y: Math.round(r.y * dpr + TOP) };
  };
  const tap = async (expr) => { const c = await centerOf(expr); adb('shell', 'input', 'tap', String(c.x), String(c.y)); };
  const drag = async (fromExpr, to) => {
    const c = await centerOf(fromExpr);
    adb('shell', 'input', 'swipe', String(c.x), String(c.y), String(Math.round(to.x * dpr)), String(Math.round(to.y * dpr + TOP)), '700');
  };
  const probe = () => frame().evaluate(() => {
    const e = document.getElementById(ScratchJr.stage.currentPage.currentSpriteName);
    return { x: e.owner.xcoor, tops: ScratchJr.getActiveScript().owner.gettopblocks().length, origin: window.origin, flipme: document.querySelectorAll('.flipme').length };
  });

  const before = await probe(); console.log('trước', JSON.stringify(before));
  if (before.flipme !== 1) fail(`phải có đúng 1 nút nhà, có ${before.flipme} (trình soạn bị khởi động hai lần?)`);
  if (before.origin !== 'null') fail('iframe phải có origin mờ, đang là ' + before.origin);

  // 1) nhóm khối vàng (đầu tiên) -> kéo khối cờ xanh vào vùng script; 2) nhóm xanh dương -> kéo "tiến" nối vào đuôi
  // #selectors: phần tử đầu là nền, nhóm n (0 vàng, 1 xanh dương...) là childNodes[n + 1] (như Palette.selectCategory của ScratchJr)
  const cat = (n) => `document.getElementById('selectors').childNodes[${n + 1}]`;
  const pickCat = async (n) => {
    await tap(cat(n));
    await frame().waitForFunction((i) => document.getElementById('selectors').childNodes[i + 1].childNodes[1].style.visibility === 'visible', n, { timeout: 8000 });
    await sleep(500);
  };
  const blocks = "document.querySelectorAll('#palette > div')";
  const types = () => frame().evaluate(() => ScratchJr.getActiveScript().owner.gettopblocks().map((t) => t.blocktype));
  await frame().waitForFunction(() => document.querySelectorAll('#palette > div').length > 0 && document.querySelectorAll('#selectors > div').length >= 6);
  await sleep(2000);
  for (let i = 0; i < 3; i++) {   // máy giả lập chậm: nếu lần kéo đầu rơi vào lúc bảng khối chưa kịp đổi nhóm thì thử lại
    await pickCat(0);
    await drag(`${blocks}[0]`, { x: 150, y: 560 }); await sleep(1500);
    const t = await types();
    if (t.includes('onflag')) break;
    if (t.length) { fail('kéo từ nhóm vàng ra khối không phải cờ xanh: ' + t.join(',')); break; }
  }
  // Thả khối "tiến" gần đuôi khối cờ xanh, rồi chỉnh bằng cảm ứng thật dựa trên vị trí đo được trong DOM (ScratchJr chỉ nối khi mép hai khối gần nhau)
  const rects = () => frame().evaluate(() => {
    const out = {};
    for (const t of ScratchJr.getActiveScript().owner.gettopblocks()) { const r = t.div.getBoundingClientRect(); out[t.blocktype] = { left: r.left, right: r.right, cy: r.y + r.height / 2, cx: r.x + r.width / 2 }; }
    return out;
  });
  await pickCat(1);
  let r = await rects();
  await drag(`${blocks}[0]`, { x: r.onflag.right + 30, y: r.onflag.cy }); await sleep(1500);
  for (let i = 0; i < 3; i++) {
    r = await rects();
    if (!r.forward || !r.onflag) break;   // đã nối (chỉ còn một dải)
    console.log('chỉnh lần', i + 1, JSON.stringify(r));
    adb('shell', 'input', 'swipe', String(Math.round(r.forward.cx * dpr)), String(Math.round(r.forward.cy * dpr + TOP)),
      String(Math.round((r.forward.cx + (r.onflag.right - r.forward.left) + 4) * dpr)), String(Math.round((r.onflag.cy) * dpr + TOP)), '700');
    await sleep(1500);
  }
  const built = await frame().evaluate(() => ({ tops: ScratchJr.getActiveScript().owner.gettopblocks().length }));
  console.log('đã kéo', JSON.stringify(built));
  if (built.tops !== 1) fail(`khối "tiến" phải nối vào khối cờ xanh (chỉ còn 1 dải), đang có ${built.tops} dải`);
  const sh = await probe();
  if (sh.tops < 1) fail('kéo khối vào vùng script không thành (không có khối đầu nào)');

  await tap('document.getElementById("go")'); await sleep(5000);
  const after = await probe(); console.log('sau cờ', JSON.stringify(after));
  if (!(after.x > before.x)) fail(`cờ xanh phải làm nhân vật đi (x ${before.x} -> ${after.x})`);

  await tap('document.querySelector(".flipme")'); await sleep(8000);   // về nhà: lưu + jr-exit
  const exits = await page.evaluate(() => window.exits);
  const proj = await page.evaluate(() => state.tables.projects.length);
  console.log('dự án ở trang cha', proj, 'jr-exit', exits);
  if (proj < 1) fail('trang cha không giữ dự án sau khi bấm nhà');
  if (!(exits >= 1)) fail('nút nhà phải gửi jr-exit cho trang cha');
  const saved = await page.evaluate(() => { const pg = JSON.parse(state.tables.projects[0].json)['page 1']; return pg[pg.sprites[0]].scripts; });
  console.log('script đã lưu', JSON.stringify(saved));
  const ops = JSON.stringify(saved || []);
  if (!/onflag/.test(ops) || !/forward/.test(ops)) fail('script đã lưu phải có onflag và forward: ' + ops);
  await browser.close();
  if (failed) process.exit(1);
  console.log('OK android: cảm ứng thật kéo khối, chạy cờ xanh, về nhà lưu được');
})().catch((e) => { console.error('LỖI', e.message); process.exit(1); });
