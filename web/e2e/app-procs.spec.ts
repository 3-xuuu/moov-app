import { expect, test } from '@playwright/test';
import { AppRuntime, type Host } from '../src/features/workshop/interpreter';
import { EMPTY_PROJECT, MAX_PARAMS, addComponent, checkBlocks, countBlocks, removeComponent, renameComponent, removeScreen, addScreen, type Expr, type Project, type Stmt, type TopBlock } from '../src/features/workshop/model';

// Nhóm 10, A2: thủ tục có tham số và bốn thành phần mới (Slider, CheckBox, Notifier, TextToSpeech). Thuần TypeScript, không cần trình duyệt hay api.

type Log = { errors: string[]; alerts: string[]; chooses: { component: string; message: string; first: string; second: string }[]; spoken: string[]; stops: number };
function recorder(): { host: Host; log: Log } {
  const log: Log = { errors: [], alerts: [], chooses: [], spoken: [], stops: 0 };
  const host: Host = {
    onChange: () => undefined,
    onError: (m) => log.errors.push(m),
    playSound: () => undefined,
    stopSound: () => undefined,
    showAlert: (m) => log.alerts.push(m),
    showChoose: (component, message, first, second) => log.chooses.push({ component, message, first, second }),
    speak: (text) => log.spoken.push(text),
    stopSpeaking: () => log.stops++,
  };
  return { host, log };
}

const num = (value: number): Expr => ({ type: 'num', value });
const text = (value: string): Expr => ({ type: 'text', value });
const v = (name: string): Expr => ({ type: 'get_var', name });
const setText = (component: string, value: Expr): Stmt => ({ type: 'set_prop', component, prop: 'Text', value });
const proc = (name: string, params: string[], body: Stmt[]): TopBlock => ({ type: 'proc_def', name, params, body });
const callProc = (name: string, ...args: Expr[]): Stmt => ({ type: 'proc_call', name, args });
const on = (component: string, event: string, body: Stmt[]): TopBlock => ({ type: 'event', component, event, body });

function withComponents(types: ('Label' | 'Slider' | 'CheckBox' | 'Notifier' | 'TextToSpeech' | 'Button')[], blocks: TopBlock[]): Project {
  let project: Project = EMPTY_PROJECT;
  for (const type of types) project = addComponent(project, type, null).project;
  return { ...project, blocks };
}

test('thủ tục nhận tham số, tham số che biến toàn cục cùng tên và không rò ra ngoài', () => {
  const project = withComponents(['Label', 'Button'], [
    { type: 'declare', name: 'ten', value: text('toàn cục') },
    proc('chao', ['ten', 'tuoi'], [setText('Label1', { type: 'join', parts: [v('ten'), text(' '), v('tuoi')] })]),
    on('Button1', 'Click', [callProc('chao', text('Bé'), num(7)), { type: 'set_prop', component: 'Button1', prop: 'Text', value: v('ten') }]),
  ]);
  expect(checkBlocks(project)).toEqual({ errors: 0, warnings: 0 });
  const { host, log } = recorder();
  const runtime = new AppRuntime(project, host);
  runtime.start();
  runtime.fire('Button1', 'Click');
  expect(log.errors).toEqual([]);
  expect(runtime.get('Label1', 'Text')).toBe('Bé 7');
  // Sau khi thủ tục xong, `ten` là biến toàn cục như cũ.
  expect(runtime.get('Button1', 'Text')).toBe('toàn cục');
});

test('gán cho tham số chỉ đổi bản của thủ tục; thủ tục gọi thủ tục; thứ tự khai không quan trọng', () => {
  const project = withComponents(['Label'], [
    { type: 'declare', name: 'x', value: num(1) },
    on('Screen1', 'Initialize', [callProc('ngoai', num(10))]),
    proc('ngoai', ['x'], [{ type: 'set_var', name: 'x', value: { type: 'math', op: '+', a: v('x'), b: num(1) } }, callProc('trong', v('x')), setText('Label1', v('x'))]),
    proc('trong', ['y'], [{ type: 'set_var', name: 'x', value: v('y') }]),
  ]);
  expect(checkBlocks(project).errors).toBe(0);
  const { host, log } = recorder();
  const runtime = new AppRuntime(project, host);
  runtime.start();
  expect(log.errors).toEqual([]);
  // `ngoai` đặt x cục bộ thành 11; `trong` không có tham số x nên đặt biến TOÀN CỤC x = 11; Label hiện x cục bộ của `ngoai`.
  expect(runtime.get('Label1', 'Text')).toBe('11');
});

