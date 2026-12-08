import type { Expr, Project, Stmt, TopBlock } from './model';

/**
 * "Xem code" của Xưởng App (L1): đổi cây khối thành JavaScript hay Python để em ĐỌC (hàm thuần, không chạy mã, không gọi mạng). Đây là bản dịch dễ đọc chứ không phải mã chạy
 * được: tên thành phần là đối tượng (`Button1.Text`), sự kiện là `Button1.on("Click", ...)`, khối đúng sai ra `true`/`True` chứ không ra "đúng/sai" như app. Thứ tự: biến toàn cục,
 * thủ tục, rồi trình xử lý sự kiện, mỗi nhóm theo thứ tự trong dự án. Mỗi loại khối của `model.ts` có đúng một dạng dòng mã (golden test ở `e2e/code-view.spec.ts`: thêm khối mới
 * thì thêm ca).
 */
type Lang = 'js' | 'py';

export function toJavaScript(project: Project): string {
  return emit(project, 'js');
}

export function toPython(project: Project): string {
  return emit(project, 'py');
}

const INDENT: Record<Lang, string> = { js: '  ', py: '    ' };

function emit(project: Project, lang: Lang): string {
  const js = lang === 'js';
  const declares = project.blocks.filter((b): b is Extract<TopBlock, { type: 'declare' }> => b.type === 'declare');
  const procs = project.blocks.filter((b): b is Extract<TopBlock, { type: 'proc_def' }> => b.type === 'proc_def');
  const events = project.blocks.filter((b): b is Extract<TopBlock, { type: 'event' }> => b.type === 'event');
  const globals = new Set(declares.map((d) => d.name));
  const sections: string[] = [];
  const taken = usedNames(project);

  const wrapBody = (head: string, block: Stmt[], locals: ReadonlySet<string>, close: string): string => {
    const inner = body(block, 1, 0, lang, taken);
    // Python: biến toàn cục mà thủ tục hay trình xử lý gán lại phải khai `global`, không thì Python coi là biến cục bộ mới.
    const assigned = js ? [] : [...assignedNames(block)].filter((name) => globals.has(name) && !locals.has(name));
    const prefix = assigned.length > 0 ? [`${INDENT[lang]}global ${assigned.join(', ')}`] : [];
    const all = [...prefix, ...inner];
    if (js) return [head, ...all, close].join('\n');
    return [head, ...(all.length > 0 ? all : [`${INDENT[lang]}pass`])].join('\n');
  };

  if (!js && usesRandom(project)) sections.push('import random');
  if (declares.length > 0) sections.push(declares.map((d) => (js ? `let ${d.name} = ${expr(d.value, lang, true)};` : `${d.name} = ${expr(d.value, lang, true)}`)).join('\n'));
  for (const proc of procs) {
    const params = proc.params.join(', ');
    sections.push(wrapBody(js ? `function ${proc.name}(${params}) {` : `def ${proc.name}(${params}):`, proc.body, new Set(proc.params), '}'));
  }
  for (const event of events) {
    const head = js ? `${event.component}.on(${JSON.stringify(event.event)}, () => {` : `@${event.component}.on(${JSON.stringify(event.event)})\ndef ${event.component}_${event.event}():`;
    sections.push(wrapBody(head, event.body, new Set(), '});'));
  }
  return sections.join('\n\n') + (sections.length > 0 ? '\n' : '');
}

/** Tên biến được gán (`set_var`) ở bất kỳ tầng nào trong một thân lệnh. */
function assignedNames(list: Stmt[]): Set<string> {
  const names = new Set<string>();
  const walk = (stmts: Stmt[]) => {
    for (const stmt of stmts) {
      if (stmt.type === 'set_var') names.add(stmt.name);
      else if (stmt.type === 'if') {
        walk(stmt.then);
        walk(stmt.else);
      } else if (stmt.type === 'repeat' || stmt.type === 'while') walk(stmt.body);
    }
  };
  walk(list);
  return names;
}

function usesRandom(project: Project): boolean {
  return JSON.stringify(project.blocks).includes('"random_int"');
}

