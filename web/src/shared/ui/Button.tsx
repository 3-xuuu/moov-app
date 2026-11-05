import type { ComponentProps } from 'react';

/** primary: nút chính duy nhất của màn hình (gần đen). secondary: viền. ghost: chữ. danger: thao tác xoá, gỡ. */
type Variant = 'primary' | 'secondary' | 'ghost' | 'danger';

const VARIANTS: Record<Variant, string> = {
  primary: 'bg-primary text-white hover:bg-black active:bg-black',
  secondary: 'border border-control bg-surface text-ink hover:bg-raised',
  ghost: 'text-ink hover:bg-raised',
  danger: 'border border-control bg-surface text-negative hover:bg-pill-negative-bg',
};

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
      className={`inline-flex h-10 items-center justify-center gap-2 rounded-[var(--radius-control)] px-4 text-sm font-medium transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-60 ${VARIANTS[variant]} ${className}`}
      {...rest}
    />
  );
}
