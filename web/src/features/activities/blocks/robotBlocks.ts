import * as Blockly from 'blockly/core';
import type { BlockType, ProgramNode } from '../code-grid/gridRunner';

/**
 * Khối lệnh Robot cho Blockly (B24, U15). Dùng chung cho player của học sinh, trình soạn ở Studio (A11) và sau này Xưởng App (U20): một chỗ định nghĩa khối,
 * một chỗ đổi workspace thành chương trình (`toProgram`, cùng hình với `GridRunner.Node` của api) và ngược lại (`loadProgram`).
 *
 * Chương trình là một chuỗi khối nối dưới khối bắt đầu `robot_start` (không xoá, không dời được). Khối rời (không nối vào khối bắt đầu) không chạy.
 * Id khối của chương trình là `b1`, `b2`... theo thứ tự duyệt (id của Blockly chứa ký tự mà api không nhận); `blockIds` đổi ngược về id của Blockly để tô đỏ
 * khối gây lỗi.
 */

export const START_BLOCK = 'robot_start';

/** Kiểu khối (màu, hình mũ của khối bắt đầu) trong theme của Moov. `robot_error` chỉ để tô đỏ khối gây lỗi. */
export const robotTheme = Blockly.Theme.defineTheme('moov-robot', {
  name: 'moov-robot',
  base: Blockly.Themes.Zelos,
  blockStyles: {
    robot_move: { colourPrimary: '#3b82f6' },
    robot_turn: { colourPrimary: '#8b5cf6' },
    robot_action: { colourPrimary: '#f59e0b' },
    robot_control: { colourPrimary: '#10b981' },
    robot_start: { colourPrimary: '#0b1d4d', hat: 'cap' },
    robot_error: { colourPrimary: '#dc2626' },
  },
});

/** Tên khối của Blockly theo loại khối của chương trình. */
export const BLOCKLY_TYPE: Record<BlockType, string> = {
  FORWARD: 'robot_forward',
  TURN_LEFT: 'robot_turn_left',
  TURN_RIGHT: 'robot_turn_right',
  JUMP: 'robot_jump',
  WAIT: 'robot_wait',
  PICK: 'robot_pick',
  REPEAT: 'robot_repeat',
  IF_OBSTACLE: 'robot_if_obstacle',
};
const TYPE_OF_BLOCKLY = Object.fromEntries(Object.entries(BLOCKLY_TYPE).map(([type, name]) => [name, type as BlockType]));

/** Chữ trên khối, theo ngôn ngữ đang dùng (i18n `student.learn.codeGrid.block`). */
export type BlockLabels = Record<BlockType | 'START' | 'TIMES' | 'IF_THEN' | 'IF_ELSE', string>;

/** Đăng ký (hay đăng ký lại) các khối với chữ của ngôn ngữ hiện tại. Gọi mỗi lần dựng workspace. */
export function registerRobotBlocks(labels: BlockLabels) {
  const simple = (type: BlockType, style: string) => ({ type: BLOCKLY_TYPE[type], message0: labels[type], previousStatement: null, nextStatement: null, style });
  Blockly.defineBlocksWithJsonArray([
    { type: START_BLOCK, message0: labels.START, nextStatement: null, style: 'robot_start' },
    simple('FORWARD', 'robot_move'),
    simple('JUMP', 'robot_move'),
    simple('TURN_LEFT', 'robot_turn'),
    simple('TURN_RIGHT', 'robot_turn'),
    simple('WAIT', 'robot_action'),
    simple('PICK', 'robot_action'),
    {
      type: BLOCKLY_TYPE.REPEAT,
      message0: `${labels.REPEAT} %1 ${labels.TIMES}`,
      args0: [{ type: 'field_number', name: 'TIMES', value: 2, min: 1, max: 20, precision: 1 }],
      message1: '%1',
      args1: [{ type: 'input_statement', name: 'BODY' }],
      previousStatement: null,
      nextStatement: null,
      style: 'robot_control',
    },
    {
      type: BLOCKLY_TYPE.IF_OBSTACLE,
      message0: labels.IF_OBSTACLE,
      message1: '%1',
      args1: [{ type: 'input_statement', name: 'THEN' }],
      message2: labels.IF_ELSE,
      message3: '%1',
      args3: [{ type: 'input_statement', name: 'ELSE' }],
      previousStatement: null,
      nextStatement: null,
      style: 'robot_control',
    },
  ]);
}

