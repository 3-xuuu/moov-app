import type { ProgramNode } from './gridRunner';

/**
 * "Xem code" của Robot (L1): đổi chương trình khối (`toProgram`) thành JavaScript hay Python để em ĐỌC. Hàm thuần, không chạy mã. `robot` là nhân vật trong bài; `obstacleAhead()` là
 * khối "nếu có vật cản phía trước".
 */
export function robotToJavaScript(program: readonly ProgramNode[]): string {
  return emit(program, 'js');
}

export function robotToPython(program: readonly ProgramNode[]): string {
  return emit(program, 'py');
}

const JS_CALLS: Record<string, string> = { FORWARD: 'forward', TURN_LEFT: 'turnLeft', TURN_RIGHT: 'turnRight', JUMP: 'jump', WAIT: 'wait', PICK: 'pick' };
const PY_CALLS: Record<string, string> = { FORWARD: 'forward', TURN_LEFT: 'turn_left', TURN_RIGHT: 'turn_right', JUMP: 'jump', WAIT: 'wait', PICK: 'pick' };

function emit(program: readonly ProgramNode[], lang: 'js' | 'py'): string {
  const rows = lines(program, 0, 0, lang);
  return rows.length > 0 ? rows.join('\n') + '\n' : '';
}

function lines(list: readonly ProgramNode[], depth: number, loops: number, lang: 'js' | 'py'): string[] {
  const js = lang === 'js';
  const pad = (js ? '  ' : '    ').repeat(depth);
  const inner = (nodes: readonly ProgramNode[] | undefined, nextLoops = loops) => {
    const rows = lines(nodes ?? [], depth + 1, nextLoops, lang);
    return rows.length > 0 || js ? rows : [`${(js ? '  ' : '    ').repeat(depth + 1)}pass`];
  };
  const out: string[] = [];
  for (const node of list) {
    switch (node.type) {
      case 'REPEAT': {
        const times = node.times ?? 1;
        const v = ['i', 'j', 'k'][loops] ?? `i${loops}`;
        if (js) out.push(`${pad}for (let ${v} = 0; ${v} < ${times}; ${v}++) {`, ...inner(node.body, loops + 1), `${pad}}`);
        else out.push(`${pad}for ${v} in range(${times}):`, ...inner(node.body, loops + 1));
        break;
      }
      case 'IF_OBSTACLE':
        if (js) {
          out.push(`${pad}if (robot.obstacleAhead()) {`, ...inner(node.then));
          if ((node.else ?? []).length > 0) out.push(`${pad}} else {`, ...inner(node.else));
          out.push(`${pad}}`);
        } else {
          out.push(`${pad}if robot.obstacle_ahead():`, ...inner(node.then));
          if ((node.else ?? []).length > 0) out.push(`${pad}else:`, ...inner(node.else));
        }
        break;
      default:
        out.push(`${pad}robot.${(js ? JS_CALLS : PY_CALLS)[node.type]}()${js ? ';' : ''}`);
    }
  }
  return out;
}
