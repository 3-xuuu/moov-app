/* Kiểm ScratchJr trên Chrome Android THẬT (tablet giả lập) bằng cảm ứng thật của adb, đọc trạng thái qua CDP.
 * Chuẩn bị (8/12, tablet 2560x1600 @320dpi = 1280x800 dp):
 *   ANDROID_SDK_ROOT=/data/android-sdk avdmanager create avd -n moovtab -k "system-images;android-35;google_apis;x86_64" -d pixel_tablet
 *   (máy ít ổ đĩa: thêm `disk.dataPartition.size=4G` vào config.ini của AVD), emulator -avd moovtab -no-window -no-audio -gpu swiftshader_indirect
 *   adb root; echo 'chrome --disable-fre --no-first-run' > /data/local/tmp/chrome-command-line
 *   python3 serve.py <site> 18765; adb shell am start -a android.intent.action.VIEW -d http://10.0.2.2:18765/parent.html com.android.chrome
 *   adb forward tcp:9222 localabstract:chrome_devtools_remote
 * Trước script: bấm "+" (tạo dự án), chọn nhóm khối vàng rồi kéo cờ xanh, chọn nhóm xanh dương rồi kéo "tiến" nối vào (adb shell input swipe).
 * Toạ độ cứng theo ảnh chụp 2560x1600 của AVD trên: sửa nếu đổi kích cỡ. Script bấm cờ xanh, kiểm sprite đã đi, về nhà (lưu) và kiểm trang cha giữ dự án. */
const { execSync } = require('child_process');
const pw = require('/data/projects/source/moovpark/moov-app/web/node_modules/playwright');
const ADB = '/data/android-sdk/platform-tools/adb';
const tap = (x, y) => execSync(`${ADB} shell input tap ${x} ${y}`);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
(async () => {
  const browser = await pw.chromium.connectOverCDP('http://127.0.0.1:9222');
  let page;
  for (const p of browser.contexts().flatMap((c) => c.pages())) {
    if (p.url().includes('parent.html') && p.frames().some((f) => f.url().includes('editor.html'))) page = p;
  }
  if (!page) throw new Error('không thấy tab đang hiện');
  const frame = () => page.frames().find((f) => f !== page.mainFrame());
  const probe = () => frame().evaluate(() => {
    const e = document.getElementById(ScratchJr.stage.currentPage.currentSpriteName);
    return { x: e.owner.xcoor, tops: ScratchJr.getActiveScript().owner.gettopblocks().length, origin: window.origin };
  });
  const before = await probe(); console.log('trước', JSON.stringify(before));
  tap(1489, 310); await sleep(5000);                      // cờ xanh
  console.log('sau cờ', JSON.stringify(await probe()));
  tap(424, 310); await sleep(8000);                       // về nhà: lưu
  console.log('dự án ở trang cha', await page.evaluate(() => state.tables.projects.length));
  const saved = await page.evaluate(() => JSON.parse(state.tables.projects[0].json)['page 1']['Star 1'] || JSON.parse(state.tables.projects[0].json)['page 1']);
  console.log('script đã lưu', JSON.stringify(saved.scripts || Object.keys(saved)));
  await page.evaluate(() => { f.src = f.src; }); await sleep(8000);   // nạp lại iframe
  await browser.close();
})().catch((e) => { console.error('LỖI', e.message); process.exit(1); });
