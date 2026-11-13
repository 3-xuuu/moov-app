import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { SITE_ORIGIN } from '@/features/public-site/seo';
import { BRAND_FONTS } from '@/shared/fonts';

/** Gốc để Next đổi canonical và ảnh Open Graph tương đối thành URL tuyệt đối. */
export const metadata: Metadata = { metadataBase: new URL(SITE_ORIGIN) };

/** Trang công khai của Moov (giới thiệu cho trung tâm, danh bạ cho phụ huynh). Mỗi trang tự đặt SiteHeader theo khu của nó. */
export default function SiteLayout({ children }: { children: ReactNode }) {
  return (
    <div className={`${BRAND_FONTS} flex min-h-dvh flex-col bg-white font-body text-base leading-6 text-site-text`}>
      {children}
    </div>
  );
}