test('thủ tục tự gọi mãi dừng với lời báo, không treo; số bước vẫn bị chặn', () => {
  const forever = withComponents([], [proc('lap', [], [callProc('lap')]), on('Screen1', 'Initialize', [callProc('lap')])]);
  const { host, log } = recorder();
  new AppRuntime(forever, host).start();
  expect(log.errors).toHaveLength(1);
  expect(log.errors[0]).toContain('quá sâu');
  const wide = withComponents([], [proc('p', [], [{ type: 'repeat', times: num(4000), body: [callProc('q')] }]), proc('q', [], [{ type: 'repeat', times: num(4000), body: [] }]), on('Screen1', 'Initialize', [callProc('p')])]);
  const second = recorder();
  new AppRuntime(wide, second.host).start();
  expect(second.log.errors[0]).toContain('quá nhiều bước');
});

test('kiểm khối: lệnh gọi thủ tục sai tên hay sai số đối số, tham số ngoài thủ tục, trùng tên, quá số lượng', () => {
  const bad = (blocks: TopBlock[]) => checkBlocks(withComponents([], blocks)).errors;
  expect(bad([on('Screen1', 'Initialize', [callProc('ghost')])])).toBe(1);
  expect(bad([proc('p', ['a'], []), on('Screen1', 'Initialize', [callProc('p')])])).toBe(1);
  expect(bad([proc('p', ['a'], []), on('Screen1', 'Initialize', [callProc('p', num(1), num(2))])])).toBe(1);
  expect(bad([proc('p', [], []), proc('p', [], [])])).toBe(1);
  expect(bad([proc('p', ['a', 'a'], [])])).toBe(1);
  expect(bad([proc('p', ['a', 'b', 'c', 'd'], [])])).toBe(1);
  expect(MAX_PARAMS).toBe(3);
  // Tham số của p không dùng được trong q.
  expect(bad([proc('p', ['a'], []), proc('q', [], [{ type: 'set_var', name: 'a', value: num(1) }])])).toBe(1);
  expect(bad(Array.from({ length: 11 }, (_, i) => proc(`p${i}`, [], [])))).toBe(1);
  // Thủ tục trống chỉ là cảnh báo.
  expect(checkBlocks(withComponents([], [proc('p', [], [])]))).toEqual({ errors: 0, warnings: 1 });
});

test('Slider: kéo thì kẹp giữa hai đầu và gọi ValueChanged; đảo đầu vẫn kẹp đúng', () => {
  const project = withComponents(['Slider', 'Label'], [on('Slider1', 'ValueChanged', [setText('Label1', { type: 'get_prop', component: 'Slider1', prop: 'Value' })])]);
  const { host, log } = recorder();
  const runtime = new AppRuntime(project, host);
  runtime.start();
  expect(runtime.get('Slider1', 'Value')).toBe(50);
  runtime.slide('Slider1', 70);
  expect(runtime.get('Label1', 'Text')).toBe('70');
  runtime.slide('Slider1', 500);
  expect(runtime.get('Slider1', 'Value')).toBe(100);
  runtime.slide('Slider1', -5);
  expect(runtime.get('Slider1', 'Value')).toBe(0);
  const flipped = withComponents(['Slider'], []);
  flipped.design.components[0].props = { Min: 100, Max: 0, Value: 10 };
  const other = new AppRuntime(flipped, recorder().host);
  other.start();
  other.slide('Slider1', 150);
  expect(other.get('Slider1', 'Value')).toBe(100);
  expect(log.errors).toEqual([]);
});

