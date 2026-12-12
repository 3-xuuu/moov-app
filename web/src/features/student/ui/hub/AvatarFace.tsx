/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { UserIcon } from './icons';
import { itemImage } from './shop';

/**
 * Hình học của khung: kích thước ảnh và LỖ tròn bên trong (đường kính, tâm theo tỉ lệ ảnh), đo từ kênh trong suốt của ảnh. Mỗi khung có lỗ lệch tâm khác nhau (rồng đứng ở trên nên lỗ thấp hơn
 * tâm ảnh), nên không thể chỉ phóng ảnh "128%" quanh avatar: avatar sẽ lọt ra ngoài hay hở khỏi khung. Thêm khung mới thì đo lại lỗ (`hole`, `cx`, `cy`).
 */
const FRAME_GEOMETRY: Record<string, { w: number; h: number; hole: number; cx: number; cy: number }> = {
  'frame-fire-dragon': { w: 312, h: 400, hole: 191, cx: 0.492, cy: 0.5625 },
  'frame-neon': { w: 382, h: 400, hole: 242, cx: 0.487, cy: 0.49 },
};
/** Lỗ khung nhỏ hơn avatar một chút: mép khung chồng lên viền avatar, không hở. */
const HOLE_RATIO = 0.95;

/** Vị trí và cỡ (px) của ảnh khung quanh một avatar đường kính `size`, để lỗ của khung trùng tâm và ôm sát avatar. */
function frameBox(frame: string | undefined, size: number): { width: number; height: number; left: number; top: number } | null {
  const g = frame ? FRAME_GEOMETRY[frame] : undefined;
  if (!g) return null;
  const scale = (size * HOLE_RATIO) / g.hole;
  const width = g.w * scale;
  const height = g.h * scale;
  return { width, height, left: size / 2 - g.cx * width, top: size / 2 - g.cy * height };
}

/**
 * Mặt avatar dùng chung (thanh trên, menu Em, hồ sơ, bảng xếp hạng): Moov AI mặc trang phục em đã mua trong vòng tròn, kèm khung
 * đã mua. Học sinh không có ảnh thật hay tên thật trong hệ thống (dữ liệu trẻ em, plan mục 4.9), nên chưa mua gì thì là chữ đầu
 * của biệt danh (hoặc hình người khi chưa đặt biệt danh). Ô nhỏ chỉ cắt lấy đầu và ngực của robot; khung chỉ hiện từ cỡ 56px
 * (nhỏ hơn thì nét khung nhoè thành vệt).
 */
export function AvatarFace({
  size,
  initial,
  outfit,
  frame,
  borderClass = 'border-site-cyan',
}: {
  size: number;
  /** Chữ đầu của biệt danh; không có thì hình người. */
  initial?: string;
  /** Khoá vật phẩm đang mặc (`progress.outfit`), api trả `key`. */
  outfit?: string;
  frame?: string;
  borderClass?: string;
}) {
  const outfitSrc = itemImage(outfit);
  const frameSrc = size >= 56 ? itemImage(frame) : null;
  const frameStyle = frameSrc ? frameBox(frame, size) : null;
  const full = size >= 96;
  return (
    <span aria-hidden="true" style={{ width: size, height: size, fontSize: size * 0.42 }} className="relative grid shrink-0 place-items-center">
      <span className={`relative grid size-full place-items-center overflow-hidden rounded-full border-[3px] bg-site-navy font-display font-bold text-white ${borderClass}`}>
        {outfitSrc ? (
          full ? (
            <img src={outfitSrc} alt="" className="h-[96%] w-auto max-w-none object-contain" />
          ) : (
            // Cắt đầu và ngực: ảnh cao 190% vòng tròn, đặt sát trên.
            <img src={outfitSrc} alt="" className="absolute top-[4%] left-1/2 h-[190%] w-auto max-w-none -translate-x-1/2 object-contain" />
          )
        ) : (
          (initial ?? <UserIcon size={size * 0.48} />)
        )}
      </span>
      {frameSrc ? <img src={frameSrc} alt="" style={frameStyle ?? undefined} className="pointer-events-none absolute max-w-none" /> : null}
    </span>
  );
}
