import { expect, test } from '@playwright/test';
import { toJavaScript } from '../src/features/workshop/codeView';
import { MAX_FRAME_EVENTS, MAX_SHAPES, bounce, hitTest, normalizeHeading, overlappingPairs, pushShape, step, type Shape } from '../src/features/workshop/game';
import { AppRuntime, type Host } from '../src/features/workshop/interpreter';
import { EMPTY_PROJECT, MAX_SPRITES_PER_CANVAS, addComponent, checkBlocks, parentFor, removeComponent, renameComponent, type ComponentType, type Expr, type Project, type Stmt, type TopBlock } from '../src/features/workshop/model';

// Nhóm 10, A4: khung vẽ, nhân vật, va chạm, chạm cạnh, kéo. Thuần TypeScript, không cần trình duyệt hay api.

const num = (value: number): Expr => ({ type: 'num', value });
const prop = (component: string, name: string): Expr => ({ type: 'get_prop', component, prop: name });
const set = (component: string, name: string, value: Expr): Stmt => ({ type: 'set_prop', component, prop: name, value });
const call = (component: string, method: string, ...args: Expr[]): Stmt => ({ type: 'call', component, method, ...(args.length > 0 ? { args } : {}) });
const on = (component: string, event: string, body: Stmt[]): TopBlock => ({ type: 'event', component, event, body });

function host(errors: string[]): Host {
  return { onChange: () => undefined, onError: (m) => errors.push(m), playSound: () => undefined, stopSound: () => undefined, showAlert: () => undefined, showChoose: () => undefined, speak: () => undefined, stopSpeaking: () => undefined };
}

/** Một Canvas 200x100 và các nhân vật cho trước (id, loại, thuộc tính): Canvas1, rồi Ball1... */
function game(sprites: [ComponentType, Record<string, number | boolean>][], blocks: TopBlock[]): { project: Project; runtime: AppRuntime; errors: string[] } {
  let project: Project = EMPTY_PROJECT;
  project = addComponent(project, 'Label', null).project;
  const canvas = addComponent(project, 'Canvas', null);
  project = canvas.project;
  project = { ...project, design: { ...project.design, components: project.design.components.map((c) => (c.id === 'Canvas1' ? { ...c, props: { ...c.props, Width: 200, Height: 100 } } : c)) } };
  for (const [type, props] of sprites) {
    const added = addComponent(project, type, 'Canvas1');
    if (!added.id) throw new Error('không thêm được nhân vật');
    project = { ...added.project, design: { ...added.project.design, components: added.project.design.components.map((c) => (c.id === added.id ? { ...c, props: { ...c.props, ...props } } : c)) } };
  }
  project = { ...project, blocks };
  const errors: string[] = [];
  const runtime = new AppRuntime(project, host(errors));
  runtime.start();
  return { project, runtime, errors };
}

test('di chuyển theo tốc độ và hướng: 0 sang phải, 90 lên; dt lớn bị cắt', () => {
  const box = { x: 50, y: 50, w: 10, h: 10 };
  const right = step(box, 100, 0, 1000, { w: 200, h: 100 });
  expect(right.x).toBeCloseTo(50 + 10); // dt bị cắt còn 100 ms: 100 điểm/giây x 0,1 giây
  expect(right.y).toBeCloseTo(50);
  const up = step(box, 100, 90, 100, { w: 200, h: 100 });
  expect(up.y).toBeCloseTo(40);
  expect(up.x).toBeCloseTo(50);
  const slow = step(box, 10, 0, 16, { w: 200, h: 100 });
  expect(slow.x).toBeCloseTo(50.16);
});

test('chạm cạnh: dừng đúng ở cạnh, báo một lần, không báo lại khi cứ đẩy vào tường', () => {
  const bounds = { w: 200, h: 100 };
  const hit = step({ x: 185, y: 50, w: 10, h: 10 }, 400, 0, 100, bounds);
  expect(hit.x).toBe(190);
  expect(hit.edges).toEqual(['right']);
  const pinned = step({ x: 190, y: 50, w: 10, h: 10 }, 400, 0, 100, bounds);
  expect(pinned.edges).toEqual([]);
  const corner = step({ x: 2, y: 2, w: 10, h: 10 }, 400, 135, 100, bounds);
  expect(corner.edges.sort()).toEqual(['left', 'top']);
});

