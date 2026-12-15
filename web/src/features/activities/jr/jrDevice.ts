/**
 * Quyết định Sân khấu Bé ở máy này dùng được tới đâu. Hàm thuần (không đụng `window`) để test được bằng bảng kích thước.
 *
 * Gốc lỗi "tablet vào bài thấy sân khấu trống" (15/12): trước đây chỉ xét `innerWidth >= 768`. iPad mini dọc (744), tablet
 * Android 7-8" (600-753) và iPad Split View hẹp hơn 768 nên bị xếp cùng điện thoại: trình soạn bị ẩn, em chưa lưu dự án thì
 * chỉ còn sân khấu trống kèm chữ "Điện thoại chỉ chơi xem". Không xét user-agent: iPadOS Safari báo là Mac.
 *
 * Đã đo trình soạn ở khung 4:3 rộng 528 px (tablet 600 px dọc trừ padding hai bên): đủ chỗ, không tràn ngang. Vì vậy hạ ngưỡng
 * sửa xuống 600 px cho cả tablet dọc và cửa sổ máy tính hẹp; điện thoại vẫn chỉ chơi xem (chủ dự án chốt 8/12).
 *
 * - `edit`   : sửa được (tablet từ 600 px, máy tính từ 600 px).
 * - `rotate` : máy tính bảng cảm ứng hẹp dưới 600 px nhưng chưa bị chia đôi màn hình: chơi xem, báo em xoay ngang.
 * - `narrow` : cửa sổ bị thu hẹp (tablet Split View, Slide Over, hay cửa sổ máy tính kéo hẹp dưới 600 px): chơi xem, báo em mở rộng cửa sổ.
 * - `look`   : điện thoại (cảm ứng, cạnh ngắn màn hình dưới 600 px): chỉ chơi xem (chủ dự án chốt 8/12).
 *
 * Máy tính bảng phân biệt với máy tính bằng cảm ứng (`touch`) cộng cạnh ngắn màn hình: máy tính có màn từ 600 px nhưng không cảm ứng,
 * nên cửa sổ kéo hẹp là `narrow` chứ không bị báo "xoay máy tính bảng".
 */
export type JrDevice = 'edit' | 'rotate' | 'narrow' | 'look';

/** Từ chiều rộng này trở lên sửa được ở máy tính và tablet (tablet 7-8" dọc 600 px và laptop kéo hẹp). */
export const EDIT_MIN_WIDTH = 600;
/** Điện thoại (cảm ứng, không phải tablet) chỉ sửa khi rộng từ 768 px như cũ; điện thoại gập 600 px vẫn chỉ chơi xem. */
export const PHONE_EDIT_MIN_WIDTH = 768;
/** Cạnh ngắn của MÀN HÌNH từ mức này là máy tính bảng (điện thoại lớn nhất khoảng 480 px, iPad mini 744, tablet 7" từ 600). */
export const TABLET_MIN_SHORT_SIDE = 600;
/** Dọc hẹp hơn 768 mà sửa được không? Đo ở khung 4:3 rộng 528 px thấy dùng được nên hạ xuống 600 px. */
export const PORTRAIT_EDIT_MIN_WIDTH = EDIT_MIN_WIDTH;

export type JrViewport = {
  /** `window.innerWidth`: bề ngang cửa sổ trang. */
  width: number;
  /** Cạnh ngắn của màn hình vật lý (`min(screen.width, screen.height)`), 0 nếu không biết. */
  screenShortSide: number;
  /** Máy cảm ứng (`navigator.maxTouchPoints > 0`). */
  touch: boolean;
};

export function jrDeviceFor({ width, screenShortSide, touch }: JrViewport): JrDevice {
  const tablet = touch && screenShortSide >= TABLET_MIN_SHORT_SIDE;
  if (width >= (tablet ? PORTRAIT_EDIT_MIN_WIDTH : touch ? PHONE_EDIT_MIN_WIDTH : EDIT_MIN_WIDTH)) return 'edit';
  // Không cảm ứng mà cửa sổ hẹp: máy tính kéo hẹp cửa sổ (điện thoại luôn cảm ứng).
  if (!touch) return 'narrow';
  if (!tablet) return 'look';
  // Cửa sổ hẹp hơn nhiều so với màn hình: người dùng chia đôi màn hình, xoay máy không giúp được.
  return width < screenShortSide * 0.85 ? 'narrow' : 'rotate';
}

/** Chế độ của khung trình soạn: chỉ `edit` mới dựng trình soạn, còn lại chỉ chơi xem. */
export function jrFrameMode(device: JrDevice): 'edit' | 'look' {
  return device === 'edit' ? 'edit' : 'look';
}
