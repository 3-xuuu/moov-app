// Đặt bản build trình soạn Sân khấu Bé (ScratchJr gốc, BSD-3-Clause, `tools/jr-build`) vào web/public/jr/<phiên bản>/ (Nhóm 10, J2). Chạy trước dev và build (package.json: predev, prebuild).
// Thư mục đó KHÔNG nằm trong git (7 MB sinh ra từ nguồn đã ghim commit); `jr.lock.json` ghi phiên bản, sha256 của gói và nơi tải, nên mọi máy dựng ra đúng cùng một bản:
//   1. JR_ARCHIVE (đường dẫn file .tar.gz, để thử bản vừa dựng), hoặc
//   2. tools/jr-build/dist/jr-<phiên bản>.tar.gz (kết quả của build.sh trên máy này), hoặc
//   3. `url` của lock (https, tải về web/.cache/jr rồi kiểm sha256).
// Gói luôn bị kiểm sha256 theo lock trước khi giải nén. Không có gói nào: dev và CI thì báo và bỏ qua (bài Sân khấu Bé chưa mở được trình soạn), còn JR_REQUIRED=1 thì lỗi; `web/Dockerfile` đặt nó,
// để image prod không bao giờ ra mà thiếu trình soạn. (BSD-3 không đòi gói nguồn như GPL của Sân khấu Khối: chỉ đòi giữ thông báo bản quyền, nằm trong gói: LICENSE-ScratchJr.txt, NOTICE.txt.)
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { createReadStream, createWriteStream, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { pipeline } from 'node:stream/promises';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const lock = JSON.parse(readFileSync(join(root, 'jr.lock.json'), 'utf8'));
// Chỉ '1' hay 'true' mới bắt buộc (JR_REQUIRED=0 hay =false là không bắt buộc).
const required = ['1', 'true'].includes((process.env.JR_REQUIRED ?? '').toLowerCase());

function fail(message) {
  if (required) {
    console.error(`copy-jr: ${message}`);
    process.exit(1);
  }
  console.warn(`copy-jr: ${message} (bỏ qua; đặt JR_REQUIRED=1 để coi là lỗi)`);
  process.exit(0);
}

async function sha256(file) {
  const hash = createHash('sha256');
  await pipeline(createReadStream(file), hash);
  return hash.digest('hex');
}

if (!/^[0-9a-f]{7}-[0-9a-f]{8}$/.test(lock.version ?? '')) fail('jr.lock.json: version không hợp lệ');
const out = join(root, 'public', 'jr', lock.version);
const marker = join(out, '.sha256');
if (lock.sha256 && existsSync(marker) && readFileSync(marker, 'utf8').trim() === lock.sha256) process.exit(0);
if (!lock.sha256) fail('jr.lock.json chưa có sha256: chạy tools/jr-build/build.sh rồi ghi version và sha256 vào lock');

let archive = process.env.JR_ARCHIVE ? resolve(process.env.JR_ARCHIVE) : join(root, '..', 'tools', 'jr-build', 'dist', `jr-${lock.version}.tar.gz`);
if (!existsSync(archive)) {
  if (!lock.url) fail(`không có gói trình soạn (${archive}) và lock không có url`);
  if (!lock.url.startsWith('https://')) fail('url trong jr.lock.json phải là https');
  archive = join(root, '.cache', 'jr', `jr-${lock.version}.tar.gz`);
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
  console.error(`copy-jr: sha256 của ${archive} là ${actual}, lock ghi ${lock.sha256}`);
  process.exit(1);
}

rmSync(out, { recursive: true, force: true });
mkdirSync(out, { recursive: true });
execFileSync('tar', ['-xzf', archive, '-C', out], { stdio: 'inherit' });
if (!existsSync(join(out, 'editor.html'))) {
  rmSync(out, { recursive: true, force: true });
  console.error('copy-jr: gói không có editor.html');
  process.exit(1);
}
writeFileSync(marker, `${lock.sha256}\n`);
console.log(`copy-jr: ${lock.version} -> public/jr/${lock.version}`);
