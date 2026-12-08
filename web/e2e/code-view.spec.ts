import { expect, test } from '@playwright/test';
import { robotToJavaScript, robotToPython } from '../src/features/activities/code-grid/codeView';
import type { ProgramNode } from '../src/features/activities/code-grid/gridRunner';
import { toJavaScript, toPython } from '../src/features/workshop/codeView';
import { EMPTY_PROJECT, type Expr, type Project, type TopBlock } from '../src/features/workshop/model';
import { tokenize } from '../src/shared/codeView/highlight';

// Nhóm 10, L1: "Xem code". Hàm thuần nên không cần trình duyệt hay api. Golden test: mỗi loại khối của model.ts xuất hiện ít nhất một lần.

const num = (value: number): Expr => ({ type: 'num', value });
const text = (value: string): Expr => ({ type: 'text', value });
const v = (name: string): Expr => ({ type: 'get_var', name });
const prop = (component: string, p: string): Expr => ({ type: 'get_prop', component, prop: p });

const blocks: TopBlock[] = [
  { type: 'declare', name: 'score', value: num(0) },
  { type: 'declare', name: 'names', value: { type: 'list_create', items: [text('An'), text('Bình')] } },
  {
    type: 'proc_def',
    name: 'show',
    params: ['label', 'n'],
    body: [
      { type: 'set_var', name: 'score', value: { type: 'math', op: '+', a: v('score'), b: v('n') } },
      { type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'join', parts: [text('Điểm '), v('score'), text(' / '), v('label')] } },
    ],
  },
  {
    type: 'event',
    component: 'Button1',
    event: 'Click',
    body: [
      { type: 'call', component: 'Notifier1', method: 'ShowAlert', args: [text('Chào "bạn"')] },
      { type: 'proc_call', name: 'show', args: [text('a'), { type: 'random_int', from: num(1), to: num(6) }] },
      {
        type: 'if',
        cond: { type: 'logic', op: 'and', a: { type: 'compare', op: '>=', a: v('score'), b: num(10) }, b: { type: 'not', a: { type: 'compare', op: '==', a: prop('Label1', 'Text'), b: text('') } } },
        then: [{ type: 'set_prop', component: 'Button1', prop: 'Enabled', value: { type: 'bool', value: false } }],
        else: [{ type: 'call', component: 'Sound1', method: 'Play' }],
      },
      {
        type: 'repeat',
        times: num(3),
        body: [{ type: 'repeat', times: v('score'), body: [{ type: 'list_add', name: 'names', item: { type: 'list_get', name: 'names', index: num(1) } }] }],
      },
      { type: 'while', cond: { type: 'compare', op: '<', a: { type: 'list_length', a: v('names') }, b: num(5) }, body: [{ type: 'list_add', name: 'names', item: { type: 'text_length', a: text('xin') } }] },
      { type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'list_get', name: 'names', index: { type: 'math', op: '+', a: v('score'), b: num(1) } } },
      { type: 'open_screen', screen: 'Screen2' },
    ],
  },
  { type: 'event', component: 'Screen2', event: 'Initialize', body: [{ type: 'close_screen' }] },
  { type: 'event', component: 'Timer1', event: 'Tick', body: [] },
];
const project: Project = { design: EMPTY_PROJECT.design, blocks };

const JS = `let score = 0;
let names = ["An", "Bình"];

function show(label, n) {
  score = score + n;
  Label1.Text = \`Điểm \${score} / \${label}\`;
}

Button1.on("Click", () => {
  Notifier1.ShowAlert("Chào \\"bạn\\"");
  show("a", randomInt(1, 6));
  if ((score >= 10) && !(Label1.Text == "")) {
    Button1.Enabled = false;
  } else {
    Sound1.Play();
  }
  for (let i = 0; i < 3; i++) {
    for (let j = 0; j < score; j++) {
      names.push(names[0]);
    }
  }
  while (names.length < 5) {
    names.push("xin".length);
  }
  Label1.Text = names[(score + 1) - 1];
  openScreen("Screen2");
});

Screen2.on("Initialize", () => {
  closeScreen();
});

Timer1.on("Tick", () => {
});
`;

const PY = `import random

score = 0
names = ["An", "Bình"]

def show(label, n):
    global score
    score = score + n
    Label1.Text = "Điểm " + str(score) + " / " + str(label)

@Button1.on("Click")
def Button1_Click():
    Notifier1.ShowAlert("Chào \\"bạn\\"")
    show("a", random.randint(1, 6))
    if (score >= 10) and not (Label1.Text == ""):
        Button1.Enabled = False
    else:
        Sound1.Play()
    for i in range(3):
        for j in range(int(score)):
            names.append(names[0])
    while len(names) < 5:
        names.append(len("xin"))
    Label1.Text = names[(score + 1) - 1]
    open_screen("Screen2")

@Screen2.on("Initialize")
def Screen2_Initialize():
    close_screen()

@Timer1.on("Tick")
def Timer1_Tick():
    pass
`;

test('JavaScript: mọi loại khối ra đúng một dạng dòng mã (golden)', () => {
  expect(toJavaScript(project)).toBe(JS);
});

test('Python: mọi loại khối ra đúng một dạng dòng mã, global cho biến toàn cục bị gán (golden)', () => {
  expect(toPython(project)).toBe(PY);
});

