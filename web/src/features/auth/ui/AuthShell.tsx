import Link from 'next/link';
import type { ReactNode } from 'react';
import { MoovMark } from '@/shared/ui/MoovMark';

/**
 * Khung các trang đăng ký, đăng nhập ở trang Moov: thanh trên 48px mang tên sản phẩm. Vùng nội dung rộng tới 960px;
 * mỗi trang tự giữ cột của mình (AuthPanel là cột 420px ở giữa, trang đăng ký thêm cột xem trước bên cạnh).
 */
export function AuthShell({ aside, children }: { aside?: ReactNode; children: ReactNode }) {
  return (
    <div className="flex min-h-dvh flex-col">
      <header className="border-b border-border bg-surface pt-[env(safe-area-inset-top)]">
        <div className="flex h-12 items-center justify-between px-4 sm:px-6">
          <Link href="/" className="flex items-center gap-2 text-[15px] font-semibold">
            <MoovMark />
            Moov App
          </Link>
          {aside}
        </div>
      </header>
      <main className="flex-1 px-4 pt-10 pb-[calc(2.5rem+env(safe-area-inset-bottom))] sm:pt-16">
        <div className="mx-auto w-full max-w-[960px]">{children}</div>
      </main>
    </div>
  );
}

/**
 * Cột 420px: tiêu đề trang (h1 24px), một câu giải thích, khối nội dung trên nền trắng, và dòng dưới khối (ví dụ link
 * sang trang đăng nhập).
 */
export function AuthPanel({ title, subtitle, footer, children }: { title: string; subtitle?: string; footer?: ReactNode; children: ReactNode }) {
  return (
    <div className="mx-auto w-full max-w-[420px]">
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{title}</h1>
      {subtitle ? <p className="mt-2 text-sm text-muted">{subtitle}</p> : null}
      <div className="mt-6 rounded-[var(--radius-card)] border border-border bg-surface p-6">{children}</div>
      {footer ? <p className="mt-6 text-sm text-muted">{footer}</p> : null}
    </div>
  );
}
