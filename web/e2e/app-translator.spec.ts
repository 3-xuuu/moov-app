import { expect, test } from '@playwright/test';
import { toJavaScript, toPython } from '../src/features/workshop/codeView';
import { AppRuntime, type Host } from '../src/features/workshop/interpreter';
import { COMPONENT_DEFS, EMPTY_PROJECT, SENSOR_TYPES, addComponent, checkBlocks, usesSensors, type Expr, type Project, type Stmt, type TopBlock } from '../src/features/workshop/model';

// Nhóm 11, K9: khối Translator của Xưởng App. Thuần TypeScript, không cần trình duyệt, api hay ai-service.

const text = (value: string): Expr => ({ type: 'text', value });
const event = (component: string, name: string, body: Stmt[]): TopBlock => ({ type: 'event', component, event: name, body });
const show: Stmt = { type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'get_prop', component: 'Translator1', prop: 'Result' } };

function projectWith(blocks: TopBlock[]): Project {
  let project: Project = addComponent(EMPTY_PROJECT, 'Label', null).project;
  project = addComponent(project, 'Translator', null).project;
  return { ...project, blocks };
}

type Ask = { component: string; text: string; language: string };

function run(project: Project, withHost = true) {
  const errors: string[] = [];
  const asked: Ask[] = [];
  const host: Host = {
    onChange: () => undefined,
    onError: (m) => errors.push(m),
    playSound: () => undefined,
    stopSound: () => undefined,
    showAlert: () => undefined,
    showChoose: () => undefined,
    speak: () => undefined,
    stopSpeaking: () => undefined,
    translate: withHost ? (component, t, language) => asked.push({ component, text: t, language }) : undefined,
  };
  const runtime = new AppRuntime(project, host);
  runtime.start();
  return { runtime, errors, asked, label: () => runtime.get('Label1', 'Text') };
}

const call = (args: Expr[]): Stmt => ({ type: 'call', component: 'Translator1', method: 'Translate', args });

test('Translator là thành phần ẩn, Result chỉ-chạy, một phương thức hai đối số, một sự kiện; không phải cảm biến', () => {
  const def = COMPONENT_DEFS.Translator;
  expect(def.hidden).toBe(true);
  expect(def.methods).toEqual({ Translate: 2 });
  expect(def.events).toEqual(['AfterTranslate']);
  expect(def.props.find((p) => p.name === 'Result')!.runtime).toBe(true);
  // Không cần phụ huynh bật cảm biến: SENSOR_TYPES (bản sao của AppProjects.SENSORS) không có nó.
  expect(SENSOR_TYPES).not.toContain('Translator');
  expect(usesSensors(projectWith([]).design.components)).toBe(false);
});

test('Translate gửi chữ và ngôn ngữ đích cho host (đã cắt khoảng trắng, tối đa 200 ký tự và 16 ký tự ngôn ngữ); kết quả về qua deliverText thì chạy AfterTranslate', () => {
  const project = projectWith([
    event('Screen1', 'Initialize', [call([text('  Hello my friend  '), text('vi')])]),
    event('Translator1', 'AfterTranslate', [show]),
  ]);
  const { runtime, errors, asked, label } = run(project);
  expect(asked).toEqual([{ component: 'Translator1', text: 'Hello my friend', language: 'vi' }]);
  expect(label()).not.toBe('[vi] Hello my friend');
  runtime.deliverText('Translator1', '[vi] Hello my friend');
  expect(label()).toBe('[vi] Hello my friend');
  expect(runtime.get('Translator1', 'Result')).toBe('[vi] Hello my friend');
  // Bản dịch quá dài bị cắt (chữ chỉ ở bộ nhớ, không lưu).
  runtime.deliverText('Translator1', 'x'.repeat(900));
  expect(String(label()).length).toBe(500);
  expect(errors).toEqual([]);

  const long = run(projectWith([event('Screen1', 'Initialize', [call([text('a'.repeat(500)), text('l'.repeat(40))])])]));
  expect(long.asked[0].text.length).toBe(200);
  expect(long.asked[0].language.length).toBe(16);
});

test('chữ rỗng và host không có hàm dịch báo lỗi dễ hiểu bằng tiếng Việt; không có sự kiện nào chạy', () => {
  const empty = run(projectWith([event('Screen1', 'Initialize', [call([text('   '), text('en')])]), event('Translator1', 'AfterTranslate', [show])]));
  expect(empty.errors).toEqual(['Chưa có chữ để dịch.']);
  expect(empty.asked).toEqual([]);
  const none = run(projectWith([event('Screen1', 'Initialize', [call([text('Hi'), text('en')])])]), false);
  expect(none.errors).toEqual(['Khối dịch chưa dùng được ở đây.']);
});

test('bản dịch gửi cho thành phần lạ thì bị bỏ, không lỗi', () => {
  const { runtime, errors, label } = run(projectWith([event('Translator1', 'AfterTranslate', [show])]));
  runtime.deliverText('Nope', 'a');
  expect(errors).toEqual([]);
  expect(label()).not.toBe('a');
});

test('khối Translator qua kiểm tra khối và Xem code ra mã JavaScript và Python (golden)', () => {
  const project = projectWith([
    event('Screen1', 'Initialize', [call([text('Hello'), text('vi')])]),
    event('Translator1', 'AfterTranslate', [show]),
  ]);
  expect(checkBlocks(project).errors).toBe(0);
  expect(toJavaScript(project)).toBe(`Screen1.on("Initialize", () => {
  Translator1.Translate("Hello", "vi");
});

Translator1.on("AfterTranslate", () => {
  Label1.Text = Translator1.Result;
});
`);
  expect(toPython(project)).toBe(`@Screen1.on("Initialize")
def Screen1_Initialize():
    Translator1.Translate("Hello", "vi")

@Translator1.on("AfterTranslate")
def Translator1_AfterTranslate():
    Label1.Text = Translator1.Result
`);
});