function body(list: Stmt[], depth: number, loops: number, lang: Lang, taken: ReadonlySet<string>): string[] {
  const js = lang === 'js';
  const pad = INDENT[lang].repeat(depth);
  const out: string[] = [];
  const nested = (inner: Stmt[], nextLoops = loops) => {
    const rows = body(inner, depth + 1, nextLoops, lang, taken);
    return rows.length > 0 || js ? rows : [`${INDENT[lang].repeat(depth + 1)}pass`];
  };
  for (const stmt of list) {
    switch (stmt.type) {
      case 'set_prop':
        out.push(`${pad}${stmt.component}.${stmt.prop} = ${expr(stmt.value, lang, true)}${js ? ';' : ''}`);
        break;
      case 'call':
        out.push(`${pad}${stmt.component}.${stmt.method}(${(stmt.args ?? []).map((arg) => expr(arg, lang, true)).join(', ')})${js ? ';' : ''}`);
        break;
      case 'proc_call':
        out.push(`${pad}${stmt.name}(${stmt.args.map((arg) => expr(arg, lang, true)).join(', ')})${js ? ';' : ''}`);
        break;
      case 'if':
        out.push(js ? `${pad}if (${expr(stmt.cond, lang, true)}) {` : `${pad}if ${expr(stmt.cond, lang, true)}:`, ...nested(stmt.then));
        if (js) {
          if (stmt.else.length > 0) out.push(`${pad}} else {`, ...nested(stmt.else));
          out.push(`${pad}}`);
        } else if (stmt.else.length > 0) {
          out.push(`${pad}else:`, ...nested(stmt.else));
        }
        break;
      case 'repeat': {
        // Mã đếm từ 0 tới `times`; bộ chạy làm tròn xuống và kẹp từ 0 (số lẻ hay âm ghi rõ ra, để Python không nhận `range(2.5)`).
        const literal = stmt.times.type === 'num';
        const times = stmt.times.type === 'num' ? String(Math.max(0, Math.floor(stmt.times.value))) : expr(stmt.times, lang, true);
        const v = loopName(loops, taken);
        if (js) {
          out.push(`${pad}for (let ${v} = 0; ${v} < ${times}; ${v}++) {`, ...nested(stmt.body, loops + 1), `${pad}}`);
        } else {
          out.push(`${pad}for ${v} in range(${literal ? times : `int(${times})`}):`, ...nested(stmt.body, loops + 1));
        }
        break;
      }
      case 'while':
        out.push(js ? `${pad}while (${expr(stmt.cond, lang, true)}) {` : `${pad}while ${expr(stmt.cond, lang, true)}:`, ...nested(stmt.body));
        if (js) out.push(`${pad}}`);
        break;
      case 'set_var':
        out.push(`${pad}${stmt.name} = ${expr(stmt.value, lang, true)}${js ? ';' : ''}`);
        break;
      case 'list_add':
        out.push(`${pad}${stmt.name}.${js ? 'push' : 'append'}(${expr(stmt.item, lang, true)})${js ? ';' : ''}`);
        break;
      case 'open_screen':
        out.push(`${pad}${js ? 'openScreen' : 'open_screen'}(${JSON.stringify(stmt.screen)})${js ? ';' : ''}`);
        break;
      case 'close_screen':
        out.push(`${pad}${js ? 'closeScreen();' : 'close_screen()'}`);
        break;
    }
  }
  return out;
}

/** Mọi tên em đã đặt (biến, tham số, thành phần): tên biến vòng lặp không được trùng chúng, không thì mã hiện ra sai nghĩa (`for (let i = 0; i < i; ...)`). */
function usedNames(project: Project): Set<string> {
  const names = new Set<string>();
  const walk = (node: unknown) => {
    if (Array.isArray(node)) node.forEach(walk);
    else if (node && typeof node === 'object') {
      for (const [key, value] of Object.entries(node)) {
        if ((key === 'name' || key === 'component') && typeof value === 'string') names.add(value);
        else if (key === 'params' && Array.isArray(value)) value.forEach((param) => typeof param === 'string' && names.add(param));
        else walk(value);
      }
    }
  };
  walk(project.blocks);
  return names;
}

