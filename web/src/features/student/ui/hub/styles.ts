/**
 * Class dùng chung của app học sinh theo kit.css của Figma v3 (docs/design/v3/kit.css): nút cam có gờ dưới, thẻ trắng viền
 * 2px có gờ dưới dày hơn (trông "ấn được"), bo 16–20px (giọng "Kids"). Chữ trên nút cam là navy đậm: chữ trắng trên cam
 * chỉ đạt 2,5:1 (giống trang công khai).
 */
export const FOCUS = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';
export const FOCUS_LIGHT = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-white';

const BTN =
  'inline-flex shrink-0 touch-manipulation items-center justify-center gap-2 rounded-2xl font-display font-bold whitespace-nowrap transition-transform duration-[120ms] active:translate-y-0.5 motion-reduce:transition-none';

/** Nút chính cam (`.btn-or` của kit): cao 56px, gờ dưới 5px lún còn 3px khi ấn. */
export const BTN_ORANGE = `${BTN} h-14 bg-site-orange px-7 text-lg text-site-night shadow-[0_5px_0_var(--site-orange-edge)] active:shadow-[0_3px_0_var(--site-orange-edge)] ${FOCUS}`;
/** Nút viền trắng trên nền navy. */
export const BTN_OUTLINE_LIGHT = `${BTN} h-14 border-2 border-white/85 px-7 text-lg text-white hover:bg-white/10 ${FOCUS_LIGHT}`;
/** Nút navy (Quét QR, gửi mã). */
export const BTN_NAVY = `${BTN} h-12 bg-site-navy px-5 text-base text-white shadow-[0_4px_0_var(--site-navy-deep)] active:shadow-[0_2px_0_var(--site-navy-deep)] ${FOCUS}`;

/** Thẻ trắng (`.card` của kit): viền 2px, gờ dưới 4px cùng màu viền. */
export const CARD = 'rounded-[calc(20px*var(--tenant-radius-scale,1))] border-2 border-site-lift bg-white shadow-[0_4px_0_var(--site-lift)]';

export const H2 = 'font-display text-xl font-bold tracking-[-0.01em] text-site-ink lg:text-[26px]';

/** Ô nhập lớn của các màn cửa vào (V3-02): cao 56px, chữ 18px (iOS không tự zoom khi chữ ≥ 16px). */
export const KID_INPUT =
  'h-14 w-full rounded-2xl border-2 border-site-lift bg-site-paper-2 px-4 text-lg text-site-ink placeholder:text-site-muted focus:border-site-cyan focus:bg-white focus:outline-none';
