import Link from 'next/link';
import type { ComponentProps } from 'react';

/** Link trông như nút chính (cùng kiểu với `Button` variant primary), cao 48px cho ngón tay. Dùng khi nút dẫn sang trang khác. */
export function LinkButton({ className = '', ...rest }: ComponentProps<typeof Link>) {
  return (
    <Link
      className={`inline-flex h-12 items-center justify-center rounded-[var(--radius-control)] bg-primary px-5 text-base font-medium text-white transition-colors duration-150 hover:bg-black active:bg-black focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${className}`}
      {...rest}
    />
  );
}
