import * as Blockly from 'blockly/core';
import { COMPONENT_DEFS, eventTargets, eventsFor, screensOf, typeOf, type Design, type Expr, type Stmt, type TopBlock } from './model';

/**
 * Khối Blockly của Xưởng App (B28, U20): một chỗ định nghĩa khối, một chỗ đổi workspace thành `TopBlock[]` (`toBlocks`, cùng hình với `AppProjects.java`) và ngược lại
 * (`loadBlocks`). Nhóm: Điều khiển, Logic, Toán, Văn bản, Danh sách, Biến và khối riêng của từng thành phần. Không có khối gọi mạng hay chạy mã.
 *
 * Danh sách thành phần của thiết kế đổi thì ô chọn (thành phần, sự kiện, thuộc tính, biến) đổi theo: các hàm tạo lựa chọn đọc `design` hiện tại qua {@link setDesign}.
 * Khối cấp cao là `ws_event` (trình xử lý) và `ws_declare` (biến toàn cục); khối rời khác không chạy và bị đếm là "khối rời".
 */
export type BlockLabels = Record<string, string>;

let design: Design = { components: [] };
/** Thiết kế hiện tại cho các ô chọn của khối. Gọi trước khi dựng workspace và mỗi khi thiết kế đổi. */
export function setDesign(next: Design) {
  design = next;
}

export const workshopTheme = Blockly.Theme.defineTheme('moov-workshop', {
  name: 'moov-workshop',
  base: Blockly.Themes.Zelos,
  blockStyles: {
    ws_event: { colourPrimary: '#0b1d4d', hat: 'cap' },
    ws_control: { colourPrimary: '#10b981' },
    ws_logic: { colourPrimary: '#3b82f6' },
    ws_math: { colourPrimary: '#8b5cf6' },
    ws_text: { colourPrimary: '#ec4899' },
    ws_list: { colourPrimary: '#f59e0b' },
    ws_var: { colourPrimary: '#ef4444' },
    ws_component: { colourPrimary: '#0891b2' },
  },
});

const NONE: [string, string] = ['—', ''];
const options = (items: string[]): [string, string][] => (items.length > 0 ? items.map((item) => [item, item] as [string, string]) : [NONE]);

/** Thành phần có thể có trình xử lý sự kiện (các màn hình và các thành phần có sự kiện). */
const eventComponents = () => options([...screensOf(design), ...design.components.filter((c) => COMPONENT_DEFS[c.type].events.length > 0).map((c) => c.id)]);
const screenNames = () => options(screensOf(design));
const allComponents = () => options(design.components.map((c) => c.id));
const soundComponents = () => options(design.components.filter((c) => c.type === 'Sound').map((c) => c.id));

function componentOf(block: Blockly.Block | null): string {
  return block?.getFieldValue('COMPONENT') ?? '';
}

function eventOptions(this: Blockly.FieldDropdown): [string, string][] {
  const type = typeOf(design, componentOf(this.getSourceBlock()));
  return options(type ? eventsFor(type) : []);
}

function propOptions(writable: boolean) {
  return function (this: Blockly.FieldDropdown): [string, string][] {
    const type = typeOf(design, componentOf(this.getSourceBlock()));
    const props = type && type !== 'Screen' ? COMPONENT_DEFS[type].props.filter((def) => !writable || def.writable) : [];
    return options(props.map((def) => def.name));
  };
}

function methodOptions(this: Blockly.FieldDropdown): [string, string][] {
  const type = typeOf(design, componentOf(this.getSourceBlock()));
  return options(type && type !== 'Screen' ? COMPONENT_DEFS[type].methods : []);
}

function varOptions(this: Blockly.FieldDropdown): [string, string][] {
  const workspace = this.getSourceBlock()?.workspace;
  const names = (workspace?.getBlocksByType('ws_declare', false) ?? []).map((b) => String(b.getFieldValue('NAME'))).filter((name) => name !== '');
  return options([...new Set(names)]);
}

