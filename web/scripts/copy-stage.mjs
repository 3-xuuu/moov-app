// Đặt bản build trình soạn Sân khấu Khối (TurboWarp tự host, `tools/stage-build`) vào web/public/stage/<phiên bản>/ (Nhóm 9, S2). Chạy trước dev và build (package.json: predev, prebuild).
// Thư mục đó KHÔNG nằm trong git (hơn 10 MB sinh ra từ nguồn GPL đã ghim commit); `stage.lock.json` ghi phiên bản, sha256 của gói và nơi tải, nên mọi máy dựng ra đúng cùng một bản:
//   1. STAGE_ARCHIVE (đường dẫn file .tar.gz, để thử bản vừa dựng), hoặc
//   2. tools/stage-build/dist/stage-<phiên bản>.tar.gz (kết quả của build.sh trên máy này), hoặc
//   3. `url` của lock (https, tải về web/.cache/stage rồi kiểm sha256).
// Gói luôn bị kiểm sha256 theo lock trước khi giải nén. Không có gói nào: dev và CI thì báo và bỏ qua (bài Sân khấu Khối chưa mở được trình soạn), còn STAGE_REQUIRED=1 thì lỗi; `web/Dockerfile` đặt nó,
// để image prod không bao giờ ra mà thiếu trình soạn.
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { createReadStream, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { pipeline } from 'node:stream/promises';
import { createWriteStream } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const lock = JSON.parse(readFileSync(join(root, 'stage.lock.json'), 'utf8'));
const required = Boolean(process.env.STAGE_REQUIRED);

function fail(message) {
  if (required) {
    console.error(`copy-stage: ${message}`);
    process.exit(1);
  }
  console.warn(`copy-stage: ${message} (bỏ qua; đặt STAGE_REQUIRED=1 để coi là lỗi)`);
  process.exit(0);
}

async function sha256(file) {
  const hash = createHash('sha256');
  await pipeline(createReadStream(file), hash);
  return hash.digest('hex');
}

// GPL-3.0: bản chạy trên prod phải kèm nguồn tương ứng tải được (trang "Giấy phép và mã nguồn" trỏ tới `source.url`), nên image prod không ra khi lock thiếu.
if (required) {
  const source = lock.source ?? {};
  if (!source.url?.startsWith('https://') || !source.sha256) fail('stage.lock.json thiếu source.url (https) hoặc source.sha256: tải gói nguồn lên bucket công khai và điền vào lock');
  // Link phải là của đúng phiên bản này (build.sh xoá link khi phiên bản đổi) và tải về đúng sha256 đã ghi.
  if (!source.url.includes(lock.version)) fail(`source.url (${source.url}) không thuộc phiên bản ${lock.version}`);
  const hash = createHash('sha256');
  try {
    const res = await fetch(source.url);
    if (!res.ok || !res.body) fail(`tải ${source.url} lỗi: HTTP ${res.status}`);
    await pipeline(res.body, hash);
  } catch (error) {
    fail(`tải ${source.url} lỗi: ${error instanceof Error ? error.message : String(error)}`);
  }
  if (hash.digest('hex') !== source.sha256) fail(`sha256 của ${source.url} không khớp source.sha256 trong lock`);
}

const out = join(root, 'public', 'stage', lock.version);
const marker = join(out, '.sha256');
if (lock.sha256 && existsSync(marker) && readFileSync(marker, 'utf8').trim() === lock.sha256) process.exit(0);
if (!lock.sha256) fail('stage.lock.json chưa có sha256: chạy tools/stage-build/build.sh --write-lock');

let archive = process.env.STAGE_ARCHIVE ? resolve(process.env.STAGE_ARCHIVE) : join(root, '..', 'tools', 'stage-build', 'dist', `stage-${lock.version}.tar.gz`);
if (!existsSync(archive)) {
  if (!lock.url) fail(`không có gói trình soạn (${archive}) và lock không có url`);
  if (!lock.url.startsWith('https://')) fail('url trong stage.lock.json phải là https');
  archive = join(root, '.cache', 'stage', `stage-${lock.version}.tar.gz`);
  if (!existsSync(archive) || (await sha256(archive)) !== lock.sha256) {
    mkdirSync(dirname(archive), { recursive: true });
    try {
      const res = await fetch(lock.url);
      if (!res.ok || !res.body) fail(`tải ${lock.url} lỗi: HTTP ${res.status}`);
      await pipeline(res.body, createWriteStream(archive));
    } catch (error) {
      fail(`tải ${lock.url} lỗi: ${error instanceof Error ? error.message : String(error)}`);
    }
  }
}
const actual = await sha256(archive);
if (actual !== lock.sha256) {
  // Sai sha256 luôn là lỗi (kể cả dev): gói không phải bản lock đã ghim.
  console.error(`copy-stage: sha256 của ${archive} là ${actual}, lock ghi ${lock.sha256}`);
  process.exit(1);
}

rmSync(out, { recursive: true, force: true });
mkdirSync(out, { recursive: true });
execFileSync('tar', ['-xzf', archive, '-C', out], { stdio: 'inherit' });
writeFileSync(marker, `${lock.sha256}\n`);
console.log(`copy-stage: ${lock.version} -> public/stage/${lock.version}`);
