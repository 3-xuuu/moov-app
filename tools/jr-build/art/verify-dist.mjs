#!/usr/bin/env node
// Kiểm thư mục dựng xong (dist/jr): mọi tệp mà media.json, trang HTML và CSS tham chiếu đều có; 6 tệp ngôn ngữ đủ khoá như vi.json; không còn trang lobby; không lộ tên ScratchJr.
//   node verify-dist.mjs <dist/jr>
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = process.argv[2];
if (!root) { console.error('thiếu thư mục'); process.exit(2); }
const problems = [];
const exists = (rel) => fs.existsSync(path.join(root, rel));
const need = (rel, why) => { if (!exists(rel)) problems.push(`thiếu ${rel} (${why})`); };

// manifest.json là nguồn duy nhất của nhân vật và âm thanh mặc định: bản dựng phải khớp với nó
const manifest = JSON.parse(fs.readFileSync(path.join(path.dirname(fileURLToPath(import.meta.url)), 'manifest.json'), 'utf8'));
const media = JSON.parse(fs.readFileSync(path.join(root, 'media.json'), 'utf8'));
const settings = JSON.parse(fs.readFileSync(path.join(root, 'settings.json'), 'utf8'));
const vi = JSON.parse(fs.readFileSync(path.join(root, 'localizations', 'vi.json'), 'utf8'));
for (const s of media.sprites) { need(media.path + s.md5, 'nhân vật'); if (!vi['CHARACTER_' + s.md5]) problems.push('vi.json thiếu CHARACTER_' + s.md5); for (const snd of s.sounds || []) need(snd, 'âm thanh của ' + s.md5); }
for (const b of media.backgrounds) { need(media.path + b.md5, 'nền'); if (!vi['BACKGROUND_' + b.md5]) problems.push('vi.json thiếu BACKGROUND_' + b.md5); }
for (const snd of media.sounds) need(snd, 'media.json sounds');
need(settings.defaultSprite ? media.path + settings.defaultSprite : 'settings.json', 'nhân vật mặc định');
if (settings.defaultSprite !== `${manifest.defaultCharacter}.svg`) problems.push(`settings.json defaultSprite (${settings.defaultSprite}) khác manifest.defaultCharacter (${manifest.defaultCharacter})`);
// 'moov-pop.wav' được patches/0002 ghi cứng vào bundle: phải có trong bundle, khớp defaultSound và nằm trong media.json
{
  const bundle = fs.readFileSync(path.join(root, 'app.bundle.js'), 'utf8');
  const def = `${manifest.defaultSound}.wav`;
  if (!bundle.includes(`'${def}'`) && !bundle.includes(`"${def}"`)) problems.push(`app.bundle.js không nhắc ${def}: patch ghi cứng âm thanh mặc định khác manifest.defaultSound`);
  if (!media.sounds.includes(def)) problems.push(`media.json sounds thiếu ${def} (manifest.defaultSound)`);
  for (const s of media.sprites) if (s.sounds[0] !== def) problems.push(`${s.md5}: âm thanh đầu tiên phải là ${def}`);
  if (/\bpop\.mp3\b/.test(bundle)) problems.push('app.bundle.js còn pop.mp3 của bản gốc');
}
// CSP của /jr/ (web/next.config.mjs): script-src 'self', KHÔNG 'unsafe-inline' hay 'unsafe-eval'. Trang không được có script inline hay thuộc tính on*=,
// bundle không được gọi eval (patch 0006 thay eval của CSS). `new Function("return this")` của webpack nằm trong try/catch nên được phép.
for (const html of fs.readdirSync(root).filter((f) => f.endsWith('.html'))) {
  const text = fs.readFileSync(path.join(root, html), 'utf8');
  if (/<script(?![^>]*\bsrc=)[^>]*>/i.test(text)) problems.push(`${html} có script inline (CSP chặn)`);
  if (/\son[a-z]+\s*=/i.test(text)) problems.push(`${html} có thuộc tính on*= (CSP chặn)`);
}
if (/\beval\(/.test(fs.readFileSync(path.join(root, 'app.bundle.js'), 'utf8'))) problems.push('app.bundle.js còn eval( (CSP không có unsafe-eval)');
if (!media.sprites.some((s) => s.md5 === settings.defaultSprite)) problems.push('defaultSprite không có trong media.json');
for (const f of ['editor.html', 'app.bundle.js', 'moov-jr-shim.js', 'moov-jr-loader.js', 'LICENSE-ScratchJr.txt', 'NOTICE.txt', 'LICENSE-ART.md', 'assets/moov-logo.svg', 'assets/moov-loading.svg', 'assets/fonts/LICENSE.txt']) need(f, 'bắt buộc');
for (const f of ['index.html', 'home.html', 'gettingstarted.html', 'inapp', 'assets/start', 'assets/lobby/intro.mp4', 'samples', 'pop.mp3']) if (exists(f)) problems.push(`còn ${f} của bản gốc`);
const LANGS = ['vi', 'en', 'zh', 'fr', 'es', 'id'];
for (const f of fs.readdirSync(path.join(root, 'localizations'))) if (!LANGS.map((l) => `${l}.json`).includes(f)) problems.push('còn ngôn ngữ ' + f);
for (const l of LANGS) {
  const suffix = l === 'vi' ? '' : `-${l}`;
  for (const f of ['moov-logo', 'moov-loading']) need(`assets/${f}${suffix}.svg`, 'logo/màn nạp ' + l);
  if (!exists(`localizations/${l}.json`)) { problems.push(`thiếu localizations/${l}.json`); continue; }
  const strings = JSON.parse(fs.readFileSync(path.join(root, 'localizations', `${l}.json`), 'utf8'));
  for (const k of Object.keys(vi)) if (!(k in strings)) problems.push(`${l}.json thiếu ${k}`);
  for (const [k, v] of Object.entries(strings)) {
    if (!(k in vi)) problems.push(`${l}.json thừa ${k}`);
    else if (String(v).match(/\{\w+/g)?.sort().join() !== String(vi[k]).match(/\{\w+/g)?.sort().join()) problems.push(`${l}.json ${k}: biến khác vi.json`);
    if (/scratch/i.test(String(v))) problems.push(`${l}.json ${k} còn chữ Scratch`);
  }
}

// CSS: url(...) phải có thật (tệp font Verdana không còn trong font.css). Hai quy tắc chết của bản gốc (ảnh .png không có trong repo, mã chỉ dùng .svg) được bỏ qua.
const UPSTREAM_DEAD = new Set(['editor.css ../assets/undo/undo.png', 'editor.css ../assets/undo/redo.png']);
for (const css of fs.readdirSync(path.join(root, 'css'))) {
  const txt = fs.readFileSync(path.join(root, 'css', css), 'utf8');
  for (const m of txt.matchAll(/url\(\s*['"]?([^'")]+?)['"]?\s*\)/g)) {
    if (/^(data:|https?:)/.test(m[1])) continue;
    const rel = path.normalize(path.join('css', m[1]));
    if (!exists(rel) && !UPSTREAM_DEAD.has(`${css} ${m[1]}`)) problems.push(`css/${css}: thiếu ${m[1]}`);
  }
}
const html = fs.readFileSync(path.join(root, 'editor.html'), 'utf8');
for (const m of html.matchAll(/src="([^"]+)"/g)) need(m[1], 'editor.html');
if (/ScratchJr|Scratch Jr|Junior/i.test(html.replace(/scratchJrPage/g, ''))) problems.push('editor.html còn tên ScratchJr/Junior');
// Logo/màn nạp của bản gốc (build.sh xoá): không được còn lại dù không ai tham chiếu. Mọi tệp tên có "logo" dưới assets/ phải nằm trong danh sách cho phép
// (moov-logo.svg của Moov; fliplogo*.svg thực ra là hình nút Nhà, đã kiểm: không có chữ hay logo ScratchJr).
for (const f of ['assets/pinfologo.png', 'assets/loading.png', 'assets/ui/fliplogo2.svg']) if (exists(f)) problems.push(`còn ${f}: logo/màn nạp của bản gốc chưa dùng tới, build.sh phải xoá`);
const LOGO_OK = new Set([...LANGS.map((l) => `assets/moov-logo${l === 'vi' ? '' : `-${l}`}.svg`), 'assets/ui/fliplogo.svg', 'assets/ui/fliplogoPressed.svg']);
const walk = (d) => fs.readdirSync(path.join(root, d), { withFileTypes: true }).flatMap((e) => e.isDirectory() ? walk(path.posix.join(d, e.name)) : [path.posix.join(d, e.name)]);
for (const f of walk('assets')) if (/logo/i.test(path.basename(f)) && !LOGO_OK.has(f) && !f.startsWith('assets/fonts/')) problems.push(`${f}: tệp "logo" không có trong danh sách cho phép`);
for (const f of fs.readdirSync(path.join(root, 'assets'))) if (/scratchjr|catface/i.test(f)) problems.push('assets/' + f + ' mang tên/hình ScratchJr');

if (problems.length) { console.error('LỖI bản dựng:\n - ' + problems.join('\n - ')); process.exit(1); }
console.log(`verify-dist OK: ${media.sprites.length} nhân vật, ${media.backgrounds.length} nền, ${media.sounds.length} âm thanh, ${LANGS.length} ngôn ngữ, mỗi tệp ${Object.keys(vi).length} khoá`);