/**
 * Đổi thành phần thì ô phụ thuộc (sự kiện, thuộc tính, phương thức) về lựa chọn đầu của thành phần mới nếu giá trị cũ không còn hợp. Chạy ở `onchange` của khối (sau khi giá trị
 * thành phần đã đổi), không ở bộ kiểm giá trị của ô: lúc đó giá trị mới chưa được ghi nên các hàm tạo lựa chọn sẽ đọc nhầm thành phần cũ.
 */
function keepValid(block: Blockly.Block, field: string) {
  const target = block.getField(field) as Blockly.FieldDropdown | null;
  if (!target || block.isInFlyout) return;
  const valid = target.getOptions(false).map((o) => o[1]);
  if (!valid.includes(String(target.getValue()))) target.setValue(valid[0] ?? '');
}

const NAME_PATTERN = /^[A-Za-z_][A-Za-z0-9_]{0,24}$/;

function dropdown(generator: () => [string, string][]) {
  return new Blockly.FieldDropdown(generator as unknown as () => [string, string][]);
}

/** Đăng ký (hay đăng ký lại) các khối với chữ của ngôn ngữ hiện tại. Gọi mỗi lần dựng workspace. */
export function registerWorkshopBlocks(L: BlockLabels) {
  const define = (type: string, init: (this: Blockly.Block) => void) => {
    Blockly.Blocks[type] = { init };
  };
  const statement = (block: Blockly.Block, style: string) => {
    block.setStyle(style);
    block.setPreviousStatement(true);
    block.setNextStatement(true);
  };
  const value = (block: Blockly.Block, style: string) => {
    block.setStyle(style);
    block.setOutput(true);
  };

  define('ws_event', function () {
    this.setStyle('ws_event');
    this.appendDummyInput().appendField(L.when).appendField(new Blockly.FieldDropdown(eventComponents as unknown as () => [string, string][]), 'COMPONENT').appendField(new Blockly.FieldDropdown(eventOptions as unknown as () => [string, string][]), 'EVENT');
    this.appendStatementInput('DO').appendField(L.do);
    this.setOnChange(() => keepValid(this, 'EVENT'));
  });
  define('ws_declare', function () {
    this.setStyle('ws_var');
    this.appendValueInput('VALUE').appendField(L.declare).appendField(new Blockly.FieldTextInput('score', (text: string) => (NAME_PATTERN.test(text) ? text : null)), 'NAME').appendField(L.declareTo);
  });
  define('ws_set_prop', function () {
    statement(this, 'ws_component');
    this.appendValueInput('VALUE').appendField(L.set).appendField(dropdown(allComponents as never), 'COMPONENT');
    // Ô thuộc tính nằm trong cùng dòng: dựng lại bằng appendField trên input giá trị.
    this.getInput('VALUE')!.insertFieldAt(2, new Blockly.FieldLabel('.'), 'DOT');
    this.getInput('VALUE')!.insertFieldAt(3, new Blockly.FieldDropdown(propOptions(true) as unknown as () => [string, string][]), 'PROP');
    this.getInput('VALUE')!.appendField(L.to);
    this.setOnChange(() => keepValid(this, 'PROP'));
  });
  define('ws_call', function () {
    statement(this, 'ws_component');
    this.appendDummyInput().appendField(L.call).appendField(new Blockly.FieldDropdown(soundComponents as unknown as () => [string, string][]), 'COMPONENT').appendField('.').appendField(new Blockly.FieldDropdown(methodOptions as unknown as () => [string, string][]), 'METHOD');
    this.setOnChange(() => keepValid(this, 'METHOD'));
  });
  define('ws_open_screen', function () {
    statement(this, 'ws_control');
    this.appendDummyInput().appendField(L.openScreen).appendField(dropdown(screenNames as never), 'SCREEN');
  });
  define('ws_close_screen', function () {
    statement(this, 'ws_control');
    this.appendDummyInput().appendField(L.closeScreen);
  });
  define('ws_if', function () {
    statement(this, 'ws_control');
    this.appendValueInput('COND').appendField(L.if);
    this.appendStatementInput('THEN').appendField(L.then);
    this.appendStatementInput('ELSE').appendField(L.else);
  });
  define('ws_repeat', function () {
    statement(this, 'ws_control');
    this.appendValueInput('TIMES').appendField(L.repeat);
    this.appendStatementInput('DO').appendField(L.times);
  });
  define('ws_while', function () {
    statement(this, 'ws_control');
    this.appendValueInput('COND').appendField(L.while);
    this.appendStatementInput('DO').appendField(L.do);
  });
  define('ws_set_var', function () {
    statement(this, 'ws_var');
    this.appendValueInput('VALUE').appendField(L.set).appendField(new Blockly.FieldDropdown(varOptions as unknown as () => [string, string][]), 'NAME').appendField(L.to);
  });
  define('ws_list_add', function () {
    statement(this, 'ws_list');
    this.appendValueInput('ITEM').appendField(L.listAdd);
    this.appendDummyInput().appendField(L.listTo).appendField(new Blockly.FieldDropdown(varOptions as unknown as () => [string, string][]), 'NAME');
    this.setInputsInline(true);
  });

  define('ws_num', function () {
    value(this, 'ws_math');
    this.appendDummyInput().appendField(new Blockly.FieldNumber(0, -1e12, 1e12), 'VALUE');
  });
  define('ws_text', function () {
    value(this, 'ws_text');
    this.appendDummyInput().appendField('“').appendField(new Blockly.FieldTextInput('', (text: string) => (text.length <= 500 ? text : null)), 'VALUE').appendField('”');
  });
  define('ws_bool', function () {
    value(this, 'ws_logic');
    this.appendDummyInput().appendField(new Blockly.FieldDropdown([[L.true, 'true'], [L.false, 'false']]), 'VALUE');
  });
  define('ws_get_prop', function () {
    value(this, 'ws_component');
    this.appendDummyInput().appendField(dropdown(allComponents as never), 'COMPONENT').appendField('.').appendField(new Blockly.FieldDropdown(propOptions(false) as unknown as () => [string, string][]), 'PROP');
    this.setOnChange(() => keepValid(this, 'PROP'));
  });
  define('ws_get_var', function () {
    value(this, 'ws_var');
    this.appendDummyInput().appendField(new Blockly.FieldDropdown(varOptions as unknown as () => [string, string][]), 'NAME');
  });
  const binary = (type: string, style: string, ops: [string, string][]) =>
    define(type, function () {
      value(this, style);
      this.appendValueInput('A');
      this.appendDummyInput().appendField(new Blockly.FieldDropdown(ops), 'OP');
      this.appendValueInput('B');
      this.setInputsInline(true);
    });
  binary('ws_math', 'ws_math', [['+', '+'], ['−', '-'], ['×', '*'], ['÷', '/'], [L.remainder, '%']]);
  binary('ws_compare', 'ws_logic', [['=', '=='], ['≠', '!='], ['<', '<'], ['≤', '<='], ['>', '>'], ['≥', '>=']]);
  binary('ws_logic', 'ws_logic', [[L.and, 'and'], [L.or, 'or']]);
  const unary = (type: string, style: string, label: string) =>
    define(type, function () {
      value(this, style);
      this.appendValueInput('A').appendField(label);
    });
  unary('ws_not', 'ws_logic', L.not);
  unary('ws_text_length', 'ws_text', L.textLength);
  unary('ws_list_length', 'ws_list', L.listLength);
  define('ws_join', function () {
    value(this, 'ws_text');
    this.appendValueInput('P0').appendField(L.join);
    this.appendValueInput('P1');
    this.appendValueInput('P2');
    this.setInputsInline(true);
  });
  define('ws_random_int', function () {
    value(this, 'ws_math');
    this.appendValueInput('FROM').appendField(L.random);
    this.appendValueInput('TO').appendField(L.randomTo);
    this.setInputsInline(true);
  });
  define('ws_list_create', function () {
    value(this, 'ws_list');
    this.appendValueInput('I0').appendField(L.listCreate);
    this.appendValueInput('I1');
    this.appendValueInput('I2');
    this.setInputsInline(true);
  });
  define('ws_list_get', function () {
    value(this, 'ws_list');
    this.appendValueInput('INDEX').appendField(L.listGet);
    this.appendDummyInput().appendField(L.listOf).appendField(new Blockly.FieldDropdown(varOptions as unknown as () => [string, string][]), 'NAME');
    this.setInputsInline(true);
  });
}

