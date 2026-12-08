import { expect, test } from '@playwright/test';
import { toJavaScript, toPython } from '../src/features/workshop/codeView';
import { AppRuntime, type Host } from '../src/features/workshop/interpreter';
import { EMPTY_PROJECT, addComponent, checkBlocks, countBlocks, removeComponent, renameComponent, type Expr, type Project, type Stmt, type TopBlock } from '../src/features/workshop/model';
import { MAX_BYTES, clearProjectData, MAX_ENTRIES, MAX_TAG, MAX_TEXT, TinyDb, memoryBackend, type Backend } from '../src/features/workshop/tinyDb';

// Nhóm 10, A3: TinyDB (kho khoá-giá trị ở máy em). Thuần TypeScript, không cần trình duyệt hay api.

const num = (value: number): Expr => ({ type: 'num', value });
const text = (value: string): Expr => ({ type: 'text', value });
const get = (tag: string, fallback: Expr, component = 'TinyDB1'): Expr => ({ type: 'db_get', component, tag: text(tag), fallback });
const store = (tag: string, value: Expr, component = 'TinyDB1'): Stmt => ({ type: 'call', component, method: 'StoreValue', args: [text(tag), value] });
const setLabel = (value: Expr): Stmt => ({ type: 'set_prop', component: 'Label1', prop: 'Text', value });
const init = (body: Stmt[]): TopBlock => ({ type: 'event', component: 'Screen1', event: 'Initialize', body });

function projectWith(blocks: TopBlock[], dbs = 1): Project {
  let project: Project = EMPTY_PROJECT;
  project = addComponent(project, 'Label', null).project;
  for (let i = 0; i < dbs; i++) project = addComponent(project, 'TinyDB', null).project;
  return { ...project, blocks };
}

function host(errors: string[], data?: TinyDb): Host {
  return { onChange: () => undefined, onError: (m) => errors.push(m), playSound: () => undefined, stopSound: () => undefined, showAlert: () => undefined, showChoose: () => undefined, speak: () => undefined, stopSpeaking: () => undefined, data };
}

function run(project: Project, data?: TinyDb) {
  const errors: string[] = [];
  const runtime = new AppRuntime(project, host(errors, data));
  runtime.start();
  return { runtime, errors, label: () => runtime.get('Label1', 'Text') };
}

test('lưu một lần chạy thì lần chạy sau (cùng ngăn) đọc lại được; chưa có thì ra giá trị mặc định', () => {
  const backend = memoryBackend();
  const first = run(projectWith([init([setLabel(get('diem', text('chưa có'))), store('diem', num(42)), setLabel(get('diem', text('chưa có')))])]), new TinyDb(backend));
  expect(first.errors).toEqual([]);
  // Thuộc tính Text luôn là chữ nên số 42 hiện thành "42"; kiểu gốc được kiểm trực tiếp ở dưới.
  expect(first.label()).toBe('42');
  const second = run(projectWith([init([setLabel(get('diem', text('chưa có')))])]), new TinyDb(backend));
  expect(second.label()).toBe('42');
  // Ngăn khác không thấy dữ liệu.
  const other = run(projectWith([init([setLabel(get('diem', text('chưa có')))])]), new TinyDb(memoryBackend()));
  expect(other.label()).toBe('chưa có');
});

test('số, chữ, đúng/sai giữ nguyên kiểu; ClearTag chỉ xoá một khoá, ClearAll chỉ xoá TinyDB của nó', () => {
  const data = new TinyDb(memoryBackend());
  const project = projectWith(
    [init([store('a', num(1)), store('b', text('xin chào')), store('c', { type: 'bool', value: true }), store('a', num(2), 'TinyDB2'), { type: 'call', component: 'TinyDB1', method: 'ClearTag', args: [text('a')] }])],
    2,
  );
  const result = run(project, data);
  expect(result.errors).toEqual([]);
  expect(data.get('TinyDB1', 'a')).toBeUndefined();
  expect(data.get('TinyDB1', 'b')).toBe('xin chào');
  expect(data.get('TinyDB1', 'c')).toBe(true);
  expect(data.get('TinyDB2', 'a')).toBe(2);
  expect(data.clear('TinyDB1')).toBeNull();
  expect(data.get('TinyDB1', 'b')).toBeUndefined();
  expect(data.get('TinyDB2', 'a')).toBe(2);
});