test('CheckBox: bật tắt đổi Checked và gọi Changed; khối đặt Checked được', () => {
  const project = withComponents(['CheckBox', 'Label'], [on('CheckBox1', 'Changed', [setText('Label1', { type: 'get_prop', component: 'CheckBox1', prop: 'Checked' })])]);
  const runtime = new AppRuntime(project, recorder().host);
  runtime.start();
  expect(runtime.get('CheckBox1', 'Checked')).toBe(false);
  runtime.toggle('CheckBox1', true);
  expect(runtime.get('CheckBox1', 'Checked')).toBe(true);
  expect(runtime.get('Label1', 'Text')).toBe('đúng');
  const setter = withComponents(['CheckBox'], [on('Screen1', 'Initialize', [{ type: 'set_prop', component: 'CheckBox1', prop: 'Checked', value: { type: 'bool', value: true } }])]);
  const second = new AppRuntime(setter, recorder().host);
  second.start();
  expect(second.get('CheckBox1', 'Checked')).toBe(true);
});

test('Notifier: báo và hỏi chọn; chọn xong ghi Choice rồi gọi AfterChoosing', () => {
  const project = withComponents(['Notifier', 'Label'], [
    on('Screen1', 'Initialize', [
      { type: 'call', component: 'Notifier1', method: 'ShowAlert', args: [text('Xin chào')] },
      { type: 'call', component: 'Notifier1', method: 'ShowChooseDialog', args: [text('Thích gì?'), text('Mèo'), text('Chó')] },
    ]),
    on('Notifier1', 'AfterChoosing', [setText('Label1', { type: 'get_prop', component: 'Notifier1', prop: 'Choice' })]),
  ]);
  expect(checkBlocks(project).errors).toBe(0);
  const { host, log } = recorder();
  const runtime = new AppRuntime(project, host);
  runtime.start();
  expect(log.errors).toEqual([]);
  expect(log.alerts).toEqual(['Xin chào']);
  expect(log.chooses).toEqual([{ component: 'Notifier1', message: 'Thích gì?', first: 'Mèo', second: 'Chó' }]);
  runtime.choose('Notifier1', 'Chó');
  expect(runtime.get('Label1', 'Text')).toBe('Chó');
  // Choice là thuộc tính chỉ đọc khi chạy, không đặt được bằng khối.
  const writes = withComponents(['Notifier'], [on('Screen1', 'Initialize', [{ type: 'set_prop', component: 'Notifier1', prop: 'Choice', value: text('x') }])]);
  expect(checkBlocks(writes).errors).toBe(1);
  // Câu dài bị cắt gọn.
  const long = withComponents(['Notifier'], [on('Screen1', 'Initialize', [{ type: 'call', component: 'Notifier1', method: 'ShowAlert', args: [text('a'.repeat(400))] }])]);
  const second = recorder();
  new AppRuntime(long, second.host).start();
  expect(second.log.alerts[0]).toHaveLength(200);
});

test('TextToSpeech: đọc và dừng; sai số đối số là lỗi', () => {
  const project = withComponents(['TextToSpeech'], [
    on('Screen1', 'Initialize', [
      { type: 'call', component: 'TextToSpeech1', method: 'Speak', args: [{ type: 'join', parts: [text('Điểm '), num(9)] }] },
      { type: 'call', component: 'TextToSpeech1', method: 'Stop' },
    ]),
  ]);
  const { host, log } = recorder();
  new AppRuntime(project, host).start();
  expect(log.spoken).toEqual(['Điểm 9']);
  expect(log.stops).toBe(1);
  const noArg = withComponents(['TextToSpeech'], [on('Screen1', 'Initialize', [{ type: 'call', component: 'TextToSpeech1', method: 'Speak' }])]);
  expect(checkBlocks(noArg).errors).toBe(1);
  const run = recorder();
  new AppRuntime(noArg, run.host).start();
  expect(run.log.errors[0]).toContain('Không gọi được');
  // Tên phương thức lạ như "toString" không lọt qua bảng phương thức.
  const proto = withComponents(['TextToSpeech'], [on('Screen1', 'Initialize', [{ type: 'call', component: 'TextToSpeech1', method: 'toString' }])]);
  expect(checkBlocks(proto).errors).toBe(1);
});

