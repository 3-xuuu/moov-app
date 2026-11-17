import type { ComponentProps } from 'react';

/**
 * primary: nút chính duy nhất của màn hình (gần đen). secondary: viền. ghost: chữ. danger: thao tác xoá, gỡ. credit: chỉ cho
 * thao tác về credit (nạp, Figma v3 `.ad-btn.accent`: cam có gờ, chữ navy đêm).
 */
type Variant = 'primary' | 'secondary' | 'ghost' | 'danger' | 'solidDanger' | 'credit';

/** Cùng kiểu với variant `credit`, cho `Link` trông như nút (dẫn sang trang nạp). */
export const CREDIT_BUTTON =
  'bg-site-orange font-semibold text-site-night shadow-[0_2px_0_var(--site-orange-edge)] hover:brightness-95 active:translate-y-px active:shadow-none';

/** Cùng kiểu với variant `secondary`, cho `Link`/`a` trông như nút. */
export const SECONDARY_BUTTON = 'border border-control bg-surface text-ink hover:bg-raised';

const VARIANTS: Record<Variant, string> = {
  primary: 'bg-primary text-white hover:bg-black active:bg-black',
  secondary: SECONDARY_BUTTON,
  ghost: 'text-ink hover:bg-raised',
  danger: 'border border-control bg-surface text-negative hover:bg-pill-negative-bg',
  /** Xác nhận thao tác phá huỷ (hộp thoại): nền đỏ đặc. */
  solidDanger: 'bg-negative text-white hover:brightness-95',
  credit: CREDIT_BUTTON,
};

/** Khung chung của nút, dùng lại cho `Link` trông như nút. */
export const BUTTON_BASE =
  'inline-flex h-10 items-center justify-center gap-2 rounded-[var(--radius-control)] px-4 text-sm font-medium transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent';

// ComponentProps (không phải ButtonHTMLAttributes): có cả `ref`, để màn hình đưa focus về đúng nút (React 19).
type Props = ComponentProps<'button'> & {
  variant?: Variant;
  /** Đang gửi: khoá nút để không bấm hai lần, và báo cho trình đọc màn hình. */
  pending?: boolean;
};

export function Button({ variant = 'secondary', pending = false, disabled, className = '', type = 'button', ...rest }: Props) {
  return (
    <button
      type={type}
      disabled={disabled || pending}
      aria-busy={pending || undefined}
      className={`${BUTTON_BASE} disabled:cursor-not-allowed disabled:opacity-60 ${VARIANTS[variant]} ${className}`}
      {...rest}
    />
  );
}
