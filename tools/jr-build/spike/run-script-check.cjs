/* Kiểm bằng Playwright: ScratchJr chạy khối trong iframe sandbox, state nằm ở trang cha.
 * Dùng: node run-script-check.cjs <thư mục site từ assemble-site.sh> [chromium|webkit]
 * Thoát 0 nếu: dự án được lưu ở trang cha; sau khi nạp lại iframe, script nối sẵn (cờ xanh, tiến 4, tiến 4) chạy và
 * sprite đi từ x=240 tới x=432 (2 khối × 4 bước × 24). Thoát 1 nếu sai. */
const path = require('path');
const { spawn } = require('child_process');
const pw = require(path.resolve(__dirname, '../../../web/node_modules/playwright'));

const site = process.argv[2];
const engine = process.argv[3] || 'chromium';
if (!site) { console.error('thiếu thư mục site'); process.exit(2); }
const port = 18000 + Math.floor(Math.random() * 1000);

function fail(msg) { console.error('FAIL: ' + msg); process.exitCode = 1; }

(async () => {
  const server = spawn('python3', [path.join(__dirname, 'serve.py'), site, String(port)], { stdio: 'ignore' });
  const browser = await pw[engine].launch();
  try {
    await new Promise((r) => setTimeout(r, 800));
    const p = await (await browser.newContext({ viewport: { width: 1024, height: 768 } })).newPage();
    const errors = [];
    p.on('pageerror', (e) => errors.push(e.message));
    const frame = () => p.frames().find((f) => f !== p.mainFrame());
    const drag = async (x1, y1, x2, y2) => {
      await p.mouse.move(x1, y1); await p.mouse.down();
      await p.mouse.move((x1 + x2) / 2, (y1 + y2) / 2, { steps: 5 }); await p.mouse.move(x2, y2, { steps: 8 });
      await p.mouse.up(); await p.waitForTimeout(600);
    };
    await p.goto(`http://127.0.0.1:${port}/parent.html`);
    await p.waitForTimeout(3500);
    if ((await frame().evaluate(() => window.origin)) !== 'null') fail('iframe không ở origin mờ');

    await p.mouse.click(162, 218); await p.waitForTimeout(4500);                 // "+": tạo dự án, mở editor
    await p.mouse.click(40, 495); await p.waitForTimeout(500); await drag(385, 500, 100, 600); // kéo khối cờ xanh để có gì đó lưu
    await p.mouse.click(212, 38); await p.waitForTimeout(5000);                  // về nhà (lưu)
    const saved = await p.evaluate(() => state && state.tables.projects.length);
    if (saved !== 1) fail(`trang cha phải có 1 dự án, có ${saved}`);

    await p.evaluate(() => { f.src = f.src; }); await p.waitForTimeout(3500);   // nạp lại iframe
    // Kéo thả bằng chuột giả lập không nối được khối, nên gài script nối sẵn vào state của chính iframe.
    await frame().evaluate(() => {
      const row = window.MoovJr.snapshot().tables.projects[0], o = JSON.parse(row.json);
      o['page 1']['Star 1'].scripts = [[['onflag', 'null', 108, 31], ['forward', 4], ['forward', 4]]];
      row.json = JSON.stringify(o);
    });
    await p.mouse.click(385, 218); await p.waitForTimeout(4500);                 // mở dự án
    const probe = () => frame().evaluate(() => {
      const e = document.getElementById(ScratchJr.stage.currentPage.currentSpriteName);
      return { x: e.owner.xcoor, tops: ScratchJr.getActiveScript().owner.gettopblocks().length };
    });
    const before = await probe();
    if (before.x !== 240 || before.tops !== 1) fail('trạng thái đầu sai: ' + JSON.stringify(before));
    await p.mouse.click(745, 35); await p.waitForTimeout(3500);                  // cờ xanh
    const after = await probe();
    if (after.x !== 432) fail(`sprite phải tới x=432, đang ở ${after.x}`);
    if (errors.length) fail('pageerror: ' + errors.join(' | '));
    if (!process.exitCode) console.log(`OK ${engine}: x ${before.x} → ${after.x}`);
  } catch (e) {
    fail(e.stack || String(e));
  } finally {
    await browser.close();
    server.kill();
  }
})();
