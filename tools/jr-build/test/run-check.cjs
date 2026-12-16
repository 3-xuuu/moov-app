/* Kiểm "Sân khấu Bé" bằng Playwright: trang cha (test/parent.html) giữ state, trình soạn chạy trong iframe sandbox (origin mờ).
 * Dùng: node run-check.cjs <dist/jr> [chromium|webkit] [thư mục lưu ảnh chụp]
 * Thoát 0 nếu TẤT CẢ đúng, thoát 1 nếu có điều sai (mỗi điều sai in "FAIL: ..."):
 *   - mở thẳng vào dự án: không có màn lobby/nhà/trợ giúp, không chữ ScratchJr trên màn, nhân vật mặc định là Mèo của Moov;
 *   - không có yêu cầu mạng nào lỗi (404...) và không có lỗi trang;
 *   - bộ chọn nhân vật có đủ các hình của Moov và nền có đủ, đúng theo art/manifest.json, ảnh đều tải được; chọn thêm Chó thì dự án có 2 nhân vật;
 *   - hộp thông tin dự án (nút góc phải) mở được và không còn phần chia sẻ/phụ huynh;
 *   - jr-flush lưu ngay vào trang cha (jr-flushed), nạp lại iframe vẫn còn 2 nhân vật;
 *   - script nối sẵn (cờ xanh, tiến 4, tiến 4, phát moov-ding.wav) chạy: nhân vật đi từ x=240 tới x=432 (2 khối × 4 bước × 24) và tệp WAV phát được tải về;
 *   - nút nhà báo jr-exit cho trang cha mà không làm mất trình soạn (tự động lưu vẫn bật);
 *   - chế độ chỉ chơi (mode:'look', khung điện thoại 390x844): trình soạn nạp, không soạn được, tự vào toàn màn hình vừa khung, cờ xanh vẫn chạy;
 *   - dự án đã lưu vào trang cha đúng hình dạng "moov-jr v1" (v, project, files): hình thư viện chỉ được tham chiếu bằng tên (không chép vào files), files chỉ có tệp hex;
 *     file xuất ra thư mục ảnh chụp (project-moov-jr-v1.json) kiểm tiếp bằng JrInspector thật qua inspect-project.sh. */
const path = require('path');
const fs = require('fs');
const { spawn } = require('child_process');
const pw = require(path.resolve(__dirname, '../../../web/node_modules/playwright'));

const site = process.argv[2];
const engine = process.argv[3] || 'chromium';
const shots = process.argv[4] || null;
if (!site) { console.error('thiếu thư mục dist/jr'); process.exit(2); }
if (shots) fs.mkdirSync(shots, { recursive: true });
const port = 18000 + Math.floor(Math.random() * 1000);

function fail(msg) { console.error('FAIL: ' + msg); process.exitCode = 1; }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// Bộ hình mong đợi lấy từ art/manifest.json (nguồn duy nhất): thêm/bớt nhân vật ở đó thì kiểm tra tự theo.
const manifest = JSON.parse(fs.readFileSync(path.resolve(__dirname, '../art/manifest.json'), 'utf8'));
const CHARS = manifest.characters.map((c) => `${c.id}.svg`).sort();
const BGS = manifest.backgrounds.map((b) => `${b.id}.svg`).sort();

// Dự án gài sẵn: Mèo ở giữa với script cờ xanh, tiến 4, tiến 4.
function seedState() {
  const proj = {
    pages: ['page 1'], currentPage: 'page 1',
    'page 1': {
      textstartat: 0, sprites: ['Mèo 1'], md5: 'moov-farm.svg', num: 1, lastSprite: 'Mèo 1',
      'Mèo 1': {
        shown: true, type: 'sprite', md5: 'moov-cat.svg', id: 'Mèo 1', flip: false, name: 'Mèo', angle: 0, scale: 0.5, speed: 2, defaultScale: 0.5,
        sounds: ['moov-pop.wav', 'moov-ding.wav', 'moov-boing.wav'], xcoor: 240, ycoor: 180, cx: 70, cy: 70, w: 140, h: 140, homex: 240, homey: 180, homescale: 0.5, homeshown: true, homeflip: false,
        scripts: [[['onflag', 'null', 40, 31], ['forward', 4, 113, 31], ['forward', 4, 186, 31], ['playsnd', 'moov-ding.wav', 259, 31]]],
      },
      layers: ['Mèo 1'],
    },
  };
  return {
    tables: { projects: [{ id: 1, ctime: '2026-12-08 00:00:00', mtime: String(Date.now()), name: 'Dự án 1', json: JSON.stringify(proj), thumbnail: null, deleted: 'NO', version: 'iOSv01', gallery: null, isgift: '0' }], usershapes: [], userbkgs: [] },
    seq: { projects: 1, usershapes: 0, userbkgs: 0 }, files: {},
  };
}

