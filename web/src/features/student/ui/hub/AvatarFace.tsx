/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { UserIcon } from './icons';
import { FRAME_RING, frameBox, frameOverhang, MIN_FRAME_SIZE } from './frameGeometry';
import { avatarImage } from './avatars';
import { itemImage } from './shop';

/**
 * Mặt avatar dùng chung (thanh trên, menu Em, hồ sơ, bảng xếp hạng): Moov AI mặc trang phục em đã mua trong vòng tròn, kèm khung
 * đã mua. Học sinh không có ảnh thật hay tên thật trong hệ thống (dữ liệu trẻ em, plan mục 4.9), nên chưa mua gì thì là chữ đầu
 * của biệt danh (hoặc hình người khi chưa đặt biệt danh). Ô nhỏ chỉ cắt lấy đầu và ngực của robot; khung chỉ hiện từ cỡ `MIN_FRAME_SIZE`
 * (nhỏ hơn thì nét khung nhoè thành vệt).
 */
export function AvatarFace({
  size,
  initial,
  outfit,
  frame,
  avatar,
  borderClass = 'border-site-cyan',
}: {
  size: number;
  /** Chữ đầu của biệt danh; không có thì hình người. */
  initial?: string;
  /** Khoá vật phẩm đang mặc (`progress.outfit`), api trả `key`. */
  outfit?: string;
  frame?: string;
  /** Avatar miễn phí em đã chọn (`progress.avatar`): hiện khi em chưa mặc trang phục nào. */
  avatar?: string;
  borderClass?: string;
}) {
  const outfitSrc = itemImage(outfit);
  const avatarSrc = outfitSrc ? null : avatarImage(avatar);
  const frameSrc = size >= MIN_FRAME_SIZE ? itemImage(frame) : null;
  const frameStyle = frameSrc ? frameBox(frame, size) : null;
  const room = frameSrc ? frameOverhang(frame, size) : null;
  const full = size >= 96;
  // Avatar nhỏ: vòng viền cùng tông với khung thay cho ảnh khung (xem `FRAME_RING`).
  const ring = !frameSrc && frame ? (FRAME_RING[frame] ?? null) : null;
  const face = (
    <span aria-hidden="true" style={{ width: size, height: size, fontSize: size * 0.42 }} className="relative grid shrink-0 place-items-center">
      <span
        className={`relative grid size-full place-items-center overflow-hidden rounded-full border-[3px] bg-site-navy font-display font-bold text-white ${ring ? 'border-transparent' : borderClass}`}
        style={ring ? { backgroundImage: `linear-gradient(var(--site-navy, #074694), var(--site-navy, #074694)), ${ring}`, backgroundOrigin: 'border-box', backgroundClip: 'padding-box, border-box' } : undefined}
      >
        {outfitSrc ? (
          full ? (
            <img src={outfitSrc} alt="" className="h-[96%] w-auto max-w-none object-contain" />
          ) : (
            // Cắt đầu và ngực: ảnh cao 190% vòng tròn, đặt sát trên.
            <img src={outfitSrc} alt="" className="absolute top-[4%] left-1/2 h-[190%] w-auto max-w-none -translate-x-1/2 object-contain" />
          )
        ) : avatarSrc ? (
          <img src={avatarSrc} alt="" className="size-full object-cover" />
        ) : (
          (initial ?? <UserIcon size={size * 0.48} />)
        )}
      </span>
      {frameSrc ? <img src={frameSrc} alt="" style={frameStyle ?? undefined} className="pointer-events-none absolute max-w-none" /> : null}
    </span>
  );
  // Khung nhô ra ngoài avatar: để dành chỗ (padding) cho bố cục, không để khung đè lên chữ bên cạnh.
  return room ? (
    <span aria-hidden="true" className="inline-block shrink-0" style={{ padding: `${room.top}px ${room.right}px ${room.bottom}px ${room.left}px` }}>
      {face}
    </span>
  ) : (
    face
  );
}
