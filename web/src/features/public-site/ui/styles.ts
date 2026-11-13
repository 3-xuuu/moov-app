/**
 * Class dùng chung của trang công khai, đặt theo lớp của frame V0-07/V0-08 (docs/design/v3/00-nen-tang.html): `.btn-or`,
 * `.btn-out`, `.lp-eb`, `.lp-h2`, `.lp-lead`. Khác thiết kế có chủ đích: chữ trên nút cam là navy đậm (chữ trắng trên
 * cam chỉ đạt 2,5:1), nhãn nhỏ màu `site-eyebrow` (cam đậm hơn để đạt 4,5:1).
 */
export const FOCUS = 'focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy';
export const FOCUS_LIGHT = 'focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-white';

const BTN = 'inline-flex shrink-0 items-center justify-center gap-2 rounded-[10px] font-display font-extrabold whitespace-nowrap transition-transform duration-150 hover:-translate-y-px active:translate-y-px';

/** Nút cam có gờ dưới (`.btn-or`): h-11 mặc định, thêm `h-[52px] px-[22px] text-[15px]` cho bản lớn. */
export const BTN_ORANGE = `${BTN} h-11 bg-site-orange px-[18px] text-sm text-site-night shadow-[0_4px_0_var(--site-orange-edge)] active:shadow-[0_2px_0_var(--site-orange-edge)]`;
/** Nút viền navy (`.btn-out`). */
export const BTN_OUTLINE = `${BTN} h-11 border-2 border-site-night px-[18px] text-sm tracking-[0.02em] text-site-night hover:bg-site-paper-2`;
/** Nút viền trắng trên nền navy (`.btn-out.light`). */
export const BTN_OUTLINE_LIGHT = `${BTN} h-11 border-2 border-white/85 px-[18px] text-sm tracking-[0.02em] text-white hover:bg-white/10`;

export const EYEBROW = 'mb-3.5 flex items-center gap-2 font-display text-[13px] leading-none font-bold tracking-[0.1em] uppercase text-site-eyebrow';
export const H2 = 'font-display text-[26px] leading-[1.2] font-extrabold tracking-[-0.01em] md:text-[40px] md:leading-[1.15]';
export const LEAD = 'mt-2 max-w-[720px] text-[15px] leading-[1.55] text-site-muted md:mt-3.5 md:text-lg md:leading-[1.6]';
/** Khung ngang của mọi khối: 16px ở điện thoại, 80px ở 1440 như thiết kế. */
export const WRAP = 'mx-auto w-full max-w-[1440px] px-4 sm:px-8 lg:px-20';
