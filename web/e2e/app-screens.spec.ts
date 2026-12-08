import { expect, test } from '@playwright/test';
import { AppRuntime, type Host } from '../src/features/workshop/interpreter';
import {
  EMPTY_PROJECT,
  MAX_SCREENS,
  addComponent,
  addScreen,
  checkBlocks,
  countBlocks,
  removeScreen,
  renameComponent,
  screenDesign,
  screensOf,
  typeOf,
  type Project,
  type TopBlock,
} from '../src/features/workshop/model';

// Nhóm 10, A1: nhiều màn hình cho Xưởng App. Thuần TypeScript (model và bộ chạy), không cần trình duyệt hay api.

const host = (errors: string[] = []): Host => ({ onChange: () => undefined, onError: (m) => errors.push(m), playSound: () => undefined, stopSound: () => undefined, showAlert: () => undefined, showChoose: () => undefined, speak: () => undefined, stopSpeaking: () => undefined });
const text = (value: string) => ({ type: 'text', value }) as const;
const setText = (component: string, value: string) => ({ type: 'set_prop', component, prop: 'Text', value: text(value) }) as const;

/** Screen1 có Button1 (Click mở Screen2) và Label1; Screen2 có Label2 và Button2 (Click đóng màn). */
function twoScreens(extra: TopBlock[] = []): Project {
  let project = EMPTY_PROJECT;
  project = addComponent(project, 'Button', null).project;
  project = addComponent(project, 'Label', null).project;
  project = addScreen(project).project;
  const label = addComponent(project, 'Label', null, 'Screen2');
  project = addComponent(label.project, 'Button', null, 'Screen2').project;
  return {
    design: project.design,
    blocks: [
      { type: 'event', component: 'Button1', event: 'Click', body: [{ type: 'open_screen', screen: 'Screen2' }, setText('Label1', 'đã mở')] },
      { type: 'event', component: 'Screen2', event: 'Initialize', body: [setText('Label2', 'Chào')] },
      { type: 'event', component: 'Button2', event: 'Click', body: [{ type: 'close_screen' }] },
      ...extra,
    ],
  };
}

test('dự án cũ không có screens là một màn Screen1', () => {
  const project: Project = { design: { components: [{ id: 'Label1', type: 'Label', parent: null, props: {} }] }, blocks: [{ type: 'event', component: 'Screen1', event: 'Initialize', body: [setText('Label1', 'xin chào')] }] };
  expect(screensOf(project.design)).toEqual(['Screen1']);
  expect(typeOf(project.design, 'Screen1')).toBe('Screen');
  const runtime = new AppRuntime(project, host());
  runtime.start();
  expect(runtime.screen).toBe('Screen1');
  expect(runtime.get('Label1', 'Text')).toBe('xin chào');
  expect(screenDesign(project.design, 'Screen1').components).toHaveLength(1);
});

test('thêm màn hình: tên nhỏ nhất còn trống, tối đa 5, thành phần ở đúng màn', () => {
  let project = EMPTY_PROJECT;
  for (let i = 2; i <= MAX_SCREENS; i++) project = addScreen(project).project;
  expect(screensOf(project.design)).toEqual(['Screen1', 'Screen2', 'Screen3', 'Screen4', 'Screen5']);
  expect(addScreen(project).id).toBeNull();
  const added = addComponent(project, 'Button', null, 'Screen3');
  expect(added.project.design.components[0].screen).toBe('Screen3');
  expect(screenDesign(added.project.design, 'Screen3').components).toHaveLength(1);
  expect(screenDesign(added.project.design, 'Screen1').components).toHaveLength(0);
  // Màn không có thì không thêm được.
  expect(addComponent(EMPTY_PROJECT, 'Button', null, 'Screen4').id).toBeNull();
  // Khối xếp ở màn khác không nhận con ở màn này.
  let withRow = addComponent(project, 'HorizontalArrangement', null, 'Screen2');
  withRow = { ...withRow, project: addComponent(withRow.project, 'Button', withRow.id, 'Screen3').project };
  expect(withRow.project.design.components.find((c) => c.id === 'Button1')?.parent).toBeNull();
  // Xoá màn giữa rồi thêm lại lấy lại tên nhỏ nhất còn trống.
  expect(addScreen(removeScreen(project, 'Screen3')).id).toBe('Screen3');
});

test('tên thành phần không được trùng tên màn hình đang có, và màn mới tránh tên thành phần đã dùng', () => {
  const project = addComponent(EMPTY_PROJECT, 'Button', null).project;
  expect(renameComponent(project, 'Button1', 'Screen1')).toBeNull();
  expect(renameComponent(project, 'Button1', 'Start')).not.toBeNull();
  // Màn chưa có thì tên Screen2 dùng được cho thành phần (dự án cũ có thể đã dùng); màn đã có thì không.
  const named = renameComponent(project, 'Button1', 'Screen2')!;
  expect(named.design.components[0].id).toBe('Screen2');
  // Thêm màn thì bỏ qua Screen2 vì đã có thành phần tên đó.
  expect(addScreen(named).id).toBe('Screen3');
  expect(renameComponent(addScreen(project).project, 'Button1', 'Screen2')).toBeNull();
});

