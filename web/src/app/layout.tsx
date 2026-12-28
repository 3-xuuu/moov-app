import type { Metadata, Viewport } from 'next';
import { Be_Vietnam_Pro } from 'next/font/google';
import { NextIntlClientProvider } from 'next-intl';
import { getLocale } from 'next-intl/server';
import type { ReactNode } from 'react';
import { htmlLang } from '@/i18n/config';
import { QueryProvider } from '@/shared/api/QueryProvider';
import './globals.css';

// Be Vietnam Pro có bộ chữ tiếng Việt đầy đủ (DM Sans của style không có: chữ có dấu sẽ rơi về font hệ thống)
// và có chữ số đều rộng cho bảng số.
const font = Be_Vietnam_Pro({
  subsets: ['vietnamese', 'latin'],
  weight: ['400', '500', '600', '700'],
  variable: '--font-be-vietnam',
  display: 'swap',
  // Không preload: trang công khai dùng Lexend và Inter, nên 8 file Be Vietnam Pro preload ở mọi trang chỉ giành băng thông
  // của ảnh hero (LCP trang chủ). Trang quản trị và app học sinh tải font lúc cần, hiện chữ dự phòng tới khi font về (swap).
  preload: false,
});

export const metadata: Metadata = {
  title: 'Moov App',
  // Biểu tượng mặc định của Moov (dấu M và ngôi sao cam), chép từ docs/design/assets/moov-mark.png. App của từng trung tâm
  // sẽ đặt icon riêng từ logo trung tâm ở layout của trung tâm (AGENTS.md, mục PWA) và ghi đè các dòng này.
  icons: {
    icon: [
      { url: '/favicon.ico', sizes: '48x48' },
      { url: '/icon-32.png', sizes: '32x32', type: 'image/png' },
      { url: '/icon-192.png', sizes: '192x192', type: 'image/png' },
    ],
    apple: { url: '/apple-touch-icon.png', sizes: '180x180' },
  },
};

export const viewport: Viewport = {
  width: 'device-width',
  initialScale: 1,
  viewportFit: 'cover',
};

export default async function RootLayout({ children }: { children: ReactNode }) {
  const locale = await getLocale();

  return (
    <html lang={htmlLang(locale)} className={font.variable}>
      <body>
        <NextIntlClientProvider>
          <QueryProvider>{children}</QueryProvider>
        </NextIntlClientProvider>
      </body>
    </html>
  );
}
