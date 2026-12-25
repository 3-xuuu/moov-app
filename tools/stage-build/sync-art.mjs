#!/usr/bin/env node
// Chép bộ hình của Moov (tools/jr-build/art, nguồn DUY NHẤT của nhân vật và nền) sang thư viện của Sân khấu Khối.
//   node tools/stage-build/sync-art.mjs [--check]
// Ghi static/assets/<md5>.svg (đúng bản đã chuẩn hoá như Sân khấu Bé), cập nhật assetId, md5ext và tâm xoay trong sprites.json, backdrops.json,
// dựng costumes.json (thư viện trang phục: chính hình của các nhân vật) và xoá SVG không còn ai trỏ tới. --check: không ghi, thoát 1 khi thư viện lệch với nguồn. Sửa hình xong thì chạy script này rồi build.sh.
import fs from 'node:fs';
import crypto from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { flatten } from '../jr-build/art/svg-flatten.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ART = path.join(HERE, '..', 'jr-build', 'art');
const ASSETS = path.join(HERE, 'files', 'static', 'assets');
const LIB = path.join(HERE, 'files', 'src', 'lib', 'libraries');
const check = process.argv.includes('--check');
const manifest = JSON.parse(fs.readFileSync(path.join(ART, 'manifest.json'), 'utf8'));
const stale = [];
const wanted = new Map();

for (const [kind, file, costume] of [['characters', 'sprites.json', (e) => e.costumes[0]], ['backgrounds', 'backdrops.json', (e) => e]]) {
  const libFile = path.join(LIB, file);
  const before = fs.readFileSync(libFile, 'utf8');
  const lib = JSON.parse(before);
  for (const item of manifest[kind]) {
    const entry = lib.find((e) => e.name === item.en);
    if (!entry) throw new Error(`${file} thiếu "${item.en}" (${item.id})`);
    const { svg, width, height } = flatten(fs.readFileSync(path.join(ART, 'src', kind, `${item.id}.svg`), 'utf8'), `${item.id}.svg`);
    const id = crypto.createHash('md5').update(svg).digest('hex');
    wanted.set(`${id}.svg`, svg);
    const c = costume(entry);
    if (c.assetId !== id) stale.push(item.id);
    Object.assign(c, { assetId: id, md5ext: `${id}.svg`, rotationCenterX: width / 2, rotationCenterY: height / 2 });
  }
  if (lib.length !== manifest[kind].length) throw new Error(`${file} có ${lib.length} mục, manifest có ${manifest[kind].length}`);
  const after = JSON.stringify(lib, null, before.startsWith('[\n') ? before.match(/\n( +)/)[1].length : 0) + (before.endsWith('\n') ? '\n' : '');
  if (!check && after !== before) fs.writeFileSync(libFile, after);
  if (kind === 'characters') {
    // Nhân vật của dự án trống (patches/0006): chú mèo của Moov.
    const { assetId, md5ext, rotationCenterX, rotationCenterY } = lib.find((e) => e.name === 'Cat').costumes[0];
    const catFile = path.join(HERE, 'files', 'src', 'lib', 'default-project', 'moov-cat.json');
    const cat = JSON.stringify({ assetId, rotationCenterX, rotationCenterY, svg: wanted.get(md5ext) }, null, 2) + '\n';
    if (!fs.existsSync(catFile) || fs.readFileSync(catFile, 'utf8') !== cat) {
      stale.push('moov-cat.json');
      if (!check) { fs.mkdirSync(path.dirname(catFile), { recursive: true }); fs.writeFileSync(catFile, cat); }
    }
    // Không có tệp này thì bản build dùng costumes.json của Scratch: 859 hình không có trong gói, thư viện trang phục toàn hình vỡ.
    const costumesFile = path.join(LIB, 'costumes.json');
    const costumes = JSON.stringify(lib.map((e) => ({ name: e.name, tags: e.tags, ...e.costumes[0] })), null, 2) + '\n';
    if (!fs.existsSync(costumesFile) || fs.readFileSync(costumesFile, 'utf8') !== costumes) {
      stale.push('costumes.json');
      if (!check) fs.writeFileSync(costumesFile, costumes);
    }
  }
}
const extra = fs.readdirSync(ASSETS).filter((f) => f.endsWith('.svg') && !wanted.has(f));
const missing = [...wanted.keys()].filter((f) => !fs.existsSync(path.join(ASSETS, f)));
if (check) {
  if (stale.length || extra.length || missing.length) { console.error(`thư viện Sân khấu Khối lệch nguồn: ${stale.join(', ')}; thừa ${extra.length}, thiếu ${missing.length}. Chạy node tools/stage-build/sync-art.mjs`); process.exit(1); }
  console.log(`khớp: ${wanted.size} hình`);
} else {
  for (const f of missing) fs.writeFileSync(path.join(ASSETS, f), wanted.get(f));
  for (const f of extra) fs.unlinkSync(path.join(ASSETS, f));
  console.log(`đổi ${stale.length} mục (${wanted.size} hình), thêm ${missing.length}, xoá ${extra.length} tệp cũ`);
}
