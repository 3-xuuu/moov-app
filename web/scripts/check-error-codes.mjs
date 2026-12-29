// Mỗi mã lỗi api trả cho người dùng phải có câu ở `errors.<CODE>` (messages/vi.json, en.json; đủ hai bản thì check-i18n đã giữ), nếu không màn hình chỉ
// hiện "Có lỗi xảy ra" và không ai biết phải sửa gì. Script đọc mã thẳng từ nguồn Java. Mã mới đỏ ở đây: thêm câu vào `errors`, hoặc khai miễn ở dưới kèm lý do.
import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';

const API = '../api/src/main/java';
const messages = JSON.parse(readFileSync('messages/vi.json', 'utf8'));
const errors = messages.errors;

/** Mã chỉ một màn gặp và màn đó có câu riêng: khoá là chỗ để câu trong messages, script kiểm câu có thật. */
const OWN_TEXT = {
  'student.learn.appBuilder.publish.error': ['APP_ICON_INVALID', 'APP_LIMIT', 'APP_NAME_INVALID', 'APP_VISIBILITY_INVALID', 'LINK_PUBLISH_OFF'],
  'student.learn.appBuilder.translate.error': [
    'STAGE_AI_DAILY_CAP',
    'STAGE_AI_FAILED',
    'STAGE_AI_IP_LIMITED',
    'STAGE_AI_RATE_LIMITED',
    'STAGE_AI_UNAVAILABLE',
    'STAGE_LANGUAGE_INVALID',
    'STAGE_TEXT_INVALID',
    'STAGE_TEXT_NOT_ALLOWED',
    'STAGE_TEXT_TOO_LONG',
  ],
  'centerAdmin.worlds.errors': ['WORLD_ASSET_LIMIT', 'WORLD_IN_USE', 'WORLD_LIMIT', 'WORLD_NAME_INVALID', 'WORLD_VERSION_CONFLICT'],
};

/** Mã người dùng không cần câu riêng, theo lý do. */
const NO_TEXT = {
  'nhập khoá từ ai-service: máy gọi, web không có màn này': [
    'AI_NOT_CONFIGURED',
    'DRAFT_INVALID',
    'DRAFT_NOT_FOUND',
    'MEDIA_BYTES_MISMATCH',
    'MEDIA_CONFLICT',
    'MEDIA_NOT_IMPORTED',
    'MEDIA_NOT_READY',
    'MEDIA_PULL_INCOMPLETE',
    'MEDIA_SHA_MISMATCH',
  ],
  'màn thế giới hiện nguyên câu của api (worldsApi.ts, SERVER_MESSAGE)': ['WORLD_SCENE_INVALID'],
  'lỗi hệ thống: câu chung là đúng': ['INTERNAL_ERROR'],
  'trình duyệt luôn gửi đúng, chỉ công cụ ngoài gặp': ['LENGTH_REQUIRED', 'ORIGIN_NOT_ALLOWED'],
};

/** Mã web tự đặt khi phản hồi không kèm `code` (Caddy lúc deploy, proxy, giới hạn của máy chủ): api không ném nên phép soi Java không thấy, phải giữ tay. */
const STATUS_CODES = ['HTTP_403', 'HTTP_404', 'HTTP_405', 'HTTP_429', 'HTTP_500', 'HTTP_502', 'HTTP_503', 'HTTP_504'];

const exempt = new Set([...Object.values(OWN_TEXT), ...Object.values(NO_TEXT)].flat());
const CODE = '"([A-Z][A-Z0-9_]{2,})"';
const PATTERNS = [
  // new ApiException(status, "CODE", ...), kể cả `điều kiện ? "A" : "B"`.
  new RegExp(`ApiException\\([^";]*?${CODE}(?:\\s*:\\s*${CODE})?`, 'g'),
  new RegExp(`HttpStatus\\.\\w+,\\s*${CODE}`, 'g'),
  new RegExp(`${CODE},\\s*HttpStatus\\.`, 'g'),
  // Hàm và ngoại lệ phụ nhận (mã, câu): invalid("CODE", ...), new Invalid("CODE", ...), reject(...).
  new RegExp(`\\b(?:invalid|Invalid|refuse|reject)\\(\\s*${CODE},`, 'g'),
  // ImageLimits.check(kind, size, "CODE").
  new RegExp(`\\.check\\([^;"]*,\\s*${CODE}\\)`, 'g'),
];

const found = new Map();
const add = (code, file) => found.set(code, (found.get(code) ?? new Set()).add(file));

for (const entry of readdirSync(API, { recursive: true, withFileTypes: true })) {
  if (!entry.isFile() || !entry.name.endsWith('.java')) continue;
  const source = readFileSync(join(entry.parentPath, entry.name), 'utf8');
  // Bộ soi file dự án (.aia, .sb3) trả lý do nội bộ, không phải mã của api.
  if (entry.name.endsWith('Inspector.java')) continue;
  for (const pattern of PATTERNS) {
    for (const match of source.matchAll(pattern)) for (const code of match.slice(1)) if (code) add(code, entry.name);
  }
  // ArenaAdminService ghép "QUESTION_" + lý do.
  for (const match of source.matchAll(/QuestionInvalid\(\s*"([A-Z_]+)"/g)) add(`QUESTION_${match[1]}`, entry.name);
}
found.delete('QUESTION_');

const missing = [...found].filter(([code]) => !(code in errors) && !exempt.has(code)).sort(([a], [b]) => a.localeCompare(b));
const stale = [...exempt].filter((code) => !found.has(code) || code in errors);
for (const [code, files] of missing) console.error(`errors.${code}: chưa có câu (${[...files].join(', ')})`);
for (const code of stale) console.error(`${code} được khai miễn nhưng api không còn trả mã này, hoặc đã có câu ở errors: bỏ khỏi danh sách`);
const lost = Object.entries(OWN_TEXT).flatMap(([path, codes]) => {
  const own = path.split('.').reduce((node, key) => node?.[key], messages);
  return codes.filter((code) => typeof own?.[code] !== 'string').map((code) => `${path}.${code}`);
});
for (const path of lost) console.error(`${path}: khai là có câu riêng nhưng messages không có`);
const dropped = STATUS_CODES.filter((code) => typeof errors[code] !== 'string');
for (const code of dropped) console.error(`errors.${code}: thiếu câu. Lúc deploy người dùng sẽ chỉ thấy "Có lỗi xảy ra"`);
if (missing.length || stale.length || lost.length || dropped.length) process.exit(1);
// Đọc sai thư mục hay đổi cách ném lỗi thì phép kiểm sẽ im lặng: chặn luôn.
if (found.size < 400) {
  console.error(`Chỉ thấy ${found.size} mã lỗi trong ${API}: phép tìm có thể đã hỏng`);
  process.exit(1);
}
console.log(`check-error-codes: ${found.size} mã, ${exempt.size} mã miễn`);