test('bật lại: cạnh trái phải đảo chiều ngang, cạnh trên dưới đảo chiều dọc, tên lạ giữ hướng', () => {
  expect(bounce(30, 'right')).toBe(150);
  expect(bounce(150, 'left')).toBe(30);
  expect(bounce(45, 'top')).toBe(315);
  expect(bounce(300, 'bottom')).toBe(60);
  expect(bounce(45, 'giữa')).toBe(45);
  expect(normalizeHeading(-90)).toBe(270);
  expect(normalizeHeading(725)).toBe(5);
});

test('chạm vào nhân vật trên cùng; hình vẽ có trần; cặp chồng nhau được nhận ra', () => {
  const items = [
    { id: 'a', box: { x: 0, y: 0, w: 20, h: 20 } },
    { id: 'b', box: { x: 10, y: 10, w: 20, h: 20 } },
    { id: 'c', box: { x: 100, y: 0, w: 10, h: 10 } },
  ];
  expect(hitTest(items, 15, 15)).toBe('b');
  expect(hitTest(items, 5, 5)).toBe('a');
  expect(hitTest(items, 60, 60)).toBeNull();
  expect([...overlappingPairs(items)]).toEqual(['a|b']);
  let shapes: Shape[] = [];
  for (let i = 0; i < MAX_SHAPES + 5; i++) shapes = pushShape(shapes, { kind: 'point', x: i, y: 0, color: '#000000', width: 1 });
  expect(shapes).toHaveLength(MAX_SHAPES);
  expect(shapes[0]).toMatchObject({ x: 5 });
});

test('Canvas vẽ điểm, đường, hình tròn bằng màu và nét của khung; Clear xoá', () => {
  const { runtime, errors } = game([], [on('Canvas1', 'Touched', [call('Canvas1', 'DrawPoint', prop('Canvas1', 'TouchedX'), prop('Canvas1', 'TouchedY')), call('Canvas1', 'DrawLine', num(0), num(0), num(10), num(20)), call('Canvas1', 'DrawCircle', num(30), num(30), num(5))]), on('Label1', 'Click', [])]);
  runtime.pointer('Canvas1', 'down', 12.4, 7.6);
  expect(errors).toEqual([]);
  expect(runtime.get('Canvas1', 'TouchedX')).toBe(12);
  expect(runtime.get('Canvas1', 'TouchedY')).toBe(8);
  const shapes = runtime.shapes.get('Canvas1')!;
  expect(shapes.map((s) => s.kind)).toEqual(['point', 'line', 'circle']);
  expect(shapes[0]).toMatchObject({ x: 12, y: 8, color: '#2563eb', width: 3 });
  const clear = game([], [on('Canvas1', 'Touched', [call('Canvas1', 'DrawPoint', num(1), num(1))]), on('Canvas1', 'Dragged', [call('Canvas1', 'Clear')])]);
  clear.runtime.pointer('Canvas1', 'down', 5, 5);
  expect(clear.runtime.shapes.get('Canvas1')).toHaveLength(1);
  clear.runtime.pointer('Canvas1', 'move', 6, 6);
  expect(clear.runtime.shapes.get('Canvas1')).toBeUndefined();
});

