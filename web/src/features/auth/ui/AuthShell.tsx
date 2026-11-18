import Link from 'next/link';
import type { ReactNode } from 'react';
import { CheckIcon } from '@/features/public-site/ui/icons';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * Khung các trang tài khoản ở trang Moov, theo bộ khung đăng nhập, đăng ký, kiểm tra email, nhận lời mời và chọn nơi làm
 * việc của Figma v3 (nguồn: ảnh chụp frame, chưa đọc được qua MCP vì hết hạn mức). Không có thanh trên đầy đủ hay chân
 * trang của trang công khai: chỉ logo. Hai kiểu:
 * - `AuthSplit` (đăng nhập, đăng ký): cột ảnh bên trái chiếm cả chiều cao, form ở cột phải;
 * - `AuthCentered` (kiểm tra email, nhận lời mời, đặt mật khẩu, chọn trung tâm): thanh logo trên đầu, nội dung ở giữa.
 * Ô nhập và nút là component dùng chung với trang quản trị; vùng `.site-auth` (globals.css) đổi dáng chúng ở đây.
 */
export function AuthLogo({ className = 'h-9' }: { className?: string }) {
  return (
    <Link href="/" aria-label="Moov App" className="inline-flex rounded focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy">
      <img src="/site/moov-logo.webp" alt="Moov App" width={720} height={184} className={`${className} w-auto`} />
    </Link>
  );
}

/** Cột ảnh + cột form. Dưới 1024px bỏ cột ảnh, chỉ còn thanh logo trên form. */
export function AuthSplit({ image, title, points, children }: { image: string; title: string; points: string[]; children: ReactNode }) {
  return (
    <div className="grid flex-1 grid-cols-1 bg-site-paper-2 lg:grid-cols-[minmax(380px,38%)_minmax(0,1fr)]">
      <aside className="relative hidden overflow-hidden bg-site-night text-white lg:block">
        <img src={image} alt="" width={1024} height={1536} fetchPriority="high" className="absolute inset-0 size-full object-cover object-center" />
        <div aria-hidden="true" className="absolute inset-0 bg-[linear-gradient(180deg,rgba(8,16,48,0)_40%,rgba(8,16,48,0.88)_100%)]" />
        <div className="relative flex h-full min-h-dvh flex-col justify-between p-8 xl:p-10">
          <span className="w-fit rounded-2xl bg-white px-4 py-2.5 shadow-[0_8px_24px_rgba(8,16,48,0.25)]">
            <AuthLogo className="h-8" />
          </span>
          <div>
            <h2 className="font-display text-[32px] leading-[1.15] font-extrabold tracking-[-0.01em] xl:text-[38px]">{title}</h2>
            <ul className="mt-5 flex flex-col gap-2.5">
              {points.map((point) => (
                <li key={point} className="flex items-start gap-3 text-base leading-6 text-white/95">
                  <CheckIcon size={20} stroke={2.6} className="mt-0.5 shrink-0 text-site-green" />
                  {point}
                </li>
              ))}
            </ul>
          </div>
        </div>
      </aside>
      <div className="flex flex-col">
        <header className="border-b border-site-line bg-white px-4 py-3 lg:hidden">
          <AuthLogo />
        </header>
        <div className="flex flex-1 items-center justify-center px-4 py-8 sm:px-8 lg:py-12">{children}</div>
      </div>
    </div>
  );
}

/** Thanh logo trên đầu (cộng một vùng bên phải, ví dụ tên người đang đăng nhập) và nội dung ở giữa. */
export function AuthCentered({ right, children }: { right?: ReactNode; children: ReactNode }) {
  return (
    <div className="flex flex-1 flex-col bg-site-paper-2">
      <header className="border-b border-site-line bg-white">
        <div className="mx-auto flex h-16 max-w-[1440px] items-center justify-between gap-4 px-4 sm:px-8 lg:h-[76px] lg:px-16">
          <AuthLogo className="h-9 lg:h-10" />
          {right}
        </div>
      </header>
      <main className="flex flex-1 items-center justify-center px-4 py-10 sm:px-8 sm:py-14">{children}</main>
    </div>
  );
}

const CARD = 'rounded-3xl border border-site-line bg-white shadow-[0_1px_2px_rgba(15,23,42,0.04),0_16px_40px_rgba(15,23,42,0.06)]';

/**
 * Thẻ trắng 480px: tiêu đề trang (h1), một câu giải thích, nội dung. `cta="orange"` đổi nút chính thành cam (đăng ký);
 * mặc định là navy như các màn còn lại.
 */
export function AuthPanel({ title, subtitle, cta, wide, children }: { title: string; subtitle?: string; cta?: 'orange'; wide?: boolean; children: ReactNode }) {
  return (
    <div className={`${CARD} w-full ${wide ? 'max-w-[560px]' : 'max-w-[480px]'} p-6 sm:p-8 ${cta === 'orange' ? 'site-auth-orange' : ''}`}>
      <h1 className="font-display text-[26px] leading-[1.15] font-extrabold tracking-[-0.01em] text-site-text sm:text-[28px]">{title}</h1>
      {subtitle ? <p className="mt-2 text-[15px] leading-[1.55] text-site-muted">{subtitle}</p> : null}
      <div className="mt-6">{children}</div>
    </div>
  );
}