test('mở màn hình chạy Initialize của màn mới, đóng màn quay lại màn trước', () => {
  const runtime = new AppRuntime(twoScreens(), host());
  runtime.start();
  expect(runtime.screen).toBe('Screen1');
  runtime.fire('Button1', 'Click');
  expect(runtime.screen).toBe('Screen2');
  // Phần còn lại của sự kiện cũ vẫn chạy; Initialize của màn mới chạy sau đó.
  expect(runtime.get('Label1', 'Text')).toBe('đã mở');
  expect(runtime.get('Label2', 'Text')).toBe('Chào');
  runtime.fire('Button2', 'Click');
  expect(runtime.screen).toBe('Screen1');
  // Quay lại ở màn đầu thì không làm gì (không có màn bên dưới).
  const root = new AppRuntime({ design: EMPTY_PROJECT.design, blocks: [{ type: 'event', component: 'Screen1', event: 'Initialize', body: [{ type: 'close_screen' }] }] }, host());
  root.start();
  expect(root.screen).toBe('Screen1');
});

test('biến toàn cục và thuộc tính giữ nguyên khi đổi màn', () => {
  const project = twoScreens([{ type: 'declare', name: 'score', value: { type: 'num', value: 5 } }]);
  project.blocks[2] = { type: 'event', component: 'Button2', event: 'Click', body: [{ type: 'set_var', name: 'score', value: { type: 'math', op: '+', a: { type: 'get_var', name: 'score' }, b: { type: 'num', value: 1 } } }, setText('Label1', 'về'), { type: 'close_screen' }] };
  const runtime = new AppRuntime(project, host());
  runtime.start();
  runtime.fire('Button1', 'Click');
  runtime.fire('Button2', 'Click');
  expect(runtime.screen).toBe('Screen1');
  expect(runtime.get('Label1', 'Text')).toBe('về');
});

test('hai màn mở nhau mãi thì dừng với lỗi, không treo', () => {
  const project: Project = {
    design: { screens: ['Screen1', 'Screen2'], components: [] },
    blocks: [
      { type: 'event', component: 'Screen1', event: 'Initialize', body: [{ type: 'open_screen', screen: 'Screen2' }] },
      { type: 'event', component: 'Screen2', event: 'Initialize', body: [{ type: 'open_screen', screen: 'Screen1' }] },
    ],
  };
  const errors: string[] = [];
  const runtime = new AppRuntime(project, host(errors));
  runtime.start();
  expect(errors.join(' ')).toMatch(/quá nhiều|chồng nhau/);
  expect(['Screen1', 'Screen2']).toContain(runtime.screen);
});

test('một sự kiện xin đổi màn hình hai lần là lỗi, không mở lặng lẽ cái sau', () => {
  const project: Project = {
    design: { screens: ['Screen1', 'Screen2', 'Screen3'], components: [] },
    blocks: [{ type: 'event', component: 'Screen1', event: 'Initialize', body: [{ type: 'open_screen', screen: 'Screen2' }, { type: 'open_screen', screen: 'Screen3' }] }],
  };
  const errors: string[] = [];
  const runtime = new AppRuntime(project, host(errors));
  runtime.start();
  expect(errors.join(' ')).toMatch(/chỉ đổi màn hình được một lần/);
  expect(runtime.screen).toBe('Screen1');
});

test('mở màn hình không có thì báo lỗi dễ hiểu và ở yên màn hiện tại', () => {
  const project: Project = { design: { components: [] }, blocks: [{ type: 'event', component: 'Screen1', event: 'Initialize', body: [{ type: 'open_screen', screen: 'Screen3' }] }] };
  const errors: string[] = [];
  const runtime = new AppRuntime(project, host(errors));
  runtime.start();
  expect(errors).toEqual(['Không có màn hình Screen3.']);
  expect(runtime.screen).toBe('Screen1');
});

test('xoá màn hình xoá thành phần, trình xử lý và lệnh mở màn trỏ vào nó', () => {
  const project = twoScreens();
  const after = removeScreen(project, 'Screen2');
  expect(screensOf(after.design)).toEqual(['Screen1']);
  expect(after.design.components.map((c) => c.id)).toEqual(['Button1', 'Label1']);
  const handlers = after.blocks.filter((b) => b.type === 'event').map((b) => (b.type === 'event' ? `${b.component}.${b.event}` : ''));
  expect(handlers).toEqual(['Button1.Click']);
  const click = after.blocks[0];
  expect(click.type === 'event' && click.body.map((s) => s.type)).toEqual(['set_prop']);
  expect(checkBlocks(after)).toEqual({ errors: 0, warnings: 0 });
  // Screen1 không xoá được.
  expect(removeScreen(project, 'Screen1')).toBe(project);
});

test('kiểm khối: mở màn hình không có là lỗi; mỗi khối mở và đóng màn tính là một khối', () => {
  const project = twoScreens();
  expect(checkBlocks(project).errors).toBe(0);
  const bad: Project = { design: project.design, blocks: [{ type: 'event', component: 'Button1', event: 'Click', body: [{ type: 'open_screen', screen: 'Screen4' }] }] };
  expect(checkBlocks(bad).errors).toBe(1);
  // Tính như api: 3 trình xử lý (3) + open_screen (1) + set_prop (2) + set_prop (2) + close_screen (1) = 9
  expect(countBlocks(project.blocks)).toBe(9);
});

test('screenDesign chỉ lấy thành phần của đúng màn hình', () => {
  const project = twoScreens();
  expect(screenDesign(project.design, 'Screen2').components.map((c) => c.id)).toEqual(['Label2', 'Button2']);
});