test('chạm ngoài khung được kẹp vào trong khung; kéo giữ nhân vật lúc bắt đầu chạm tới khi nhấc tay', () => {
  const { runtime, errors } = game([['Ball', { X: 10, Y: 10, Radius: 10 }]], [
    on('Ball1', 'Touched', [set('Label1', 'Text', { type: 'text', value: 'chạm bóng' })]),
    on('Ball1', 'Dragged', [call('Ball1', 'MoveTo', prop('Ball1', 'DragX'), prop('Ball1', 'DragY'))]),
    on('Canvas1', 'Touched', [set('Label1', 'Text', { type: 'text', value: 'chạm nền' })]),
  ]);
  runtime.pointer('Canvas1', 'down', 15, 15); // trúng bóng (10..30)
  expect(runtime.get('Label1', 'Text')).toBe('chạm nền'); // sự kiện Canvas chạy sau sự kiện của nhân vật
  runtime.pointer('Canvas1', 'move', 90, 40);
  expect(errors).toEqual([]);
  expect([runtime.get('Ball1', 'X'), runtime.get('Ball1', 'Y')]).toEqual([90, 40]);
  runtime.pointer('Canvas1', 'move', 9999, -5);
  expect([runtime.get('Ball1', 'X'), runtime.get('Ball1', 'Y')]).toEqual([180, 0]); // kẹp: khung 200x100, bóng 20x20
  runtime.pointer('Canvas1', 'up', 0, 0);
  runtime.pointer('Canvas1', 'move', 50, 50);
  expect(runtime.get('Ball1', 'X')).toBe(180); // đã nhấc tay: không kéo nữa
});

test('chạm vào nền (không trúng nhân vật) chỉ gọi Touched của Canvas; nhân vật ẩn không bị chạm', () => {
  const { runtime } = game([['Ball', { X: 10, Y: 10, Radius: 10, Visible: false }]], [on('Ball1', 'Touched', [set('Label1', 'Text', { type: 'text', value: 'bóng' })]), on('Canvas1', 'Touched', [set('Label1', 'Text', { type: 'text', value: 'nền' })])]);
  runtime.pointer('Canvas1', 'down', 15, 15);
  expect(runtime.get('Label1', 'Text')).toBe('nền');
});

test('bóng chạy tới cạnh thì gọi EdgeReached kèm Edge, bật lại bằng Bounce và đi ngược lại', () => {
  const { runtime, errors } = game([['Ball', { X: 150, Y: 40, Radius: 10, Speed: 100, Heading: 0 }]], [
    on('Ball1', 'EdgeReached', [set('Label1', 'Text', prop('Ball1', 'Edge')), call('Ball1', 'Bounce', prop('Ball1', 'Edge'))]),
  ]);
  for (let i = 0; i < 40; i++) runtime.advance(16); // 100 điểm/giây: 0,64 giây ~ 64 điểm, vượt cạnh phải ở x = 180
  expect(errors).toEqual([]);
  expect(runtime.get('Label1', 'Text')).toBe('right');
  expect(runtime.get('Ball1', 'Heading')).toBe(180);
  const x = Number(runtime.get('Ball1', 'X'));
  for (let i = 0; i < 10; i++) runtime.advance(16);
  expect(Number(runtime.get('Ball1', 'X'))).toBeLessThan(x);
});

test('di chuyển chậm không bị làm tròn mất: 10 điểm/giây trong 2 giây đi được ~20 điểm', () => {
  const { runtime } = game([['Ball', { X: 0, Y: 40, Radius: 5, Speed: 10, Heading: 0 }]], []);
  for (let i = 0; i < 125; i++) runtime.advance(16);
  expect(Number(runtime.get('Ball1', 'X'))).toBeGreaterThanOrEqual(19);
  expect(Number(runtime.get('Ball1', 'X'))).toBeLessThanOrEqual(21);
});

test('hai nhân vật chồng nhau: CollidedWith gọi một lần lúc bắt đầu chồng, kèm Other; tách ra rồi chồng lại thì báo lại', () => {
  const { runtime, errors } = game(
    [
      ['Ball', { X: 20, Y: 40, Radius: 10, Speed: 0 }],
      ['ImageSprite', { X: 120, Y: 40, Width: 30, Height: 30, Speed: 0 }],
    ],
    [on('Ball1', 'CollidedWith', [set('Label1', 'Text', prop('Ball1', 'Other')), set('Ball1', 'Speed', num(0))]), on('ImageSprite1', 'CollidedWith', [set('ImageSprite1', 'Heading', num(90))])],
  );
  runtime.advance(16);
  expect(runtime.get('Label1', 'Text')).toBe('Nhãn');
  runtime.props.get('Ball1')!.Speed = 200; // tới sát ImageSprite1 (x = 120)
  let hits = 0;
  const original = runtime.fire.bind(runtime);
  runtime.fire = (component, event) => {
    if (event === 'CollidedWith') hits++;
    original(component, event);
  };
  for (let i = 0; i < 40; i++) runtime.advance(16);
  expect(errors).toEqual([]);
  expect(runtime.get('Label1', 'Text')).toBe('ImageSprite1');
  expect(hits).toBe(2); // một lần cho mỗi nhân vật, dù còn chồng nhiều khung hình
  expect(runtime.get('ImageSprite1', 'Heading')).toBe(90);
});