type ToolboxItem = { kind: 'block'; type: string; fields?: Record<string, string>; inputs?: Record<string, unknown> };
const block = (type: string, fields?: Record<string, string>, inputs?: Record<string, unknown>): ToolboxItem => ({ kind: 'block', type, fields, inputs });
const shadow = (type: string, fields: Record<string, string | number>) => ({ shadow: { type, fields } });

/** Thanh chọn khối theo nhóm. Mỗi thành phần có khối riêng (đặt thuộc tính, đọc thuộc tính, Sound.Play...). */
export function toolboxFor(current: Design, L: BlockLabels) {
  const props = current.components.flatMap((component) => {
    const defs = COMPONENT_DEFS[component.type].props;
    const writable = defs.find((def) => def.writable);
    const items: ToolboxItem[] = [];
    if (writable) items.push(block('ws_set_prop', { COMPONENT: component.id, PROP: writable.name }, { VALUE: shadow(writable.kind === 'int' ? 'ws_num' : writable.kind === 'bool' ? 'ws_bool' : 'ws_text', writable.kind === 'int' ? { VALUE: Number(writable.initial) } : writable.kind === 'bool' ? { VALUE: 'true' } : { VALUE: '' }) }));
    if (defs.length > 0) items.push(block('ws_get_prop', { COMPONENT: component.id, PROP: defs[0].name }));
    for (const method of COMPONENT_DEFS[component.type].methods) items.push(block('ws_call', { COMPONENT: component.id, METHOD: method }));
    return items;
  });
  const firstEvent = eventTargets(current);
  return {
    kind: 'categoryToolbox',
    contents: [
      { kind: 'category', name: L.catControl, categorystyle: 'ws_event', contents: [...firstEvent.map((e) => block('ws_event', { COMPONENT: e.component, EVENT: e.event })), block('ws_if', undefined, { COND: shadow('ws_bool', { VALUE: 'true' }) }), block('ws_repeat', undefined, { TIMES: shadow('ws_num', { VALUE: 3 }) }), block('ws_while'), ...(screensOf(current).length > 1 ? [block('ws_open_screen', { SCREEN: screensOf(current)[1] }), block('ws_close_screen')] : [])] },
      { kind: 'category', name: L.catLogic, categorystyle: 'ws_logic', contents: [block('ws_bool'), block('ws_compare', undefined, { A: shadow('ws_num', { VALUE: 0 }), B: shadow('ws_num', { VALUE: 0 }) }), block('ws_logic'), block('ws_not')] },
      { kind: 'category', name: L.catMath, categorystyle: 'ws_math', contents: [block('ws_num'), block('ws_math', undefined, { A: shadow('ws_num', { VALUE: 0 }), B: shadow('ws_num', { VALUE: 1 }) }), block('ws_random_int', undefined, { FROM: shadow('ws_num', { VALUE: 1 }), TO: shadow('ws_num', { VALUE: 6 }) })] },
      { kind: 'category', name: L.catText, categorystyle: 'ws_text', contents: [block('ws_text'), block('ws_join', undefined, { P0: shadow('ws_text', { VALUE: '' }), P1: shadow('ws_text', { VALUE: '' }) }), block('ws_text_length')] },
      { kind: 'category', name: L.catList, categorystyle: 'ws_list', contents: [block('ws_list_create'), block('ws_list_get', undefined, { INDEX: shadow('ws_num', { VALUE: 1 }) }), block('ws_list_length'), block('ws_list_add')] },
      { kind: 'category', name: L.catVar, categorystyle: 'ws_var', contents: [block('ws_declare', undefined, { VALUE: shadow('ws_num', { VALUE: 0 }) }), block('ws_get_var'), block('ws_set_var', undefined, { VALUE: shadow('ws_num', { VALUE: 0 }) })] },
      { kind: 'category', name: L.catComponents, categorystyle: 'ws_component', contents: props },
    ],
  };
}

