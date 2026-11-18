// Kiểm tra hai file ngôn ngữ (messages/vi.json, messages/en.json) trước khi lên CI: AGENTS.md, mục i18n, đòi mỗi chuỗi có đủ cả
// hai bản. Ba điều được kiểm: (1) hai bản có đúng cùng bộ khoá; (2) mỗi chuỗi là ICU hợp lệ (chuỗi hỏng chỉ nổ lúc chạy,
// khi người dùng mở đúng màn đó); (3) hai bản dùng cùng bộ tham số `{name}` và thẻ `<b>` (thiếu tham số là chữ trống hoặc lỗi).
// `@formatjs/icu-messageformat-parser` là phụ thuộc của next-intl, cùng parser mà next-intl dùng khi chạy.
import { readFileSync } from 'node:fs';
import { parse } from '@formatjs/icu-messageformat-parser';

const FILES = { vi: 'messages/vi.json', en: 'messages/en.json' };
const problems = [];

function flatten(value, prefix, out) {
  for (const [key, child] of Object.entries(value)) {
    const path = prefix ? `${prefix}.${key}` : key;
    if (child !== null && typeof child === 'object') flatten(child, path, out);
    else if (typeof child === 'string') out.set(path, child);
    else problems.push(`${path}: giá trị phải là chuỗi`);
  }
  return out;
}

// Loại nút của parser: 1 argument, 2 number, 3 date, 4 time, 5 select, 6 plural, 8 tag. Chữ trong nhánh `{...}` của select hay plural
// là nội dung, không phải tham số, nên chỉ đi vào nhánh để tìm tham số lồng bên trong.
function argumentsOf(nodes, names = new Set()) {
  for (const node of nodes) {
    if (node.type >= 1 && node.type <= 6) names.add(node.value);
    if (node.type === 8) {
      names.add(`<${node.value}>`);
      argumentsOf(node.children, names);
    }
    if (node.type === 5 || node.type === 6) {
      for (const option of Object.values(node.options)) argumentsOf(option.value, names);
    }
  }
  return names;
}

const messages = {};
for (const [lang, file] of Object.entries(FILES)) {
  messages[lang] = flatten(JSON.parse(readFileSync(file, 'utf8')), '', new Map());
}

const { vi, en } = messages;
for (const key of vi.keys()) if (!en.has(key)) problems.push(`${key}: có ở vi, thiếu ở en`);
for (const key of en.keys()) if (!vi.has(key)) problems.push(`${key}: có ở en, thiếu ở vi`);

const parsed = { vi: new Map(), en: new Map() };
for (const lang of Object.keys(FILES)) {
  for (const [key, text] of messages[lang]) {
    try {
      parsed[lang].set(key, argumentsOf(parse(text)));
    } catch (error) {
      problems.push(`${key} [${lang}]: ICU không hợp lệ (${error.message})`);
    }
  }
}
for (const [key, names] of parsed.vi) {
  const other = parsed.en.get(key);
  if (!other) continue;
  const a = [...names].sort().join(', ');
  const b = [...other].sort().join(', ');
  if (a !== b) problems.push(`${key}: tham số lệch, vi {${a}} và en {${b}}`);
}

if (problems.length > 0) {
  console.error(`check-i18n: ${problems.length} vấn đề\n${problems.map((p) => ` - ${p}`).join('\n')}`);
  process.exit(1);
}
console.log(`check-i18n: ${vi.size} chuỗi, vi và en khớp khoá và tham số`);