test('nhân vật tắt (Enabled) hay ẩn (Visible) không di chuyển và không va chạm', () => {
  const { runtime } = game(
    [
      ['Ball', { X: 20, Y: 40, Radius: 10, Speed: 100, Heading: 0, Enabled: false }],
      ['Ball', { X: 25, Y: 40, Radius: 10, Speed: 0, Visible: false }],
    ],
    [on('Ball1', 'CollidedWith', [set('Label1', 'Text', { type: 'text', value: 'va' })])],
  );
  for (let i = 0; i < 20; i++) runtime.advance(16);
  expect(runtime.get('Ball1', 'X')).toBe(20);
  expect(runtime.get('Label1', 'Text')).toBe('Nhãn');
});

test('sự kiện mỗi khung hình có trần; lỗi trong trình xử lý dừng nhân vật thay vì báo lỗi mỗi khung hình', () => {
  const crowd: [ComponentType, Record<string, number | boolean>][] = Array.from({ length: 8 }, () => ['Ball', { X: 50, Y: 40, Radius: 10, Speed: 0 }]);
  const counted = game(crowd, []);
  let events = 0;
  const original = counted.runtime.fire.bind(counted.runtime);
  counted.runtime.fire = (component, event) => {
    if (event === 'CollidedWith') events++;
    original(component, event);
  };
  counted.runtime.advance(16);
  expect(events).toBe(MAX_FRAME_EVENTS); // 28 cặp x 2 sự kiện bị cắt ở trần; các cặp còn lại báo ở khung sau
  for (let i = 0; i < 5; i++) counted.runtime.advance(16);
  expect(events).toBe(56);
  const broken = game([['Ball', { X: 170, Y: 40, Radius: 10, Speed: 200, Heading: 0 }]], [on('Ball1', 'EdgeReached', [call('Ball1', 'Bounce')])]);
  for (let i = 0; i < 20; i++) broken.runtime.advance(16);
  expect(broken.errors).toHaveLength(1);
});

test('đặt X, Y, Heading bằng khối: kẹp trong khung và hướng quay vòng', () => {
  const { runtime } = game([['ImageSprite', { X: 0, Y: 0, Width: 30, Height: 20 }]], [on('Label1', 'Click', [])]);
  runtime.fire('Label1', 'Click');
  const sprite = runtime.props.get('ImageSprite1')!;
  expect(sprite.Visible).toBe(true);
  const run = game([['ImageSprite', { Width: 30, Height: 20 }]], [on('Screen1', 'Initialize', [set('ImageSprite1', 'X', num(500)), set('ImageSprite1', 'Y', num(-7)), set('ImageSprite1', 'Heading', num(450))])]);
  expect([run.runtime.get('ImageSprite1', 'X'), run.runtime.get('ImageSprite1', 'Y'), run.runtime.get('ImageSprite1', 'Heading')]).toEqual([170, 0, 90]);
  expect(run.errors).toEqual([]);
});

