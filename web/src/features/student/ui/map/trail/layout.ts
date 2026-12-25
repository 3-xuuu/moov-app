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

/** Bề rộng nút bảng tên (px) theo bề ngang bản đồ (đi ngang: theo chiều cao). Cùng công thức với `--g` ở `TrailMap`: 19% bề ngang, từ 114 tới 250 px. */
export function signWidth(across: number): number {
  return Math.max(114, Math.min(250, across * 0.19));
}

/** Nút giữ trong bản đồ: nửa bề rộng nút (theo `signWidth`), và ở bản đồ ngang (không cuộn dọc được) phần chừa cho thanh trên và nút ở đáy, px. Cùng số với `nodeLeft`, `nodeTop` ở `TrailMap`. */
export const NODE_INSET = 0.57;
export const TOP_BAR = 76;
export const BOTTOM_BAR = 84;

const clamp = (value: number, low: number, high: number) => Math.max(low, Math.min(high, value));

/** Hai khối của nút bảng tên trong khung vẽ 240x202 của `SignNode`: đầu nhân vật và bảng tên, `[nửa bề rộng, trên, dưới]`. */
const HEAD_BOX = [62, 10, 112] as const;
const PLATE_BOX = [112, 105, 190] as const;

/**
 * Bản đồ có hai chấm sát nhau tới mức các bảng tên đè lên nhau không (thế giới riêng của trung tâm được đặt tới 12 chấm một ảnh). Có thì cả bản đồ dùng nút tròn chỉ có số, tên bài chỉ hiện ở bài
 * đang học và bài đang chọn: đổi cả bản đồ một kiểu để em không thấy hai loại nút lẫn lộn. Xét cả chỗ ảnh lặp lại, và xét chỗ nút THẬT SỰ được vẽ: nút sát mép bị đẩy vào trong.
 */
export function crowded(pins: readonly (readonly [number, number])[], ratio: readonly [number, number], horizontal: boolean, across: number): boolean {
  const [w, h] = ratio;
  const tileW = horizontal ? (across * w) / h : across;
  const tileH = horizontal ? across : (across * h) / w;
  const unit = signWidth(across) / 240;
  const inset = signWidth(across) * NODE_INSET;
  const at = (shift: number) =>
    pins.map(([x, y]) => {
      const px = (x / 1000) * tileW;
      const py = (y / 1000) * tileH;
      return horizontal
        ? ([(px + shift * tileW) / unit, clamp(py, TOP_BAR + inset, across - BOTTOM_BAR - inset) / unit] as const)
        : ([clamp(px, inset, across - inset) / unit, (py + shift * tileH) / unit] as const);
    });
  const points = [...at(0), ...at(1)];
  const boxes = [HEAD_BOX, PLATE_BOX];
  return points.some((a, i) =>
    points.slice(i + 1).some((b) => boxes.some(([aw, at0, ab]) => boxes.some(([bw, bt, bb]) => Math.abs(a[0] - b[0]) < aw + bw && a[1] + at0 < b[1] + bb && b[1] + bt < a[1] + ab))),
  );
}

/** Điện thoại phóng bản đồ dọc 1,25 lần rồi cắt đều hai mép cho bảng tên đủ chỗ: chỉ làm khi mọi chấm nằm gọn trong phần còn thấy (chấm của trung tâm có thể ở sát mép). */
export function fitsZoom(pins: readonly (readonly [number, number])[]): boolean {
  return pins.every(([x]) => x >= 270 && x <= 730);
}

/** Tên bài cạnh nút tròn: rộng tối đa, hẹp hơn mức tối thiểu thì chữ vỡ vụn nên đổi bên. */
const NAME_MAX = 128;
const NAME_MIN = 96;

/**
 * Bên và bề rộng (px) của tên bài cạnh nút tròn ở bản đồ dọc. Ưu tiên phía ngoài (phía trong là bài kế của đường uốn); phía ngoài không đủ chỗ thì sang bên rộng hơn. `x` là phần trăm bề ngang bản đồ,
 * `across` là bề ngang bản đồ, `visible` là phần còn thấy (điện thoại phóng bản đồ rồi cắt đều hai mép).
 */
export function nameSpot(x: number, across: number, visible: number): { side: 'left' | 'right'; outer: boolean; width: number } {
  const cut = Math.max(0, (across - visible) / 2);
  const inset = signWidth(across) * NODE_INSET;
  const centre = clamp((x / 100) * across, inset, across - inset);
  const taken = clamp(across * 0.13, 56, 110) / 2 + 14;
  const room = { left: centre - cut - taken, right: across - cut - centre - taken };
  const outside = x >= 50 ? 'right' : 'left';
  const side = room[outside] >= NAME_MIN ? outside : room.left > room.right ? 'left' : 'right';
  return { side, outer: side === outside, width: Math.floor(clamp(room[side], 0, NAME_MAX)) };
}
