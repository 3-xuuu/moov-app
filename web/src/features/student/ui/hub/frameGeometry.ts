/** Cỡ avatar nhỏ nhất còn vẽ khung (nhỏ hơn thì nét khung nhoè thành vệt). */
export const MIN_FRAME_SIZE = 56;

/**
 * Màu vòng thay cho khung ở avatar nhỏ hơn `MIN_FRAME_SIZE`: ảnh khung phóng quá nhỏ thì nét nhoè và nhô ra làm vỡ bố cục, nên chỉ vẽ một vòng viền cùng tông màu với khung (không đổi cỡ avatar).
 * Giá trị là nền CSS (màu hoặc gradient). Khung mới chưa có ở đây thì avatar nhỏ giữ viền mặc định.
 */
export const FRAME_RING: Record<string, string> = {
  'frame-neon': 'linear-gradient(135deg,#ff3df5,#22d3ee)',
  'frame-fire-dragon': 'linear-gradient(135deg,#ff3b1d,#ffb020)',
  'frame-flower': 'linear-gradient(135deg,#f472b6,#86efac)',
  'frame-ice': 'linear-gradient(135deg,#e0f2fe,#38bdf8)',
  'frame-rainbow': 'conic-gradient(#ef4444,#f59e0b,#eab308,#22c55e,#3b82f6,#a855f7,#ef4444)',
  'frame-ocean': 'linear-gradient(135deg,#38bdf8,#0369a1)',
  'frame-circuit': 'linear-gradient(135deg,#cbd5e1,#22d3ee)',
  'frame-galaxy': 'linear-gradient(135deg,#7c3aed,#312e81)',
  'frame-gold': 'linear-gradient(135deg,#fde68a,#d97706)',
};

/**
 * Hình học của khung: kích thước ảnh và LỖ tròn bên trong (đường kính, tâm theo tỉ lệ ảnh), đo từ kênh trong suốt của ảnh. Mỗi khung có lỗ lệch tâm khác nhau (rồng đứng ở trên nên lỗ thấp hơn
 * tâm ảnh), nên không thể chỉ phóng ảnh "128%" quanh avatar: avatar sẽ lọt ra ngoài hay hở khỏi khung. Thêm khung mới thì đo lại lỗ (`hole`, `cx`, `cy`).
 */
export const FRAME_GEOMETRY: Record<string, { w: number; h: number; hole: number; cx: number; cy: number }> = {
  'frame-fire-dragon': { w: 312, h: 400, hole: 191, cx: 0.492, cy: 0.5625 },
  'frame-neon': { w: 382, h: 400, hole: 242, cx: 0.487, cy: 0.49 },
  'frame-ice': { w: 330, h: 400, hole: 199, cx: 0.498, cy: 0.501 },
  'frame-gold': { w: 341, h: 400, hole: 217, cx: 0.5, cy: 0.575 },
  'frame-flower': { w: 398, h: 400, hole: 206, cx: 0.496, cy: 0.5 },
  'frame-rainbow': { w: 358, h: 400, hole: 212, cx: 0.5, cy: 0.557 },
  'frame-galaxy': { w: 404, h: 400, hole: 229, cx: 0.5, cy: 0.495 },
  'frame-circuit': { w: 401, h: 400, hole: 229, cx: 0.5, cy: 0.498 },
  'frame-ocean': { w: 390, h: 400, hole: 215, cx: 0.494, cy: 0.499 },
};
/** Lỗ khung nhỏ hơn avatar một chút: mép khung chồng lên viền avatar, không hở. */
const HOLE_RATIO = 0.95;

/** Vị trí và cỡ (px) của ảnh khung quanh một avatar đường kính `size`, để lỗ của khung trùng tâm và ôm sát avatar. */
export function frameBox(frame: string | undefined, size: number): { width: number; height: number; left: number; top: number } | null {
  const g = frame ? FRAME_GEOMETRY[frame] : undefined;
  if (!g) return null;
  const scale = (size * HOLE_RATIO) / g.hole;
  const width = g.w * scale;
  const height = g.h * scale;
  return { width, height, left: size / 2 - g.cx * width, top: size / 2 - g.cy * height };
}


/**
 * Phần khung nhô ra ngoài avatar ở bốn phía (px, không âm). Khung lớn hơn avatar (lỗ chỉ bằng khoảng 60% ảnh), nên phải để dành chỗ này trong bố cục:
 * không thì khung đè lên chữ và biểu tượng bên cạnh (cúp, tên, hạng).
 */
export function frameOverhang(frame: string | undefined, size: number): { top: number; right: number; bottom: number; left: number } | null {
  const box = frameBox(frame, size);
  if (!box) return null;
  return {
    top: Math.max(0, -box.top),
    left: Math.max(0, -box.left),
    right: Math.max(0, box.left + box.width - size),
    bottom: Math.max(0, box.top + box.height - size),
  };
}

/**
 * Đường kính avatar để TOÀN BỘ ảnh khung vừa chiều cao `height` (px): dùng ở thanh trên, nơi khung nhô ra không được vượt khỏi thanh. Khung chưa có hình học thì trả null.
 */
export function sizeToFitFrameHeight(frame: string | undefined, height: number): number | null {
  const g = frame ? FRAME_GEOMETRY[frame] : undefined;
  if (!g) return null;
  return Math.round((g.hole * height) / (g.h * HOLE_RATIO));
}