test('mô hình: nhân vật chỉ vào Canvas, thành phần khác không vào Canvas; mỗi Canvas tối đa số nhân vật; parentFor chọn nơi đặt', () => {
  let project: Project = EMPTY_PROJECT;
  expect(addComponent(project, 'Ball', null).id).toBeNull(); // chưa có Canvas
  project = addComponent(project, 'Canvas', null).project;
  expect(addComponent(project, 'Ball', null).id).toBeNull(); // phải chỉ rõ Canvas
  expect(parentFor(project.design, 'Ball', undefined, 'Screen1')).toBe('Canvas1'); // không chọn gì: Canvas đầu tiên của màn
  const ball = addComponent(project, 'Ball', 'Canvas1');
  expect(ball.id).toBe('Ball1');
  project = ball.project;
  const selectedBall = project.design.components.find((c) => c.id === 'Ball1');
  expect(parentFor(project.design, 'ImageSprite', selectedBall, 'Screen1')).toBe('Canvas1'); // đang chọn nhân vật: cùng Canvas
  expect(parentFor(project.design, 'Button', selectedBall, 'Screen1')).toBeNull(); // thành phần thường ra ngoài Canvas
  expect(parentFor(project.design, 'Button', project.design.components[0], 'Screen1')).toBeNull();
  const button = addComponent(project, 'Button', 'Canvas1');
  expect(button.project.design.components.find((c) => c.id === button.id)?.parent).toBeNull();
  for (let i = 1; i < MAX_SPRITES_PER_CANVAS; i++) project = addComponent(project, 'Ball', 'Canvas1').project;
  expect(addComponent(project, 'Ball', 'Canvas1').id).toBeNull();
  // Xoá Canvas xoá cả nhân vật của nó.
  expect(removeComponent(project, 'Canvas1').design.components).toHaveLength(0);
});

test('mô hình: đổi tên nhân vật đổi cả khối; checkBlocks nhận thuộc tính và phương thức mới', () => {
  const { project } = game([['Ball', {}]], [on('Ball1', 'EdgeReached', [call('Ball1', 'Bounce', prop('Ball1', 'Edge'))]), on('Canvas1', 'Touched', [call('Canvas1', 'DrawLine', num(0), num(0), prop('Canvas1', 'TouchedX'), num(5))])]);
  expect(checkBlocks(project).errors).toBe(0);
  const renamed = renameComponent(project, 'Ball1', 'Bong')!;
  expect(JSON.stringify(renamed.blocks)).not.toContain('Ball1');
  expect(checkBlocks(renamed).errors).toBe(0);
  const bad = { ...project, blocks: [on('Ball1', 'EdgeReached', [call('Ball1', 'Bounce')])] };
  expect(checkBlocks(bad).errors).toBeGreaterThan(0); // Bounce cần 1 đối số
  const readOnly = { ...project, blocks: [on('Screen1', 'Initialize', [set('Canvas1', 'TouchedX', num(1))])] };
  expect(checkBlocks(readOnly).errors).toBeGreaterThan(0);
});

test('Xem code: phương thức nhiều đối số và thuộc tính chạm', () => {
  const { project } = game([['Ball', {}]], [on('Canvas1', 'Touched', [call('Canvas1', 'DrawCircle', prop('Canvas1', 'TouchedX'), prop('Canvas1', 'TouchedY'), num(4))])]);
  expect(toJavaScript(project)).toBe(`Canvas1.on("Touched", () => {
  Canvas1.DrawCircle(Canvas1.TouchedX, Canvas1.TouchedY, 4);
});
`);
});

function twoCanvases(blocks: TopBlock[], changes: { onChange: () => void }): AppRuntime {
  let project: Project = EMPTY_PROJECT;
  project = addComponent(project, 'Label', null).project;
  for (let i = 0; i < 2; i++) project = addComponent(project, 'Canvas', null).project;
  for (const canvas of ['Canvas1', 'Canvas2']) project = addComponent(project, 'Ball', canvas).project;
  project = { ...project, blocks };
  const base = host([]);
  return new AppRuntime(project, { ...base, onChange: changes.onChange });
}

