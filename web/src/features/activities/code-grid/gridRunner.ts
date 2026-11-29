/**
 * Bộ chạy bài lập trình Robot trên lưới (`CODE_GRID`, B24), phía trình duyệt: CHỈ để vẽ hoạt hình và báo lỗi tức thì. Điểm do server chấm bằng
 * `GridRunner.java`; hai bộ chạy PHẢI cho cùng kết quả và dùng chung các ca mẫu ở `api/src/test/resources/grid-cases/cases.json` (JUnit và
 * `e2e/grid-runner.spec.ts`). Đổi luật ở đây thì đổi cả `GridRunner.java` và thêm ca mẫu. Mô tả luật đầy đủ nằm ở Javadoc của `GridRunner.java`.
 */

export type BlockType = 'FORWARD' | 'TURN_LEFT' | 'TURN_RIGHT' | 'JUMP' | 'WAIT' | 'PICK' | 'REPEAT' | 'IF_OBSTACLE';
export const ALL_BLOCKS: readonly BlockType[] = ['FORWARD', 'TURN_LEFT', 'TURN_RIGHT', 'JUMP', 'WAIT', 'PICK', 'REPEAT', 'IF_OBSTACLE'];

/** Một khối của chương trình (cây JSON, cùng hình với `GridRunner.Node`). */
export type ProgramNode = {
  id: string;
  type: BlockType;
  times?: number;
  body?: ProgramNode[];
  then?: ProgramNode[];
  else?: ProgramNode[];
};

export type FailureReason = 'HIT_CRATE' | 'HIT_TREE' | 'WATER' | 'OUT_OF_GRID' | 'GOAL_NOT_REACHED' | 'STEP_LIMIT';
export type Failure = { step: number; blockId: string | null; x: number; y: number; reason: FailureReason };

/** Một khung hoạt hình: robot ở đâu, quay hướng nào và đã nhặt bao nhiêu xu sau khi chạy khối `blockId`. */
export type TraceStep = { blockId: string; x: number; y: number; dir: number; coins: number; picked: boolean };

export type RunResult = { reached: boolean; coins: number; coinsTotal: number; blocks: number; steps: number; stars: number; error: Failure | null };

export const STEP_LIMIT = 1000;
export const MAX_DEPTH = 6;

const DX = [0, 1, 0, -1];
const DY = [-1, 0, 1, 0];

export const countCoins = (rows: readonly string[]): number => rows.reduce((total, row) => total + [...row].filter((c) => c === 'o').length, 0);

export function countBlocks(program: readonly ProgramNode[] | undefined): number {
  return (program ?? []).reduce((total, node) => total + 1 + countBlocks(node.body) + countBlocks(node.then) + countBlocks(node.else), 0);
}

/** Ô xuất phát và hướng nhìn đầu tiên (0 bắc, 1 đông, 2 nam, 3 tây). Lưới đã hợp lệ có đúng một ô xuất phát. */
export function findStart(rows: readonly string[]): { x: number; y: number; dir: number } {
  for (let y = 0; y < rows.length; y++) {
    for (let x = 0; x < rows[y].length; x++) {
      const dir = '^>v<'.indexOf(rows[y][x]);
      if (dir >= 0) return { x, y, dir };
    }
  }
  return { x: 0, y: 0, dir: 1 };
}

class RunError extends Error {
  constructor(readonly failure: Failure) {
    super(failure.reason);
  }
}

export function runGrid(rows: readonly string[], starBlocks: number, program: readonly ProgramNode[]): { result: RunResult; trace: TraceStep[] } {
  const height = rows.length;
  const width = rows[0].length;
  const cells = rows.map((row) => [...row]);
  const start = findStart(rows);
  let { x, y, dir } = start;
  cells[y][x] = '.';
  let coins = 0;
  let steps = 0;
  let lastBlock: string | null = null;
  const trace: TraceStep[] = [];
  const total = countCoins(rows);

  const inside = (cx: number, cy: number) => cx >= 0 && cy >= 0 && cx < width && cy < height;
  const fail = (reason: FailureReason, blockId: string | null) => new RunError({ step: steps, blockId, x, y, reason });
  const snapshot = (blockId: string, picked = false) => trace.push({ blockId, x, y, dir, coins, picked });

  function move(node: ProgramNode, distance: number) {
    const tx = x + DX[dir] * distance;
    const ty = y + DY[dir] * distance;
    if (distance === 2) {
      const mx = x + DX[dir];
      const my = y + DY[dir];
      if (!inside(mx, my)) throw fail('OUT_OF_GRID', node.id);
      if (cells[my][mx] === 'T') throw fail('HIT_TREE', node.id);
    }
    if (!inside(tx, ty)) throw fail('OUT_OF_GRID', node.id);
    const cell = cells[ty][tx];
    if (cell === 'B') throw fail('HIT_CRATE', node.id);
    if (cell === 'T') throw fail('HIT_TREE', node.id);
    if (cell === '~') throw fail('WATER', node.id);
    x = tx;
    y = ty;
    snapshot(node.id);
  }

  function obstacleAhead(): boolean {
    const tx = x + DX[dir];
    const ty = y + DY[dir];
    return !inside(tx, ty) || cells[ty][tx] === 'B' || cells[ty][tx] === 'T' || cells[ty][tx] === '~';
  }

  function exec(nodes: readonly ProgramNode[] | undefined, depth: number) {
    if (!nodes) return;
    if (depth > MAX_DEPTH) throw fail('STEP_LIMIT', null);
    for (const node of nodes) {
      if (++steps > STEP_LIMIT) throw fail('STEP_LIMIT', node.id);
      lastBlock = node.id;
      switch (node.type) {
        case 'FORWARD':
          move(node, 1);
          break;
        case 'JUMP':
          move(node, 2);
          break;
        case 'TURN_LEFT':
          dir = (dir + 3) % 4;
          snapshot(node.id);
          break;
        case 'TURN_RIGHT':
          dir = (dir + 1) % 4;
          snapshot(node.id);
          break;
        case 'WAIT':
          snapshot(node.id);
          break;
        case 'PICK': {
          const picked = cells[y][x] === 'o';
          if (picked) {
            cells[y][x] = '.';
            coins++;
          }
          snapshot(node.id, picked);
          break;
        }
        case 'REPEAT':
          for (let i = 0; i < (node.times ?? 0); i++) exec(node.body, depth + 1);
          break;
        case 'IF_OBSTACLE':
          exec(obstacleAhead() ? node.then : node.else, depth + 1);
          break;
        default:
          throw new Error(`Khối lạ: ${String(node.type)}`);
      }
    }
  }

  let error: Failure | null = null;
  try {
    exec(program, 0);
    if (cells[y][x] !== '*') error = { step: steps, blockId: lastBlock, x, y, reason: 'GOAL_NOT_REACHED' };
  } catch (e) {
    if (!(e instanceof RunError)) throw e;
    error = e.failure;
  }
  const blocks = countBlocks(program);
  const reached = error === null;
  const stars = !reached ? 0 : coins < total ? 1 : blocks <= starBlocks ? 3 : 2;
  return { result: { reached, coins, coinsTotal: total, blocks, steps, stars, error }, trace };
}
