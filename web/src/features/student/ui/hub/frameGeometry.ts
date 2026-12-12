/** Cỡ avatar nhỏ nhất còn vẽ khung (nhỏ hơn thì nét khung nhoè thành vệt). */
export const MIN_FRAME_SIZE = 56;

/**
 * Hình học của khung: kích thước ảnh và LỖ tròn bên trong (đường kính, tâm theo tỉ lệ ảnh), đo từ kênh trong suốt của ảnh. Mỗi khung có lỗ lệch tâm khác nhau (rồng đứng ở trên nên lỗ thấp hơn
 * tâm ảnh), nên không thể chỉ phóng ảnh "128%" quanh avatar: avatar sẽ lọt ra ngoài hay hở khỏi khung. Thêm khung mới thì đo lại lỗ (`hole`, `cx`, `cy`).
 */
export const FRAME_GEOMETRY: Record<string, { w: number; h: number; hole: number; cx: number; cy: number }> = {
  'frame-fire-dragon': { w: 312, h: 400, hole: 191, cx: 0.492, cy: 0.5625 },
  'frame-neon': { w: 382, h: 400, hole: 242, cx: 0.487, cy: 0.49 },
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
