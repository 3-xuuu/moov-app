import type { Metadata } from 'next';
import { headers } from 'next/headers';
import { getTranslations } from 'next-intl/server';
import { appIcon, appIconUrl, APP_TOKEN } from '@/features/workshop/publish/appIcons';
import { PublishedAppScreen } from '@/features/workshop/publish/PublishedAppScreen';
import { getAppMeta } from '@/features/workshop/publish/server';
import { clientIpOf } from '@/shared/api/server';

/**
 * App của em xuất bản (E2). Nằm NGOÀI `(student)` có chủ ý: layout đó gắn `PwaRuntime` (đăng ký `/sw.js` scope `/`), thanh điều hướng và dữ liệu của
 * em, còn trang này phải chạy được với người chưa đăng nhập (app LINK) và có manifest, service worker riêng. Không bao giờ để công cụ tìm kiếm lập
 * chỉ mục và không gửi Referer đi (link app chứa token). Dữ liệu app lấy ở trình duyệt (`PublishedAppScreen`).
 */
export async function generateMetadata({ params }: { params: Promise<{ token: string }> }): Promise<Metadata> {
  const { token } = await params;
  const t = await getTranslations('student.learn.appBuilder.published');
  const base: Metadata = { title: t('title'), robots: { index: false, follow: false }, referrer: 'no-referrer' };
  if (!APP_TOKEN.test(token)) return base;
  try {
    const requestHeaders = await headers();
    const meta = await getAppMeta(requestHeaders.get('host') ?? '', token, clientIpOf(requestHeaders));
    if (!meta) return base;
    return {
      ...base,
      title: meta.name,
      applicationName: meta.name,
      manifest: `/my-apps/${token}/manifest.webmanifest`,
      icons: { icon: appIconUrl(meta.icon, 192), apple: appIconUrl(meta.icon, 180) },
      appleWebApp: { capable: true, title: Array.from(meta.name).slice(0, 12).join('').trim() },
      other: { 'theme-color': appIcon(meta.icon).color },
    };
  } catch {
    // Api chưa trả lời: trang vẫn mở được (dữ liệu app lấy lại ở trình duyệt), chỉ chưa có manifest.
    return base;
  }
}

export default async function MyAppPage({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  return <PublishedAppScreen token={token} />;
}