test('Python: tham số trùng tên biến toàn cục không cần global; chỉ khai global cho biến thật sự bị gán', () => {
  const p: Project = {
    design: EMPTY_PROJECT.design,
    blocks: [
      { type: 'declare', name: 'x', value: num(1) },
      { type: 'declare', name: 'y', value: num(2) },
      { type: 'proc_def', name: 'f', params: ['x'], body: [{ type: 'set_var', name: 'x', value: num(5) }] },
      { type: 'proc_def', name: 'g', params: [], body: [{ type: 'if', cond: { type: 'bool', value: true }, then: [{ type: 'set_var', name: 'y', value: num(3) }], else: [] }] },
    ],
  };
  expect(toPython(p)).toBe(`x = 1
y = 2

def f(x):
    x = 5

def g():
    global y
    if True:
        y = 3
`);
});

test('biến vòng lặp không trùng tên biến của em; số đứng trước .length có ngoặc; số lẻ ở repeat và list_get ra mã hợp lệ', () => {
  const p: Project = {
    design: EMPTY_PROJECT.design,
    blocks: [
      { type: 'declare', name: 'i', value: num(3) },
      { type: 'declare', name: 'list', value: { type: 'list_create', items: [num(1)] } },
      {
        type: 'event',
        component: 'Screen1',
        event: 'Initialize',
        body: [
          { type: 'repeat', times: { type: 'get_var', name: 'i' }, body: [{ type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'text_length', a: num(5) } }] },
          { type: 'repeat', times: num(2.5), body: [{ type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'list_get', name: 'list', index: num(1.5) } }] },
          { type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'list_get', name: 'list', index: num(0) } },
        ],
      },
    ],
  };
  const js = toJavaScript(p);
  expect(js).toContain('for (let j = 0; j < i; j++) {');
  expect(js).toContain('Label1.Text = (5).length;');
  expect(js).toContain('for (let j = 0; j < 2; j++) {');
  expect(js).toContain('Label1.Text = list[0];');
  expect(js).toContain('Label1.Text = list[0 - 1];');
  const py = toPython(p);
  expect(py).toContain('for j in range(int(i)):');
  expect(py).toContain('for j in range(2):');
  expect(py).toContain('Label1.Text = list[0 - 1]');
});

test('dự án trống ra chuỗi rỗng; nối chữ chỉ gồm chữ thành một chuỗi; mẫu chuỗi JS thoát ký tự đặc biệt', () => {
  expect(toJavaScript(EMPTY_PROJECT)).toBe('');
  expect(toPython(EMPTY_PROJECT)).toBe('');
  const p: Project = {
    design: EMPTY_PROJECT.design,
    blocks: [
      {
        type: 'event',
        component: 'Screen1',
        event: 'Initialize',
        body: [
          { type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'join', parts: [text('a'), text('b')] } },
          { type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'join', parts: [text('`x${y}\\\n'), v('n')] } },
        ],
      },
    ],
  };
  const out = toJavaScript(p);
  expect(out).toContain('Label1.Text = "ab";');
  expect(out).toContain('Label1.Text = `\\`x\\${y}\\\\\\n${n}`;');
});

test('Robot: mọi khối ra dòng mã JavaScript và Python (golden)', () => {
  const program: ProgramNode[] = [
    { id: 'b1', type: 'FORWARD' },
    { id: 'b2', type: 'REPEAT', times: 4, body: [{ id: 'b3', type: 'TURN_LEFT' }, { id: 'b4', type: 'JUMP' }] },
    { id: 'b5', type: 'IF_OBSTACLE', then: [{ id: 'b6', type: 'TURN_RIGHT' }], else: [{ id: 'b7', type: 'WAIT' }, { id: 'b8', type: 'PICK' }] },
    { id: 'b9', type: 'IF_OBSTACLE', then: [] },
  ];
  expect(robotToJavaScript(program)).toBe(`robot.forward();
for (let i = 0; i < 4; i++) {
  robot.turnLeft();
  robot.jump();
}
if (robot.obstacleAhead()) {
  robot.turnRight();
} else {
  robot.wait();
  robot.pick();
}
if (robot.obstacleAhead()) {
}
`);
  expect(robotToPython(program)).toBe(`robot.forward()
for i in range(4):
    robot.turn_left()
    robot.jump()
if robot.obstacle_ahead():
    robot.turn_right()
else:
    robot.wait()
    robot.pick()
if robot.obstacle_ahead():
    pass
`);
  expect(robotToJavaScript([])).toBe('');
});

test('bộ tô màu ghép lại đúng mã gốc và nhận ra chuỗi, chú thích, số, từ khoá', () => {
  for (const [language, source] of [['javascript', JS], ['python', PY]] as const) {
    const tokens = tokenize(source, language);
    expect(tokens.map((t) => t.text).join('')).toBe(source);
  }
  const kinds = (code: string, language: 'javascript' | 'python') => tokenize(code, language).filter((t) => t.kind !== 'plain').map((t) => `${t.kind}:${t.text}`);
  expect(kinds('let a = 12; // xong', 'javascript')).toEqual(['keyword:let', 'number:12', 'comment:// xong']);
  expect(kinds('x = "a # b" # c', 'python')).toEqual(['string:"a # b"', 'comment:# c']);
  expect(kinds('for i in range(3):', 'python')).toEqual(['keyword:for', 'keyword:in', 'keyword:range', 'number:3']);
});
