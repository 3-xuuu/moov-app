import type { Metadata } from 'next';
import { Inter, Lexend } from 'next/font/google';
import type { ReactNode } from 'react';
import { SITE_ORIGIN } from '@/features/public-site/seo';

/** Gốc để Next đổi canonical và ảnh Open Graph tương đối thành URL tuyệt đối. */
export const metadata: Metadata = { metadataBase: new URL(SITE_ORIGIN) };

// Font của frame V0-07/V0-08 (Figma v3): Lexend cho tiêu đề và nút, Inter cho chữ thường. Cả hai có bộ chữ tiếng Việt.
// Chỉ nạp ở trang công khai; trang quản trị và app học sinh giữ Be Vietnam Pro.
const lexend = Lexend({ subsets: ['vietnamese', 'latin'], weight: ['500', '600', '700', '800'], variable: '--font-lexend', display: 'swap' });
const inter = Inter({ subsets: ['vietnamese', 'latin'], weight: ['400', '500', '600', '700'], variable: '--font-inter', display: 'swap' });

/** Trang công khai của Moov (giới thiệu cho trung tâm, danh bạ cho phụ huynh). Mỗi trang tự đặt SiteHeader theo khu của nó. */
export default function SiteLayout({ children }: { children: ReactNode }) {
  return (
    <div className={`${lexend.variable} ${inter.variable} flex min-h-dvh flex-col bg-white font-body text-base leading-6 text-site-text`}>
      {children}
    </div>
  );
}