/** Tên biến vòng lặp theo độ lồng: i, j, k, rồi i3, i4... bỏ qua tên đã bị em dùng (vòng lặp lồng nhau cần tên riêng). */
function loopName(depth: number, taken: ReadonlySet<string>): string {
  let seen = -1;
  for (let n = 0; ; n++) {
    const name = ['i', 'j', 'k'][n] ?? `i${n}`;
    if (taken.has(name)) continue;
    seen++;
    if (seen === depth) return name;
  }
}

const COMPOUND = new Set(['math', 'compare', 'logic', 'not']);

/** Biểu thức; `top` là không cần ngoặc quanh nó. Biểu thức ghép (phép tính, so sánh, logic) lồng trong biểu thức khác được bọc ngoặc cho khỏi nhầm thứ tự. */
function expr(e: Expr, lang: Lang, top = false): string {
  const js = lang === 'js';
  const wrap = (child: Expr) => {
    const text = expr(child, lang, true);
    // `!x` và `not x` đứng cạnh `&&`, `and` thì không cần ngoặc (đúng thứ tự ưu tiên ở cả hai ngôn ngữ).
    if (child.type === 'not' && e.type === 'logic') return text;
    return COMPOUND.has(child.type) || (!js && child.type === 'join') ? `(${text})` : text;
  };
  switch (e.type) {
    case 'num':
      return String(e.value);
    case 'text':
      return JSON.stringify(e.value);
    case 'bool':
      return js ? String(e.value) : e.value ? 'True' : 'False';
    case 'get_prop':
      return `${e.component}.${e.prop}`;
    case 'get_var':
      return e.name;
    case 'math':
    case 'compare': {
      const text = `${wrap(e.a)} ${e.op} ${wrap(e.b)}`;
      return top ? text : `(${text})`;
    }
    case 'logic': {
      const op = e.op === 'and' ? (js ? '&&' : 'and') : js ? '||' : 'or';
      const text = `${wrap(e.a)} ${op} ${wrap(e.b)}`;
      return top ? text : `(${text})`;
    }
    case 'not':
      return js ? `!${wrap(e.a)}` : `not ${wrap(e.a)}`;
    case 'text_length':
    case 'list_length':
      // `5.length` không phải mã hợp lệ: số đứng trước dấu chấm cần ngoặc.
      return js ? `${e.a.type === 'num' ? `(${expr(e.a, lang, true)})` : wrap(e.a)}.length` : `len(${expr(e.a, lang, true)})`;
    case 'join': {
      if (e.parts.every((part) => part.type === 'text')) return JSON.stringify(e.parts.map((part) => (part.type === 'text' ? part.value : '')).join(''));
      if (js) {
        const inner = e.parts.map((part) => (part.type === 'text' ? part.value.replace(/[\\`]/g, '\\$&').replace(/\$\{/g, '\\${').replace(/\n/g, '\\n') : `\${${expr(part, lang, true)}}`)).join('');
        return `\`${inner}\``;
      }
      const joined = e.parts.map((part) => (part.type === 'text' ? JSON.stringify(part.value) : `str(${expr(part, lang, true)})`)).join(' + ');
      return top ? joined : `(${joined})`;
    }
    case 'random_int':
      return js ? `randomInt(${expr(e.from, lang, true)}, ${expr(e.to, lang, true)})` : `random.randint(${expr(e.from, lang, true)}, ${expr(e.to, lang, true)})`;
    case 'list_create':
      return `[${e.items.map((item) => expr(item, lang, true)).join(', ')}]`;
    case 'list_get':
      // Khối đánh số từ 1, mã đánh số từ 0.
      // Chỉ số bằng số: bộ chạy làm tròn xuống; dưới 1 là lỗi lúc chạy nên ghi nguyên phép trừ (không thu thành `[-1]` đọc ngược từ cuối).
      if (e.index.type === 'num') {
        const n = Math.floor(e.index.value);
        return `${e.name}[${n >= 1 ? String(n - 1) : `${n} - 1`}]`;
      }
      return `${e.name}[${wrap(e.index)} - 1]`;
    case 'db_get':
      return `${e.component}.GetValue(${expr(e.tag, lang, true)}, ${expr(e.fallback, lang, true)})`;
  }
}
