/**
 * Bố cục bản đồ đường mòn (Nhóm 13): hàm thuần, không đụng DOM. Chấm bài của MỘT ảnh tile đặt theo thứ tự (chấm n là bài n); hết chấm thì ảnh lặp lại và các chấm dùng lại từ đầu
 * ở ảnh kế. Toạ độ ra là phần trăm của CẢ bản đồ (các ảnh xếp dọc, hay xếp NGANG khi `horizontal`), để nút đặt bằng `left/top` theo %.
 */
export type TrailNode = { index: number; tile: number; x: number; y: number };

/** `pins` là phần mười phần trăm của ảnh (0 đến 1000), `count` là số bài (cả bài thường lẫn đề thi). */
export function layoutTrail(count: number, pins: readonly (readonly [number, number])[], horizontal = false): { tiles: number; nodes: TrailNode[] } {
  if (pins.length === 0 || count <= 0) return { tiles: 1, nodes: [] };
  const tiles = Math.max(1, Math.ceil(count / pins.length));
  const nodes: TrailNode[] = [];
  for (let index = 0; index < count; index++) {
    const tile = Math.floor(index / pins.length);
    const [px, py] = pins[index % pins.length]!;
    nodes.push(horizontal ? { index, tile, x: ((tile + px / 1000) / tiles) * 100, y: py / 10 } : { index, tile, x: px / 10, y: ((tile + py / 1000) / tiles) * 100 });
  }
  return { tiles, nodes };
}

/** Điểm giữa hai nút liền kề: chỗ đặt nhãn "Chặng n" khi đổi chặng. */
export function midpoint(a: TrailNode, b: TrailNode): { x: number; y: number } {
  return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 };
}

export type NodeState = 'done' | 'current' | 'locked' | 'open';

/**
 * Trạng thái một bài. Khoá MỀM, chỉ ở web (server không đổi): bài sau bài đang học mà chưa làm gì thì "khoá"; bài đã có bài tập làm dở thì mở (em đã học trước đó). Học xong cả khoá
 * (không còn bài hiện tại) thì không bài nào khoá.
 */
export function nodeState(opts: { done: boolean; isCurrent: boolean; number: number; currentNumber: number | null; activitiesDone: number }): NodeState {
  if (opts.isCurrent) return 'current';
  if (opts.done) return 'done';
  if (opts.currentNumber !== null && opts.number > opts.currentNumber && opts.activitiesDone === 0) return 'locked';
  return 'open';
}
