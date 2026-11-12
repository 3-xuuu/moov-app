import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { SITE_ORIGIN } from '@/features/public-site/seo';

/** Gốc để Next đổi canonical và ảnh Open Graph tương đối thành URL tuyệt đối. */
export const metadata: Metadata = { metadataBase: new URL(SITE_ORIGIN) };

/** Trang công khai của Moov (giới thiệu cho trung tâm, danh bạ cho phụ huynh). Mỗi trang tự đặt SiteHeader theo khu của nó. */
export default function SiteLayout({ children }: { children: ReactNode }) {
  return <div className="flex min-h-dvh flex-col bg-surface text-base leading-6">{children}</div>;
}