test('hai Canvas khác nhau không va chạm với nhau dù toạ độ trong khung trùng nhau', () => {
  const hits: string[] = [];
  const runtime = twoCanvases([on('Ball1', 'CollidedWith', [set('Label1', 'Text', prop('Ball1', 'Other'))]), on('Ball2', 'CollidedWith', [set('Label1', 'Text', prop('Ball2', 'Other'))])], { onChange: () => undefined });
  runtime.start();
  const original = runtime.fire.bind(runtime);
  runtime.fire = (component, event) => {
    if (event === 'CollidedWith') hits.push(component);
    original(component, event);
  };
  for (let i = 0; i < 5; i++) runtime.advance(16);
  expect(hits).toEqual([]); // Ball1 và Ball2 cùng ở (20, 20) nhưng ở hai khung khác nhau
});

test('chạm cạnh quá trần mỗi khung hình thì xếp hàng sang khung sau, không bị bỏ', () => {
  // 2 Canvas x 15 quả bóng = 30 sự kiện chạm cạnh cùng một khung hình, trần là 20.
  let project: Project = EMPTY_PROJECT;
  for (let c = 1; c <= 2; c++) {
    project = addComponent(project, 'Canvas', null).project;
    for (let i = 0; i < 15; i++) project = addComponent(project, 'Ball', `Canvas${c}`).project;
  }
  project = {
    ...project,
    design: { ...project.design, components: project.design.components.map((comp) => (comp.type === 'Ball' ? { ...comp, props: { ...comp.props, X: 255, Y: 40, Radius: 10, Speed: 100, Heading: 0 } } : comp)) },
    blocks: [],
  };
  const runtime = new AppRuntime(project, host([]));
  runtime.start();
  const edges: string[] = [];
  const perFrame: number[] = [];
  const original = runtime.fire.bind(runtime);
  runtime.fire = (component, event) => {
    if (event === 'EdgeReached') edges.push(component);
    original(component, event);
  };
  for (let i = 0; i < 6; i++) {
    const before = edges.length;
    runtime.advance(100); // 10 điểm mỗi bước: bóng ở x=255 chạm cạnh phải (khung 280, bóng 20: tối đa 260) ngay khung đầu
    perFrame.push(edges.length - before);
  }
  expect(perFrame[0]).toBe(MAX_FRAME_EVENTS);
  expect(new Set(edges).size).toBe(30);
  expect(edges).toHaveLength(30);
});

test('đặt X bằng khối giữ nguyên phần lẻ của Y đang chạy; nhân vật đặt ngoài khung được kéo vào khung ngay từ đầu', () => {
  const moving = game([['Ball', { X: 10, Y: 10, Radius: 5, Speed: 20, Heading: 270 }]], []);
  for (let i = 0; i < 10; i++) moving.runtime.advance(16); // đi xuống ~3,2 điểm, Y thật ~13,2
  const before = Number(moving.runtime.get('Ball1', 'Y'));
  expect(before).toBeGreaterThanOrEqual(12);
  const result = game([['Ball', { X: 10, Y: 10, Radius: 5, Speed: 20, Heading: 270 }]], [on('Label1', 'Click', [set('Ball1', 'X', num(50))])]);
  for (let i = 0; i < 10; i++) result.runtime.advance(16);
  result.runtime.fire('Label1', 'Click');
  for (let i = 0; i < 40; i++) result.runtime.advance(16);
  // Nếu phần lẻ bị làm tròn mất mỗi lần đặt X thì Y vẫn đi tiếp; ở đây chỉ cần Y tăng đều sau khi đặt X.
  expect(Number(result.runtime.get('Ball1', 'Y'))).toBeGreaterThan(before);
  const outside = game([['Ball', { X: 250, Y: 500, Radius: 10 }]], []);
  expect([outside.runtime.get('Ball1', 'X'), outside.runtime.get('Ball1', 'Y')]).toEqual([180, 80]); // khung 200x100, bóng 20x20
});

test('nhân vật đứng yên không làm trang vẽ lại mỗi khung hình', () => {
  let changes = 0;
  const runtime = twoCanvases([], { onChange: () => changes++ });
  runtime.start();
  const afterStart = changes;
  for (let i = 0; i < 10; i++) runtime.advance(16);
  expect(changes).toBe(afterStart);
  runtime.props.get('Ball1')!.Speed = 100;
  runtime.advance(16);
  expect(changes).toBe(afterStart + 1);
});
