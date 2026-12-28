// Kiểm tra sáu file ngôn ngữ (messages/*.json) trước khi lên CI: AGENTS.md, mục i18n. `en.json` là chuẩn để so.
// - vi và en: đúng cùng bộ khoá.
// - zh, fr, es, id: đủ mọi khoá của en (trừ phần cố ý chỉ có tiếng Anh, `ENGLISH_ONLY`) và không thừa khoá nào.
// - Mọi chuỗi là ICU hợp lệ (chuỗi hỏng chỉ nổ lúc chạy, khi người dùng mở đúng màn đó), plural và select có nhánh `other`.
// - Cùng tham số `{name}`, thẻ `<b>`, tên nhánh select và số dấu `|` (cả dấu phẩy ở `COMMA_LISTS`) như en (thiếu là chữ trống, lỗi, hay danh sách lệch hàng).
// - Cảnh báo (không đỏ) khi bản zh, fr, es, id của một câu dài hơn ba từ giống hệt tiếng Anh: thường là chưa dịch.
//
// Chạy: npm run i18n (mọi thứ, CI dùng). Cho người dịch:
//   npm run i18n -- --lang fr            chỉ tiếng Pháp so với tiếng Anh
//   npm run i18n -- --only student,auth  chỉ các nhóm khoá ngoài cùng này
// `@formatjs/icu-messageformat-parser` là phụ thuộc của next-intl, cùng parser mà next-intl dùng khi chạy.
import { readFileSync } from 'node:fs';
import { parseArgs } from 'node:util';
import { parse } from '@formatjs/icu-messageformat-parser';

/** Khu Moov admin và hai văn bản pháp lý không dịch sang bốn ngôn ngữ mới: app lấy bản tiếng Anh (`src/i18n/messages.ts`). Khoá kết thúc bằng dấu chấm là cả nhóm. */
const ENGLISH_ONLY = ['moovAdmin.', 'site.legal.terms.', 'site.legal.privacy.', 'site.legal.updated', 'site.legal.draftTitle', 'site.legal.draftBody', 'site.legal.toc'];
/** Chuỗi là danh sách cách nhau bằng dấu phẩy ASCII (code `split(',')`): số phần phải bằng en, dấu phẩy kiểu chữ Trung (，) không tính. */
const COMMA_LISTS = ['student.hub.weekdays', 'site.edu.card3Tags'];
const FULL = ['vi', 'en'];
const PARTIAL = ['zh', 'fr', 'es', 'id'];
const SHOWN = 50;

const { values: options } = parseArgs({ options: { lang: { type: 'string' }, only: { type: 'string' } } });
if (options.lang && ![...FULL, ...PARTIAL].includes(options.lang)) {
  console.error(`check-i18n: --lang phải là một trong ${[...FULL, ...PARTIAL].join(', ')}`);
  process.exit(2);
}
const only = options.only?.split(',').map((name) => name.trim()).filter(Boolean);
/** Tiếng Anh luôn được đọc và kiểm ICU; `--lang vi` hay `en` là kiểm cặp vi và en. */
const targets = !options.lang ? ['vi', ...PARTIAL] : [options.lang === 'en' ? 'vi' : options.lang];

const problems = [];
const warnings = [];

function flatten(value, prefix, lang, out) {
  for (const [key, child] of Object.entries(value)) {
    const path = prefix ? `${prefix}.${key}` : key;
    if (child !== null && typeof child === 'object') flatten(child, path, lang, out);
    else if (typeof child === 'string') out.set(path, child);
    else problems.push(`${path} [${lang}]: giá trị phải là chuỗi`);
  }
  return out;
}

function load(lang) {
  const all = flatten(JSON.parse(readFileSync(`messages/${lang}.json`, 'utf8')), '', lang, new Map());
  return only ? new Map([...all].filter(([key]) => only.includes(key.split('.')[0]))) : all;
}