(async () => {
  const server = spawn('python3', [path.join(__dirname, 'serve.py'), site, String(port)], { stdio: 'ignore' });
  const browser = await pw[engine].launch();
  try {
    await sleep(800);
    const ctx = await browser.newContext({ viewport: { width: 1024, height: 768 } });
    const p = await ctx.newPage();
    const errors = [], badReq = [], consoleErr = [];
    p.on('pageerror', (e) => errors.push(e.message));
    p.on('console', (m) => { if (m.type() === 'error') consoleErr.push(m.text()); });
    p.on('requestfailed', (r) => badReq.push('failed ' + r.url()));
    p.on('response', (r) => { if (r.status() >= 400) badReq.push(r.status() + ' ' + r.url()); });
    const frame = () => p.frames().find((f) => f !== p.mainFrame());
    const shot = async (name) => { if (shots) await p.screenshot({ path: path.join(shots, `${engine}-${name}.png`) }); };
    const probe = () => frame().evaluate(() => {
      const st = ScratchJr.stage.currentPage;
      const e = document.getElementById(st.currentSpriteName);
      return { x: e.owner.xcoor, sprites: JSON.parse(st.sprites), tops: ScratchJr.getActiveScript().owner.gettopblocks().length, editable: ScratchJr.isEditable() };
    });
    const parentState = () => p.evaluate(() => state);

    // ---- 1. Mở thẳng vào dự án gài sẵn ----
    await p.goto(`http://127.0.0.1:${port}/parent.html`);
    await p.evaluate((s) => { state = s; loadJr({ mode: 'edit', home: true }); }, seedState());
    await p.waitForFunction(() => window.state !== undefined, null, { timeout: 5000 });
    // Trình soạn báo đã nạp xong dự án đúng một lần (trang cha dùng mốc này để thôi coi các lần ghi lúc mở là em sửa).
    await p.waitForFunction(() => window.loaded === 1, null, { timeout: 30000 }).catch(() => fail('không nhận được jr-loaded'));
    await sleep(5000);
    if ((await frame().evaluate(() => window.origin)) !== 'null') fail('iframe không ở origin mờ');
    const url = frame().url();
    if (!/editor\.html\?pmd5=1&mode=edit$/.test(url)) fail('iframe phải mở thẳng dự án, địa chỉ: ' + url);
    const lobby = await frame().evaluate(() => ['startButton', 'wrapc', 'gettings', 'usageQuestion', 'gear', 'jrlogo', 'catface', 'authors'].filter((id) => document.getElementById(id)));
    if (lobby.length) fail('còn phần tử lobby của bản gốc: ' + lobby.join(','));
    const text = await frame().evaluate(() => document.body.innerText + ' ' + document.title);
    if (/scratch\s*jr|junior/i.test(text)) fail('còn tên ScratchJr trên màn: ' + text.slice(0, 80));
    if (await frame().evaluate(() => document.title) !== 'Sân khấu Bé') fail('tiêu đề trang phải là "Sân khấu Bé"');
    const before = await probe();
    if (before.x !== 240 || before.tops !== 1 || before.sprites.length !== 1) fail('trạng thái đầu sai: ' + JSON.stringify(before));
    const md5 = await frame().evaluate(() => document.getElementById(ScratchJr.stage.currentPage.currentSpriteName).owner.md5);
    if (md5 !== 'moov-cat.svg') fail('nhân vật đầu phải là moov-cat.svg, đang ' + md5);
    await shot('1-editor');

    // ---- 2. Chạy script: cờ xanh (có khối phát âm thanh thư viện: tệp WAV phải tải được) ----
    await frame().evaluate(() => { window.__audio = []; const A = window.Audio; window.Audio = function (u) { window.__audio.push(u); return new A(u); }; });
    await p.mouse.click(745, 35); await sleep(3500);
    const played = await frame().evaluate(() => window.__audio);
    if (!played.some((u) => /moov-ding\.wav$/.test(u))) fail('khối âm thanh không phát moov-ding.wav, đã phát: ' + JSON.stringify(played));
    for (const u of played) {
      const r = await p.evaluate(async (url) => { const x = await fetch(new URL(url, 'http://x/jr/editor.html').pathname); return { status: x.status, head: new TextDecoder().decode((await x.arrayBuffer()).slice(0, 4)) }; }, u);
      if (r.status !== 200 || r.head !== 'RIFF') fail(`âm thanh ${u} không tải được: ${JSON.stringify(r)}`);
    }
    const after = await probe();
    if (after.x !== 432) fail(`nhân vật phải tới x=432, đang ở ${after.x}`);

    // ---- 3. Bộ chọn nhân vật: đủ theo manifest, ảnh tải được ----
    await p.mouse.click(106, 186); await sleep(2500);
    const lib = await frame().evaluate(() => {
      const boxes = Array.from(document.querySelectorAll('#scrollarea .assetbox')).filter((b) => /^moov-.*\.svg$/.test(b.id));
      return boxes.map((b) => ({ id: b.id, ok: !!b.querySelector('img') && b.querySelector('img').complete && b.querySelector('img').naturalWidth > 0 }));
    });
    const ids = lib.map((b) => b.id).sort();
    if (JSON.stringify(ids) !== JSON.stringify(CHARS)) fail(`bộ chọn nhân vật sai: ${ids.join(',')}`);
    const broken = lib.filter((b) => !b.ok).map((b) => b.id);
    if (broken.length) fail('hình thu nhỏ không tải được: ' + broken.join(','));
    await shot('2-library-characters');
    // chọn Chó rồi bấm dấu tích
    const dog = await frame().evaluate(() => { const r = document.getElementById('moov-dog.svg').getBoundingClientRect(); return { x: r.x + r.width / 2, y: r.y + r.height / 2 }; });
    await p.mouse.click(dog.x, dog.y); await sleep(500);
    await shot('3-library-picked');
    const ok = await frame().evaluate(() => { const e = document.getElementById('okbut'); if (!e) return null; const r = e.getBoundingClientRect(); return { x: r.x + r.width / 2, y: r.y + r.height / 2 }; });
    if (!ok) fail('không thấy nút xác nhận của bộ chọn'); else { await p.mouse.click(ok.x, ok.y); await sleep(2500); }
    const two = await probe();
    if (two.sprites.length !== 2) fail('chọn Chó xong phải có 2 nhân vật, có ' + two.sprites.length);
    const dogSounds = await frame().evaluate(() => { const s = ScratchJr.getSprite(); return { md5: s.md5, name: s.name, sounds: s.sounds }; });
    if (dogSounds.md5 !== 'moov-dog.svg' || dogSounds.sounds[0] !== 'moov-pop.wav' || dogSounds.sounds.length !== 3) fail('Chó sai: ' + JSON.stringify(dogSounds));
    await shot('4-two-sprites');

    // ---- 4. Bộ chọn nền: đủ theo manifest ----
    await p.mouse.click(497, 36); await sleep(2000);
    const bgs = await frame().evaluate(() => Array.from(document.querySelectorAll('#scrollarea .assetbox')).filter((b) => /^moov-.*\.svg$/.test(b.id)).map((b) => b.id).sort());
    if (JSON.stringify(bgs) !== JSON.stringify(BGS)) fail('bộ chọn nền sai: ' + bgs.join(','));
    await shot('5-library-backgrounds');
    const beach = await frame().evaluate(() => { const r = document.getElementById('moov-beach.svg').getBoundingClientRect(); return { x: r.x + r.width / 2, y: r.y + r.height / 2 }; });
    await p.mouse.click(beach.x, beach.y); await sleep(400);
    const ok2 = await frame().evaluate(() => { const e = document.getElementById('okbut'); const r = e.getBoundingClientRect(); return { x: r.x + r.width / 2, y: r.y + r.height / 2 }; });
    await p.mouse.click(ok2.x, ok2.y); await sleep(2500);
    await shot('6-beach');

    // ---- 4b. Hộp thông tin dự án: mở được, không có phần "dành cho phụ huynh"/chia sẻ ----
    const info = await frame().evaluate(() => { const r = document.getElementById('projectinfo').getBoundingClientRect(); return { x: r.x + r.width / 2, y: r.y + r.height / 2 }; });
    await p.mouse.click(info.x, info.y); await sleep(1500);
    const box = await frame().evaluate(() => ({ cls: document.getElementById('infobox').className, text: document.getElementById('infobox').innerText, name: document.forms.projectname.myproject.value, share: !!document.getElementById('sharebuttons') }));
    if (!/\bin\b/.test(box.cls)) fail('hộp thông tin dự án không mở: ' + box.cls);
    if (box.share || /parent|phụ huynh|share|chia sẻ/i.test(box.text)) fail('hộp thông tin còn phần chia sẻ/phụ huynh: ' + JSON.stringify(box));
    await shot('6b-info');
    const okInfo = await frame().evaluate(() => { const r = document.querySelector('#infobox .paintdone').getBoundingClientRect(); return { x: r.x + r.width / 2, y: r.y + r.height / 2 }; });
    await p.mouse.click(okInfo.x, okInfo.y); await sleep(1500);

    // ---- 5. jr-flush: lưu ngay; nạp lại iframe vẫn còn ----
    const id = await p.evaluate(() => flush());
    await p.waitForFunction((i) => window.flushed[i] === true, id, { timeout: 8000 }).catch(() => fail('không nhận được jr-flushed'));
    const st = await parentState();
    const row = st.tables.projects[0];
    const saved = JSON.parse(row.json);
    const pg = saved['page 1'];
    if (!pg || pg.sprites.length !== 2 || pg.md5 !== 'moov-beach.svg') fail('dự án lưu ở trang cha sai: ' + JSON.stringify(pg && { s: pg.sprites, md5: pg.md5 }));
    const fileNames = Object.keys(st.files);
    // state.files chứa cả hình thu nhỏ của dự án (<id>_<md5>.png, chỉ dùng cho danh sách dự án): khi XUẤT dự án (moov-jr v1) chỉ lấy tệp mà dự án tham chiếu
    // (tên 32 chữ số hex); JrInspector từ chối tên khác. Đây cũng là việc J2 phải làm ở trang cha.
    const refs = JSON.stringify(saved);
    const used = Array.from(new Set(refs.match(/[0-9a-f]{32}\.(png|svg|jpg|wav|mp3|m4a|webm)/g) || []));
    const missing = used.filter((n) => !fileNames.includes(n));
    if (missing.length) fail('dự án tham chiếu tệp không có trong state.files: ' + missing.join(','));
    const odd = fileNames.filter((n) => !used.includes(n) && !/^\d+_[0-9a-f]{32}\.png$/.test(n));
    if (odd.length) fail('state.files có tệp lạ (không phải hình thu nhỏ, không được dự án dùng): ' + odd.join(','));
    for (const n of ['moov-dog.svg', 'moov-beach.svg']) if (!refs.includes(n)) fail(`dự án không tham chiếu ${n}`);
    const exported = { v: 1, project: saved, files: Object.fromEntries(used.map((n) => [n, st.files[n]])) };
    if (shots) fs.writeFileSync(path.join(shots, `${engine}-project-moov-jr-v1.json`), JSON.stringify(exported));
    await p.evaluate(() => { document.getElementById('f').src = document.getElementById('f').src; }); await sleep(5500);
    const reopened = await probe();
    if (reopened.sprites.length !== 2) fail('nạp lại iframe phải còn 2 nhân vật, có ' + reopened.sprites.length);
    await shot('7-reopened');

    // ---- 6. Nút nhà: báo trang cha, trình soạn còn dùng được ----
    const exits0 = await p.evaluate(() => window.exits);
    await p.mouse.click(212, 38); await sleep(4000);
    const exits1 = await p.evaluate(() => window.exits);
    if (exits1 !== exits0 + 1) fail(`nút nhà phải gửi jr-exit đúng 1 lần (${exits0} → ${exits1})`);
    const alive = await frame().evaluate(() => ScratchJr.stage.currentPage.sprites && !ScratchJr.onHold);
    if (!alive) fail('sau nút nhà trình soạn bị treo (onHold)');

    // ---- 7. Chế độ chỉ chơi trên khung điện thoại ----
    await p.setViewportSize({ width: 390, height: 844 });
    await p.evaluate((s) => { state = s; loadJr({ mode: 'look', home: false }); }, seedState());
    await sleep(6000);
    const look = await probe();
    if (look.editable !== false) fail('mode look phải không soạn được');
    const present = await frame().evaluate(() => ({ full: ScratchJr.inFullscreen, w: document.getElementById('stage').getBoundingClientRect().width, vw: window.innerWidth }));
    if (!present.full || present.w < present.vw * 0.8 || present.w > present.vw + 1) fail('mode look phải vào toàn màn hình, sân khấu vừa khung điện thoại: ' + JSON.stringify(present));
    if (!/mode=look$/.test(frame().url())) fail('địa chỉ mode look sai: ' + frame().url());
    await shot('8-look-phone');
    const go = await frame().evaluate(() => { const r = document.getElementById('go').getBoundingClientRect(); return { x: r.x + r.width / 2, y: r.y + r.height / 2 }; });
    await p.mouse.click(go.x, go.y); await sleep(3500);
    const lookAfter = await probe();
    if (lookAfter.x !== 432) fail(`mode look: cờ xanh phải đưa nhân vật tới x=432, đang ở ${lookAfter.x}`);
    const homeShown = await frame().evaluate(() => { const e = document.querySelector('.flipme'); return !!e && getComputedStyle(e).display !== 'none'; });
    if (homeShown) fail('home:false mà nút nhà vẫn hiện');

    // ---- 8. JrInspector THẬT của api trên dự án đã xuất. CHỈ bỏ qua khi thiếu bộ công cụ (inspect-project.sh thoát mã 3:
    // không có java/javac hoặc jar Jackson); mọi mã khác khác 0 (bị từ chối, lỗi biên dịch, lỗi chạy, bị kill) là FAIL.
    // JR_REQUIRE_JAVA=1 biến cả trường hợp thiếu công cụ thành FAIL (dùng ở CI). ----
    if (shots) {
      const r = require('child_process').spawnSync('bash', [path.join(__dirname, 'inspect-project.sh'), path.join(shots, `${engine}-project-moov-jr-v1.json`)], { encoding: 'utf8', env: process.env });
      const out = (r.stdout || '').trim().slice(0, 400), err = (r.stderr || '').trim().slice(0, 400);
      if (r.status === 0) console.log('JrInspector OK: ' + out.slice(0, 300));
      else if (r.status === 3 && !process.env.JR_REQUIRE_JAVA) console.log('BỎ QUA JrInspector (thiếu bộ công cụ): ' + err.split('\n').pop());
      else fail(`JrInspector không chạy được hoặc từ chối dự án đã xuất (mã ${r.status}${r.signal ? ', ' + r.signal : ''}): ${out} ${err}`);
    }

    // ---- Tổng kết: không lỗi trang, không yêu cầu hỏng ----
    const reqs = badReq.filter((r) => !/favicon\.ico/.test(r));
    if (reqs.length) fail('yêu cầu mạng lỗi: ' + reqs.join(' | '));
    if (errors.length) fail('pageerror: ' + errors.join(' | '));
    const cerr = consoleErr.filter((c) => !/favicon|Failed to load resource/.test(c));
    if (cerr.length) fail('console.error: ' + cerr.join(' | '));
    if (!process.exitCode) console.log(`OK ${engine}: mở thẳng dự án, ${CHARS.length} nhân vật + ${BGS.length} nền trong bộ chọn, lưu/nạp lại, cờ xanh x ${before.x} → ${after.x}, jr-exit, mode look`);
  } catch (e) {
    fail(e.stack || String(e));
  } finally {
    await browser.close();
    server.kill();
  }
})();