// ── Workspace → dự án ────────────────────────────────────────────────────────

export type BlocksExport = { blocks: TopBlock[]; blockIds: Record<string, string>; loose: number; holes: number };

const NUM0: Expr = { type: 'num', value: 0 };

/** Đổi workspace thành danh sách khối cấp cao. `holes` là số ô giá trị còn trống (thay bằng số 0), `loose` là số khối rời không thuộc trình xử lý hay khai báo nào. */
export function toBlocks(workspace: Blockly.Workspace): BlocksExport {
  const blockIds: Record<string, string> = {};
  let counter = 0;
  let holes = 0;
  const tag = (b: Blockly.Block): string => {
    const id = `b${++counter}`;
    blockIds[id] = b.id;
    return id;
  };
  const input = (b: Blockly.Block, name: string): Expr => {
    const child = b.getInputTargetBlock(name);
    if (!child) {
      holes++;
      return NUM0;
    }
    return expr(child);
  };
  const optional = (b: Blockly.Block, name: string): Expr | null => {
    const child = b.getInputTargetBlock(name);
    return child ? expr(child) : null;
  };
  const expr = (b: Blockly.Block): Expr => {
    tag(b);
    switch (b.type) {
      case 'ws_num':
        return { type: 'num', value: Number(b.getFieldValue('VALUE')) || 0 };
      case 'ws_text':
        return { type: 'text', value: String(b.getFieldValue('VALUE') ?? '') };
      case 'ws_bool':
        return { type: 'bool', value: b.getFieldValue('VALUE') === 'true' };
      case 'ws_get_prop':
        return { type: 'get_prop', component: String(b.getFieldValue('COMPONENT')), prop: String(b.getFieldValue('PROP')) };
      case 'ws_get_var':
        return { type: 'get_var', name: String(b.getFieldValue('NAME')) };
      case 'ws_math':
        return { type: 'math', op: b.getFieldValue('OP') as '+', a: input(b, 'A'), b: input(b, 'B') };
      case 'ws_compare':
        return { type: 'compare', op: b.getFieldValue('OP') as '==', a: input(b, 'A'), b: input(b, 'B') };
      case 'ws_logic':
        return { type: 'logic', op: b.getFieldValue('OP') as 'and', a: input(b, 'A'), b: input(b, 'B') };
      case 'ws_not':
        return { type: 'not', a: input(b, 'A') };
      case 'ws_text_length':
        return { type: 'text_length', a: input(b, 'A') };
      case 'ws_list_length':
        return { type: 'list_length', a: input(b, 'A') };
      case 'ws_join': {
        const parts = ['P0', 'P1', 'P2'].map((name) => optional(b, name)).filter((e): e is Expr => e !== null);
        if (parts.length === 0) {
          holes++;
          parts.push({ type: 'text', value: '' });
        }
        return { type: 'join', parts };
      }
      case 'ws_random_int':
        return { type: 'random_int', from: input(b, 'FROM'), to: input(b, 'TO') };
      case 'ws_list_create':
        return { type: 'list_create', items: ['I0', 'I1', 'I2'].map((name) => optional(b, name)).filter((e): e is Expr => e !== null) };
      case 'ws_list_get':
        return { type: 'list_get', name: String(b.getFieldValue('NAME')), index: input(b, 'INDEX') };
      default:
        holes++;
        return NUM0;
    }
  };
  const chain = (first: Blockly.Block | null): Stmt[] => {
    const out: Stmt[] = [];
    for (let b = first; b; b = b.getNextBlock()) {
      tag(b);
      switch (b.type) {
        case 'ws_set_prop':
          out.push({ type: 'set_prop', component: String(b.getFieldValue('COMPONENT')), prop: String(b.getFieldValue('PROP')), value: input(b, 'VALUE') });
          break;
        case 'ws_call':
          out.push({ type: 'call', component: String(b.getFieldValue('COMPONENT')), method: String(b.getFieldValue('METHOD')) });
          break;
        case 'ws_if':
          out.push({ type: 'if', cond: input(b, 'COND'), then: chain(b.getInputTargetBlock('THEN')), else: chain(b.getInputTargetBlock('ELSE')) });
          break;
        case 'ws_repeat':
          out.push({ type: 'repeat', times: input(b, 'TIMES'), body: chain(b.getInputTargetBlock('DO')) });
          break;
        case 'ws_while':
          out.push({ type: 'while', cond: input(b, 'COND'), body: chain(b.getInputTargetBlock('DO')) });
          break;
        case 'ws_set_var':
          out.push({ type: 'set_var', name: String(b.getFieldValue('NAME')), value: input(b, 'VALUE') });
          break;
        case 'ws_open_screen':
          out.push({ type: 'open_screen', screen: String(b.getFieldValue('SCREEN')) });
          break;
        case 'ws_close_screen':
          out.push({ type: 'close_screen' });
          break;
        case 'ws_list_add':
          out.push({ type: 'list_add', name: String(b.getFieldValue('NAME')), item: input(b, 'ITEM') });
          break;
        default:
          break;
      }
    }
    return out;
  };

  const blocks: TopBlock[] = [];
  let loose = 0;
  for (const top of workspace.getTopBlocks(true)) {
    if (top.type === 'ws_declare') {
      tag(top);
      blocks.push({ type: 'declare', name: String(top.getFieldValue('NAME')), value: input(top, 'VALUE') });
    } else if (top.type === 'ws_event') {
      tag(top);
      blocks.push({ type: 'event', component: String(top.getFieldValue('COMPONENT')), event: String(top.getFieldValue('EVENT')), body: chain(top.getInputTargetBlock('DO')) });
    } else {
      loose++;
    }
  }
  return { blocks, blockIds, loose, holes };
}

