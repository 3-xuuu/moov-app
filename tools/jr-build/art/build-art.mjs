#!/usr/bin/env node
// Dựng bộ hình + âm thanh của Moov vào thư mục nguồn ScratchJr (hoặc bất kỳ thư mục ra nào).
//   node build-art.mjs <thư mục src của ScratchJr: có media.json> [--check]
// Ghi: svglibrary/<id>.svg (nhân vật + nền, đã chuẩn hoá), <id>.wav (âm thanh), media.json (thay hẳn: chỉ còn tài sản của Moov),
// localizations/<vi|en|zh|fr|es|id>.json (trộn <ngôn ngữ>.base.json do người viết với tên nhân vật/nền sinh từ manifest.json), và đặt defaultSprite trong settings.json
// (nếu có) theo manifest.defaultCharacter: manifest.json là nguồn duy nhất của nhân vật mặc định.
// --check: chỉ kiểm (SVG hợp lệ, manifest khớp tệp) rồi in thống kê, không ghi gì.
import fs from 'node:fs';
import crypto from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { flatten } from './svg-flatten.mjs';
import { wav, SOUND_NAMES } from './gen-sounds.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const check = args.includes('--check');
const out = args.find((a) => !a.startsWith('--'));
if (!out && !check) { console.error('thiếu thư mục ra'); process.exit(2); }

const manifest = JSON.parse(fs.readFileSync(path.join(HERE, 'manifest.json'), 'utf8'));
const PATCHED_DEFAULT_SOUND = 'moov-pop';
const MAX_SVG = 12 * 1024; // mỗi hình vài KB; trần này chỉ để bắt lỗi nhét ảnh khổng lồ
const problems = [];
const assets = { sprites: [], backgrounds: [] };
const svgFiles = {};

function load(kind, dir, item) {
  const file = `${item.id}.svg`;
  const p = path.join(HERE, 'src', dir, file);
  if (!fs.existsSync(p)) { problems.push(`thiếu ${p}`); return null; }
  try {
    const r = flatten(fs.readFileSync(p, 'utf8'), file);
    if (r.svg.length > MAX_SVG) problems.push(`${file} quá lớn (${r.svg.length} byte)`);
    if (kind === 'bg' && (r.width !== 480 || r.height !== 360)) problems.push(`${file}: nền phải 480x360, đang ${r.width}x${r.height}`);
    if (kind === 'sprite' && (r.width > 200 || r.height > 200)) problems.push(`${file}: nhân vật nên không lớn hơn 200x200, đang ${r.width}x${r.height}`);
    svgFiles[file] = r.svg;
    return r;
  } catch (e) { problems.push(e.message); return null; }
}

const ids = new Set();
for (const c of manifest.characters) {
  if (ids.has(c.id)) problems.push('trùng id ' + c.id); ids.add(c.id);
  const r = load('sprite', 'characters', c);
  for (const s of c.sounds) if (!SOUND_NAMES.includes(s)) problems.push(`${c.id}: không có âm thanh ${s}`);
  if (r) assets.sprites.push({ md5: `${c.id}.svg`, width: r.width, height: r.height, ext: 'svg', name: c.en, order: 'characters,01', tags: ['characters'], sounds: [`${manifest.defaultSound}.wav`, ...c.sounds.map((s) => `${s}.wav`)] });
}
for (const b of manifest.backgrounds) {
  if (ids.has(b.id)) problems.push('trùng id ' + b.id); ids.add(b.id);
  const r = load('bg', 'backgrounds', b);
  if (r) assets.backgrounds.push({ md5: `${b.id}.svg`, width: r.width, height: r.height, ext: 'svg', name: b.en });
}
if (!manifest.characters.some((c) => c.id === manifest.defaultCharacter)) problems.push('defaultCharacter không có trong characters');
// patches/0002 ghi cứng tên 'moov-pop.wav' (ScratchAudio, BlockSpecs, UI.mascotData, Page.addSprite): defaultSound phải khớp với nó.
if (manifest.defaultSound !== PATCHED_DEFAULT_SOUND) problems.push(`defaultSound phải là ${PATCHED_DEFAULT_SOUND} (patches/0002 ghi cứng ${PATCHED_DEFAULT_SOUND}.wav); đổi thì phải sửa patch`);
if (!SOUND_NAMES.includes(manifest.defaultSound)) problems.push('defaultSound không có trong gen-sounds.mjs');
for (const dir of ['characters', 'backgrounds']) {
  for (const f of fs.readdirSync(path.join(HERE, 'src', dir))) if (f.endsWith('.svg') && !ids.has(f.slice(0, -4))) problems.push(`${dir}/${f} có tệp nhưng không có trong manifest.json`);
}
if (problems.length) { console.error('LỖI bộ hình:\n - ' + problems.join('\n - ')); process.exit(1); }