test('danh sách không lưu được; tên khoá và chữ có trần; đầy thì báo lỗi dễ hiểu và dữ liệu cũ còn nguyên', () => {
  const data = new TinyDb(memoryBackend());
  expect(data.set('D', 'x', [1, 2])).toMatch(/danh sách/);
  expect(data.set('D', '', 1)).toMatch(/trống/);
  expect(data.set('D', 'k'.repeat(MAX_TAG + 1), 1)).toMatch(/Tên khoá dài/);
  expect(data.set('D', 'k'.repeat(MAX_TAG), 1)).toBeNull();
  expect(data.set('D', 't', 'x'.repeat(MAX_TEXT + 1))).toMatch(/Chữ lưu dài/);
  expect(data.set('D', 'n', Number.POSITIVE_INFINITY)).toMatch(/vô cực/);
  for (let i = 1; i < MAX_ENTRIES; i++) expect(data.set('D', `k${i}`, i)).toBeNull();
  expect(data.set('D', 'extra', 1)).toMatch(/đầy/);
  // Ghi đè khoá đã có vẫn được khi đã đầy mục.
  expect(data.set('D', 'k1', 'mới')).toBeNull();
  expect(data.get('D', 'k1')).toBe('mới');
  // Trần dung lượng: nhiều mục dài hơn trần byte thì từ chối mục làm vượt.
  const big = new TinyDb(memoryBackend());
  let refused: string | null = null;
  for (let i = 0; i < MAX_ENTRIES && !refused; i++) refused = big.set('D', `m${i}`, 'x'.repeat(MAX_TEXT));
  expect(refused).toMatch(/quá lớn/);
  expect(big.get('D', 'm0')).toBe('x'.repeat(MAX_TEXT));
  expect(MAX_BYTES).toBeGreaterThan(MAX_TEXT);
});

test('lỗi lưu của khối được báo cho em, không bỏ qua lặng lẽ; trình duyệt cấm ghi cũng báo', () => {
  const blocked: Backend = { read: () => null, write: () => { throw new Error('quota'); } };
  const result = run(projectWith([init([store('a', num(1))])]), new TinyDb(blocked));
  expect(result.errors).toHaveLength(1);
  expect(result.errors[0]).toMatch(/Không lưu được dữ liệu/);
  // Lưu danh sách (từ biến) là lỗi dễ hiểu.
  const withList: TopBlock[] = [{ type: 'declare', name: 'ds', value: { type: 'list_create', items: [num(1)] } }, init([store('a', { type: 'get_var', name: 'ds' })])];
  expect(run(projectWith(withList)).errors[0]).toMatch(/danh sách/);
});

test('dữ liệu hỏng hay bị sửa tay trong máy không làm hỏng app', () => {
  for (const raw of ['{không phải json', '[1,2]', 'null', '"x"', '{"TinyDB1/a":{"x":1},"TinyDB1/b":7}']) {
    const data = new TinyDb({ read: () => raw, write: () => undefined });
    expect(data.get('TinyDB1', 'a')).toBeUndefined();
    if (raw.includes('"TinyDB1/b"')) expect(data.get('TinyDB1', 'b')).toBe(7);
  }
  // Khoá lạ kiểu "__proto__" chỉ là một khoá thường.
  const data = new TinyDb(memoryBackend());
  expect(data.set('D', '__proto__', 5)).toBeNull();
  expect(data.get('D', '__proto__')).toBe(5);
  expect(data.get('D', 'toString')).toBeUndefined();
});