// ── Dự án → workspace ────────────────────────────────────────────────────────

/** Dựng lại workspace từ dự án (xoá khối cũ). Khai báo biến dựng TRƯỚC để các ô chọn biến có sẵn lựa chọn. */
export function loadBlocks(workspace: Blockly.WorkspaceSvg, blocks: readonly TopBlock[]) {
  workspace.clear();
  const make = (type: string) => {
    const created = workspace.newBlock(type);
    created.initSvg();
    return created;
  };
  const plug = (parent: Blockly.Block, name: string, child: Blockly.Block) => {
    const connection = parent.getInput(name)?.connection;
    if (connection && child.outputConnection) connection.connect(child.outputConnection);
  };
  const setExpr = (parent: Blockly.Block, name: string, e: Expr) => plug(parent, name, expr(e));
  const expr = (e: Expr): Blockly.Block => {
    switch (e.type) {
      case 'num': {
        const b = make('ws_num');
        b.setFieldValue(e.value, 'VALUE');
        return b;
      }
      case 'text': {
        const b = make('ws_text');
        b.setFieldValue(e.value, 'VALUE');
        return b;
      }
      case 'bool': {
        const b = make('ws_bool');
        b.setFieldValue(String(e.value), 'VALUE');
        return b;
      }
      case 'get_prop': {
        const b = make('ws_get_prop');
        b.setFieldValue(e.component, 'COMPONENT');
        b.setFieldValue(e.prop, 'PROP');
        return b;
      }
      case 'get_var': {
        const b = make('ws_get_var');
        b.setFieldValue(e.name, 'NAME');
        return b;
      }
      case 'math':
      case 'compare':
      case 'logic': {
        const b = make(`ws_${e.type}`);
        b.setFieldValue(e.op, 'OP');
        setExpr(b, 'A', e.a);
        setExpr(b, 'B', e.b);
        return b;
      }
      case 'not':
      case 'text_length':
      case 'list_length': {
        const b = make(`ws_${e.type}`);
        setExpr(b, 'A', e.a);
        return b;
      }
      case 'join': {
        const b = make('ws_join');
        e.parts.slice(0, 3).forEach((part, i) => setExpr(b, `P${i}`, part));
        return b;
      }
      case 'random_int': {
        const b = make('ws_random_int');
        setExpr(b, 'FROM', e.from);
        setExpr(b, 'TO', e.to);
        return b;
      }
      case 'list_create': {
        const b = make('ws_list_create');
        e.items.slice(0, 3).forEach((item, i) => setExpr(b, `I${i}`, item));
        return b;
      }
      case 'list_get': {
        const b = make('ws_list_get');
        b.setFieldValue(e.name, 'NAME');
        setExpr(b, 'INDEX', e.index);
        return b;
      }
    }
  };
  const chain = (parent: Blockly.Block, input: string, list: readonly Stmt[]) => {
    let previous: Blockly.Block | null = null;
    for (const s of list) {
      const b = statement(s);
      if (previous) previous.nextConnection?.connect(b.previousConnection!);
      else parent.getInput(input)?.connection?.connect(b.previousConnection!);
      previous = b;
    }
  };
  const statement = (s: Stmt): Blockly.Block => {
    switch (s.type) {
      case 'set_prop': {
        const b = make('ws_set_prop');
        b.setFieldValue(s.component, 'COMPONENT');
        b.setFieldValue(s.prop, 'PROP');
        setExpr(b, 'VALUE', s.value);
        return b;
      }
      case 'call': {
        const b = make('ws_call');
        b.setFieldValue(s.component, 'COMPONENT');
        b.setFieldValue(s.method, 'METHOD');
        return b;
      }
      case 'if': {
        const b = make('ws_if');
        setExpr(b, 'COND', s.cond);
        chain(b, 'THEN', s.then);
        chain(b, 'ELSE', s.else);
        return b;
      }
      case 'repeat': {
        const b = make('ws_repeat');
        setExpr(b, 'TIMES', s.times);
        chain(b, 'DO', s.body);
        return b;
      }
      case 'while': {
        const b = make('ws_while');
        setExpr(b, 'COND', s.cond);
        chain(b, 'DO', s.body);
        return b;
      }
      case 'set_var': {
        const b = make('ws_set_var');
        b.setFieldValue(s.name, 'NAME');
        setExpr(b, 'VALUE', s.value);
        return b;
      }
      case 'list_add': {
        const b = make('ws_list_add');
        b.setFieldValue(s.name, 'NAME');
        setExpr(b, 'ITEM', s.item);
        return b;
      }
      case 'open_screen': {
        const b = make('ws_open_screen');
        b.setFieldValue(s.screen, 'SCREEN');
        return b;
      }
      case 'close_screen':
        return make('ws_close_screen');
    }
  };
  let y = 12;
  const place = (b: Blockly.BlockSvg) => {
    b.moveBy(12, y);
    y += b.getHeightWidth().height + 24;
  };
  for (const top of blocks) {
    if (top.type !== 'declare') continue;
    const b = make('ws_declare');
    b.setFieldValue(top.name, 'NAME');
    setExpr(b, 'VALUE', top.value);
    (b as Blockly.BlockSvg).render();
    place(b as Blockly.BlockSvg);
  }
  for (const top of blocks) {
    if (top.type !== 'event') continue;
    const b = make('ws_event');
    b.setFieldValue(top.component, 'COMPONENT');
    b.setFieldValue(top.event, 'EVENT');
    chain(b, 'DO', top.body);
    (b as Blockly.BlockSvg).render();
    place(b as Blockly.BlockSvg);
  }
}

/** Tô đỏ (hay bỏ tô) khối có id Blockly cho trước, dùng để chỉ khối thiếu giá trị. */
export function markLoose(workspace: Blockly.Workspace, ids: string[]) {
  for (const b of workspace.getAllBlocks(false)) (b as Blockly.BlockSvg).setHighlighted?.(ids.includes(b.id));
}