test('xoá thành phần dọn khối nhắc tới nó trong đối số và trong thủ tục; đổi tên cập nhật đối số; đếm khối', () => {
  const project = withComponents(['Label', 'Notifier'], [
    proc('p', ['a'], [{ type: 'call', component: 'Notifier1', method: 'ShowAlert', args: [{ type: 'get_prop', component: 'Label1', prop: 'Text' }] }, setText('Label1', v('a'))]),
    on('Screen1', 'Initialize', [callProc('p', { type: 'get_prop', component: 'Label1', prop: 'Text' }), { type: 'call', component: 'Notifier1', method: 'ShowAlert', args: [text('x')] }]),
  ]);
  // proc_def 1 + (call 1 + get_prop 1) + (set_prop 1 + get_var 1) ; event 1 + (proc_call 1 + get_prop 1) + (call 1 + text 1)
  expect(countBlocks(project.blocks)).toBe(1 + 2 + 2 + 1 + 2 + 2);
  const renamed = renameComponent(project, 'Label1', 'Diem');
  expect(renamed).not.toBeNull();
  const def = renamed!.blocks[0];
  expect(def.type === 'proc_def' && def.body[0].type === 'call' && def.body[0].args?.[0]).toEqual({ type: 'get_prop', component: 'Diem', prop: 'Text' });
  const removed = removeComponent(project, 'Label1');
  const after = removed.blocks[0];
  expect(after.type === 'proc_def' && after.body.map((s) => s.type)).toEqual([]);
  const handler = removed.blocks[1];
  expect(handler.type === 'event' && handler.body.map((s) => s.type)).toEqual(['call']);
  expect(checkBlocks(removed).errors).toBe(0);
});

test('xoá màn hình bỏ lệnh mở màn trong thân thủ tục', () => {
  let project = withComponents([], []);
  project = addScreen(project).project;
  project = { ...project, blocks: [proc('mo', [], [{ type: 'open_screen', screen: 'Screen2' }, { type: 'close_screen' }])] };
  const after = removeScreen(project, 'Screen2');
  const def = after.blocks[0];
  expect(def.type === 'proc_def' && def.body.map((s) => s.type)).toEqual(['close_screen']);
});

test('Slider mới chạy đã nằm giữa hai đầu (giá trị mặc định 50 không vượt Max)', () => {
  const project = withComponents(['Slider'], []);
  project.design.components[0].props = { Min: 0, Max: 10 };
  const runtime = new AppRuntime(project, recorder().host);
  runtime.start();
  expect(runtime.get('Slider1', 'Value')).toBe(10);
});

test('hai màn có nút mở nhau không đầy ngăn xếp: mở màn đang nằm bên dưới là quay về nó', () => {
  let project = withComponents(['Button'], []);
  project = addScreen(project).project;
  project = { ...project, design: { ...project.design, components: [...project.design.components, { id: 'Back', type: 'Button', parent: null, props: {}, screen: 'Screen2' }] } };
  project = {
    ...project,
    blocks: [on('Button1', 'Click', [{ type: 'open_screen', screen: 'Screen2' }]), on('Back', 'Click', [{ type: 'open_screen', screen: 'Screen1' }])],
  };
  const { host, log } = recorder();
  const runtime = new AppRuntime(project, host);
  runtime.start();
  for (let i = 0; i < 30; i++) {
    runtime.fire('Button1', 'Click');
    expect(runtime.screen).toBe('Screen2');
    runtime.fire('Back', 'Click');
    expect(runtime.screen).toBe('Screen1');
  }
  expect(log.errors).toEqual([]);
  // close_screen sau đó không có màn nào bên dưới: ở yên.
  runtime.fire('Button1', 'Click');
  expect(runtime.screen).toBe('Screen2');
});