/** Toolbox một cột (flyout) chỉ gồm các khối bài cho phép, đúng thứ tự trong bài. */
export function toolboxFor(allowed: readonly BlockType[]) {
  return { kind: 'flyoutToolbox', contents: allowed.map((type) => ({ kind: 'block', type: BLOCKLY_TYPE[type] })) };
}

export type ProgramExport = { program: ProgramNode[]; blockIds: Record<string, string>; orphans: number; empty: number };

/** Chương trình của workspace: chuỗi khối nối dưới khối bắt đầu. `blockIds` là id chương trình sang id Blockly; `orphans` là số khối rời không chạy; `empty` là số khối lặp / rẽ nhánh chưa có khối bên trong (api từ chối khi nộp, nên phải sửa trước khi chạy). */
export function toProgram(workspace: Blockly.Workspace): ProgramExport {
  const blockIds: Record<string, string> = {};
  let counter = 0;
  let empty = 0;
  const convert = (first: Blockly.Block | null): ProgramNode[] => {
    const nodes: ProgramNode[] = [];
    for (let block = first; block; block = block.getNextBlock()) {
      const type = TYPE_OF_BLOCKLY[block.type];
      if (!type) continue;
      const id = `b${++counter}`;
      blockIds[id] = block.id;
      const node: ProgramNode = { id, type };
      if (type === 'REPEAT') {
        node.times = Number(block.getFieldValue('TIMES')) || 1;
        node.body = convert(block.getInputTargetBlock('BODY'));
        if (node.body.length === 0) empty++;
      } else if (type === 'IF_OBSTACLE') {
        node.then = convert(block.getInputTargetBlock('THEN'));
        if (node.then.length === 0) empty++;
        const otherwise = convert(block.getInputTargetBlock('ELSE'));
        if (otherwise.length > 0) node.else = otherwise;
      }
      nodes.push(node);
    }
    return nodes;
  };
  const start = workspace.getTopBlocks(true).find((block) => block.type === START_BLOCK);
  const program = convert(start?.getNextBlock() ?? null);
  const total = workspace.getAllBlocks(false).filter((block) => block.type !== START_BLOCK).length;
  return { program, blockIds, orphans: Math.max(0, total - Object.keys(blockIds).length), empty };
}

/** Dựng lại workspace từ một chương trình (soạn lời giải mẫu, khôi phục bài đang làm). Xoá mọi khối cũ, đặt khối bắt đầu ở góc trên trái. */
export function loadProgram(workspace: Blockly.WorkspaceSvg, program: readonly ProgramNode[]) {
  workspace.clear();
  const make = (type: string) => {
    const block = workspace.newBlock(type);
    block.initSvg();
    return block;
  };
  const chain = (parent: Blockly.Block | null, input: string | null, nodes: readonly ProgramNode[]) => {
    let previous: Blockly.Block | null = null;
    for (const node of nodes) {
      const block = make(BLOCKLY_TYPE[node.type]);
      if (node.type === 'REPEAT') {
        block.setFieldValue(String(node.times ?? 1), 'TIMES');
        chain(block, 'BODY', node.body ?? []);
      } else if (node.type === 'IF_OBSTACLE') {
        chain(block, 'THEN', node.then ?? []);
        chain(block, 'ELSE', node.else ?? []);
      }
      if (previous) previous.nextConnection?.connect(block.previousConnection as Blockly.Connection);
      else if (parent && input) parent.getInput(input)?.connection?.connect(block.previousConnection as Blockly.Connection);
      else if (parent) parent.nextConnection?.connect(block.previousConnection as Blockly.Connection);
      previous = block;
    }
  };
  const start = make(START_BLOCK);
  start.setDeletable(false);
  start.setMovable(false);
  start.moveBy(16, 16);
  chain(start, null, program);
  workspace.render();
}

/** Tô đỏ khối gây lỗi (id Blockly), bỏ tô khối trước đó. Truyền null để bỏ hết. Kiểu gốc lưu ở `block.data`. */
export function markErrorBlock(workspace: Blockly.Workspace, blocklyId: string | null) {
  for (const block of workspace.getAllBlocks(false)) {
    if (typeof block.data === 'string' && block.data.startsWith('error:')) {
      block.setStyle(block.data.slice('error:'.length));
      block.data = null;
    }
  }
  if (!blocklyId) return;
  const block = workspace.getBlockById(blocklyId);
  if (!block) return;
  block.data = `error:${block.getStyleName()}`;
  block.setStyle('robot_error');
}
