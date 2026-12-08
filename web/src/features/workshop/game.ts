import type { ComponentType, PropValue } from './model';

/**
 * Phần tính thuần của khung vẽ và nhân vật (Nhóm 10, A4): kích thước, di chuyển theo tốc độ và hướng, chạm cạnh, va chạm, bật lại, và hình đã vẽ. Không đụng DOM hay bộ chạy,
 * nên test không cần trình duyệt. Toạ độ tính từ góc TRÊN TRÁI của khung, y hướng xuống; hướng là độ ngược chiều kim đồng hồ (0 sang phải, 90 lên) như App Inventor;
 * tốc độ là điểm ảnh mỗi giây.
 */
export type Box = { x: number; y: number; w: number; h: number };
export type Edge = 'left' | 'right' | 'top' | 'bottom';
export const EDGES: readonly Edge[] = ['left', 'right', 'top', 'bottom'];

export type Shape =
  | { kind: 'point'; x: number; y: number; color: string; width: number }
  | { kind: 'line'; x1: number; y1: number; x2: number; y2: number; color: string; width: number }
  | { kind: 'circle'; x: number; y: number; r: number; color: string; width: number };

/** Số hình giữ lại trên một khung: vẽ nhiều hơn thì bỏ hình cũ nhất (bộ nhớ và thời gian vẽ không phình mãi). */
export const MAX_SHAPES = 1000;
/** Một khung hình chạy tối đa bấy nhiêu sự kiện chạm cạnh và va chạm: chặn nhiều nhân vật chạm nhau cùng lúc làm đứng trang. */
export const MAX_FRAME_EVENTS = 20;
/** Bước thời gian tối đa mỗi lần cập nhật (ms): tab bị ẩn rồi quay lại không làm nhân vật nhảy xuyên tường. */
export const MAX_STEP_MS = 100;

const number = (value: PropValue | undefined, fallback = 0) => (typeof value === 'number' && Number.isFinite(value) ? value : fallback);

/** Cỡ khung. */
export function canvasSize(props: Record<string, PropValue>): { w: number; h: number } {
  return { w: number(props.Width, 280), h: number(props.Height, 240) };
}

/** Cỡ nhân vật: quả bóng là hình tròn đường kính 2 x bán kính, ảnh có Width và Height. */
export function spriteSize(type: ComponentType, props: Record<string, PropValue>): { w: number; h: number } {
  if (type === 'Ball') {
    const d = number(props.Radius, 12) * 2;
    return { w: d, h: d };
  }
  return { w: number(props.Width, 50), h: number(props.Height, 50) };
}

export function overlaps(a: Box, b: Box): boolean {
  return a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;
}

/** Chuẩn hoá hướng về 0 đến 359. */
export function normalizeHeading(degrees: number): number {
  return ((Math.round(degrees) % 360) + 360) % 360;
}

/**
 * Di chuyển một nhân vật `dtMs` mili giây. Chạm cạnh khung thì dừng đúng ở cạnh và báo cạnh đó, CHỈ khi lúc đầu nhân vật chưa nằm sát cạnh ấy (nhân vật cứ đẩy vào tường mà không bật lại
 * thì không báo lại mỗi khung hình).
 */
export function step(box: Box, speed: number, heading: number, dtMs: number, bounds: { w: number; h: number }): { x: number; y: number; edges: Edge[] } {
  const dt = Math.min(Math.max(dtMs, 0), MAX_STEP_MS) / 1000;
  const radians = (heading * Math.PI) / 180;
  let x = box.x + Math.cos(radians) * speed * dt;
  let y = box.y - Math.sin(radians) * speed * dt;
  const edges: Edge[] = [];
  const maxX = Math.max(0, bounds.w - box.w);
  const maxY = Math.max(0, bounds.h - box.h);
  if (x < 0) {
    if (box.x > 0) edges.push('left');
    x = 0;
  } else if (x > maxX) {
    if (box.x < maxX) edges.push('right');
    x = maxX;
  }
  if (y < 0) {
    if (box.y > 0) edges.push('top');
    y = 0;
  } else if (y > maxY) {
    if (box.y < maxY) edges.push('bottom');
    y = maxY;
  }
  return { x, y, edges };
}

/** Hướng mới sau khi bật lại ở một cạnh: cạnh trái, phải đảo chiều ngang; cạnh trên, dưới đảo chiều dọc. Tên cạnh lạ thì giữ hướng. */
export function bounce(heading: number, edge: string): number {
  if (edge === 'left' || edge === 'right') return normalizeHeading(180 - heading);
  if (edge === 'top' || edge === 'bottom') return normalizeHeading(-heading);
  return normalizeHeading(heading);
}

/** Nhân vật trên cùng tại điểm (x, y): danh sách theo thứ tự vẽ, cái đứng sau nằm trên. */
export function hitTest(boxes: { id: string; box: Box }[], x: number, y: number): string | null {
  for (let i = boxes.length - 1; i >= 0; i--) {
    const { id, box } = boxes[i];
    if (x >= box.x && x < box.x + box.w && y >= box.y && y < box.y + box.h) return id;
  }
  return null;
}

/** Thêm hình, bỏ hình cũ nhất khi quá {@link MAX_SHAPES}. */
export function pushShape(shapes: Shape[], shape: Shape): Shape[] {
  const next = [...shapes, shape];
  return next.length > MAX_SHAPES ? next.slice(next.length - MAX_SHAPES) : next;
}

/** Cặp nhân vật đang chồng nhau, khoá `a|b` theo thứ tự tên (mỗi cặp một khoá). */
export function overlappingPairs(items: { id: string; box: Box }[]): Set<string> {
  const pairs = new Set<string>();
  for (let i = 0; i < items.length; i++) {
    for (let j = i + 1; j < items.length; j++) {
      if (overlaps(items[i].box, items[j].box)) pairs.add([items[i].id, items[j].id].sort().join('|'));
    }
  }
  return pairs;
}