test('không có kho từ host thì mỗi lần chạy có kho riêng trong bộ nhớ (Studio)', () => {
  const first = run(projectWith([init([store('a', num(1)), setLabel(get('a', num(0)))])]));
  expect(first.label()).toBe('1');
  const second = run(projectWith([init([setLabel(get('a', num(0)))])]));
  expect(second.label()).toBe('0');
});

test('mô hình: đổi tên TinyDB đổi cả khối đọc; xoá TinyDB xoá khối nhắc tới nó; checkBlocks bắt khối đọc không trỏ vào TinyDB', () => {
  const project = projectWith([init([setLabel(get('a', num(0))), store('a', num(1))])]);
  expect(checkBlocks(project).errors).toBe(0);
  const renamed = renameComponent(project, 'TinyDB1', 'Kho')!;
  expect(JSON.stringify(renamed.blocks)).not.toContain('TinyDB1');
  expect(JSON.stringify(renamed.blocks)).toContain('"component":"Kho"');
  expect(checkBlocks(renamed).errors).toBe(0);
  const removed = removeComponent(project, 'TinyDB1');
  expect(JSON.stringify(removed.blocks)).not.toContain('db_get');
  expect(checkBlocks({ ...project, blocks: [init([setLabel(get('a', num(0), 'Label1'))])] }).errors).toBeGreaterThan(0);
  // Trình xử lý 1 + lệnh đặt 1 + khối đọc (chính nó 1 + tên khoá 1 + giá trị mặc định 1).
  expect(countBlocks([init([setLabel(get('a', num(0)))])])).toBe(1 + 1 + 3);
});

test('Xem code: khối đọc ra GetValue, lệnh lưu ra StoreValue', () => {
  const project = projectWith([init([store('diem', num(5)), setLabel(get('diem', num(0)))])]);
  expect(toJavaScript(project)).toBe(`Screen1.on("Initialize", () => {
  TinyDB1.StoreValue("diem", 5);
  Label1.Text = TinyDB1.GetValue("diem", 0);
});
`);
  expect(toPython(project)).toBe(`@Screen1.on("Initialize")
def Screen1_Initialize():
    TinyDB1.StoreValue("diem", 5)
    Label1.Text = TinyDB1.GetValue("diem", 0)
`);
});

test('đăng xuất xoá dữ liệu TinyDB của dự án, trưng bày và dự án tự do nhưng giữ dữ liệu của app đã cài', () => {
  const store = new Map<string, string>([
    ['moov-app:tinydb:project:c1:a1', '{"TinyDB1/ten":"em A"}'],
    ['moov-app:tinydb:project:c1:a2', '{}'],
    ['moov-app:tinydb:showcase:i1', '{"TinyDB1/ten":"em A"}'],
    ['moov-app:tinydb:free:f1', '{"TinyDB1/ten":"em A"}'],
    ['moov-app:tinydb:showcase-admin:i1', '{}'],
    ['moov-app:tinydb:app:abc', '{"TinyDB1/cao":9}'],
    ['khac', 'x'],
  ]);
  const local = {
    getItem: (key: string) => store.get(key) ?? null,
    setItem: (key: string, value: string) => void store.set(key, value),
    removeItem: (key: string) => void store.delete(key),
    key: (index: number) => [...store.keys()][index] ?? null,
    get length() {
      return store.size;
    },
  };
  // `Object.keys(localStorage)` liệt kê các khoá: bản giả cũng phải làm vậy.
  const proxied = new Proxy(local, { ownKeys: () => [...store.keys()], getOwnPropertyDescriptor: (_t, key) => (store.has(String(key)) ? { enumerable: true, configurable: true, value: store.get(String(key)) } : undefined) });
  (globalThis as unknown as { window: unknown }).window = { localStorage: proxied };
  try {
    clearProjectData();
  } finally {
    delete (globalThis as unknown as { window?: unknown }).window;
  }
  expect([...store.keys()].sort()).toEqual(['khac', 'moov-app:tinydb:app:abc']);
});