const wavs = Object.fromEntries(SOUND_NAMES.map((n) => [`${n}.wav`, wav(n)]));
const mediaJson = {
  assetLibraryVersion: 2,
  path: './svglibrary/',
  samples: [],
  backgrounds: assets.backgrounds,
  sprites: assets.sprites,
  sounds: Object.keys(wavs),
};
const bytes = (o) => Object.values(o).reduce((s, v) => s + Buffer.byteLength(v), 0);
console.log(`bộ hình OK: ${assets.sprites.length} nhân vật, ${assets.backgrounds.length} nền, ${SOUND_NAMES.length} âm thanh; SVG ${bytes(svgFiles)} B, WAV ${bytes(wavs)} B`);
if (check) process.exit(0);

fs.mkdirSync(path.join(out, 'svglibrary'), { recursive: true });
for (const [f, s] of Object.entries(svgFiles)) fs.writeFileSync(path.join(out, 'svglibrary', f), s);
for (const [f, b] of Object.entries(wavs)) fs.writeFileSync(path.join(out, f), b);
fs.writeFileSync(path.join(out, 'media.json'), JSON.stringify(mediaJson, null, 2) + '\n');

fs.mkdirSync(path.join(out, 'localizations'), { recursive: true });
// Tên nhân vật/nền là tiếng Anh ở mọi ngôn ngữ (như bản tiếng Việt).
for (const lang of ['vi', 'en', 'zh', 'fr', 'es', 'id']) {
  const strings = JSON.parse(fs.readFileSync(path.join(HERE, 'i18n', `${lang}.base.json`), 'utf8'));
  for (const s of assets.sprites) strings[`CHARACTER_${s.md5}`] = s.name;
  for (const b of assets.backgrounds) strings[`BACKGROUND_${b.md5}`] = b.name;
  fs.writeFileSync(path.join(out, 'localizations', `${lang}.json`), JSON.stringify(strings, null, 2) + '\n');
}

// settings.json: nhân vật mặc định theo manifest (không giữ bản sao thứ hai trong files/)
const settingsFile = path.join(out, 'settings.json');
if (fs.existsSync(settingsFile)) {
  const settings = JSON.parse(fs.readFileSync(settingsFile, 'utf8'));
  settings.defaultSprite = `${manifest.defaultCharacter}.svg`;
  fs.writeFileSync(settingsFile, JSON.stringify(settings, null, 4) + '\n');
}
// Dấu vân tay đầu ra để so giữa các lần dựng/máy (WAV tổng hợp bằng số thực của Node: xem ghi chú ở LICENSE-ART.md)
const sha = (x) => crypto.createHash('sha256').update(x).digest('hex');
console.log(`sha256 WAV (${process.version}): ` + Object.entries(wavs).map(([f, b]) => `${f}=${sha(b).slice(0, 12)}`).join(' '));
console.log(`sha256 SVG: ` + sha(Object.entries(svgFiles).map(([f, v]) => f + v).join('')).slice(0, 16));
console.log('đã ghi vào ' + out);