// Loại nút của parser: 1 argument, 2 number, 3 date, 4 time, 5 select, 6 plural, 8 tag. Chữ trong nhánh `{...}` của select hay plural
// là nội dung, không phải tham số, nên chỉ đi vào nhánh để tìm tham số lồng bên trong.
function shapeOf(nodes, shape = { names: new Set(), selects: new Set() }) {
  for (const node of nodes) {
    if (node.type >= 1 && node.type <= 6) shape.names.add(node.value);
    if (node.type === 8) {
      shape.names.add(`<${node.value}>`);
      shapeOf(node.children, shape);
    }
    if (node.type === 5) shape.selects.add(`${node.value}: ${Object.keys(node.options).sort().join(' ')}`);
    if (node.type === 5 || node.type === 6) {
      for (const option of Object.values(node.options)) shapeOf(option.value, shape);
    }
  }
  return shape;
}

const listed = (set) => [...set].sort().join(', ');
const separators = (text, mark) => text.split(mark).length - 1;

/** Cú pháp của từng chuỗi; chuỗi hỏng không có trong kết quả. */
function parseAll(lang, messages) {
  const shapes = new Map();
  for (const [key, text] of messages) {
    try {
      // Thiếu nhánh `other` cũng là lỗi cú pháp ở đây.
      shapes.set(key, shapeOf(parse(text, { requiresOtherClause: true })));
    } catch (error) {
      problems.push(`${key} [${lang}]: ICU không hợp lệ (${error.message})`);
    }
  }
  return shapes;
}

const en = load('en');
if (only) {
  const known = new Set([...en.keys()].map((key) => key.split('.')[0]));
  const unknown = only.filter((name) => !known.has(name));
  if (unknown.length > 0) {
    console.error(`check-i18n: không có nhóm khoá ${unknown.join(', ')}`);
    process.exit(2);
  }
}
const enShapes = parseAll('en', en);

for (const lang of targets) {
  const messages = load(lang);
  const partial = PARTIAL.includes(lang);
  const englishOnly = (key) => partial && ENGLISH_ONLY.some((entry) => (entry.endsWith('.') ? key.startsWith(entry) : key === entry));
  for (const key of en.keys()) if (!messages.has(key) && !englishOnly(key)) problems.push(`${key}: có ở en, thiếu ở ${lang}`);
  for (const key of messages.keys()) if (!en.has(key)) problems.push(`${key}: có ở ${lang}, thiếu ở en`);

  const shapes = parseAll(lang, messages);
  for (const [key, shape] of shapes) {
    const base = enShapes.get(key);
    if (!base) continue;
    const text = messages.get(key);
    const english = en.get(key);
    if (listed(shape.names) !== listed(base.names)) problems.push(`${key}: tham số lệch, ${lang} {${listed(shape.names)}} và en {${listed(base.names)}}`);
    // Tiếng Việt được bỏ hẳn một `select` mà tiếng Anh cần (tên tháng: "Th{month}"), nhưng select nào có thì phải giống en.
    const selectsDiffer = partial ? listed(shape.selects) !== listed(base.selects) : [...shape.selects].some((entry) => !base.selects.has(entry));
    if (selectsDiffer) problems.push(`${key}: nhánh select lệch, ${lang} [${listed(shape.selects)}] và en [${listed(base.selects)}]`);
    for (const mark of COMMA_LISTS.includes(key) ? ['|', ','] : ['|']) {
      if (separators(text, mark) !== separators(english, mark)) problems.push(`${key}: số dấu ${mark} lệch, ${lang} ${separators(text, mark)} và en ${separators(english, mark)}`);
    }
    // Chỉ đếm chữ: bỏ tham số, thẻ và ký hiệu.
    if (partial && text === english && (english.replace(/\{[^{}]*\}|<[^>]*>/g, ' ').match(/\p{L}[\p{L}\p{N}'’-]*/gu)?.length ?? 0) > 3) {
      warnings.push(`${key} [${lang}]: giống hệt tiếng Anh`);
    }
  }
}

const report = (lines) => lines.slice(0, SHOWN).map((line) => ` - ${line}`).join('\n') + (lines.length > SHOWN ? `\n ... và ${lines.length - SHOWN} dòng nữa` : '');
if (warnings.length > 0) console.warn(`check-i18n: ${warnings.length} cảnh báo\n${report(warnings)}`);
if (problems.length > 0) {
  console.error(`check-i18n: ${problems.length} vấn đề\n${report(problems)}`);
  process.exit(1);
}
console.log(`check-i18n: ${en.size} chuỗi tiếng Anh, ${[...new Set(['en', ...targets])].join(', ')} khớp khoá, tham số và cú pháp`);
