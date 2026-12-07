import { headers } from 'next/headers';
import { appIcon, appIconUrl, APP_TOKEN } from '@/features/workshop/publish/appIcons';
import { getAppMeta } from '@/features/workshop/publish/server';
import { clientIpOf } from '@/shared/api/server';

/**
 * Manifest PWA của MỘT app em xuất bản (E2): mỗi app một bản, cài riêng được trên màn hình chính. `id`, `start_url` và `scope` đều là
 * `/my-apps/<token>` (KHÔNG có `/` cuối: scope `/my-apps/<token>/` không chứa chính `start_url`), nên app đã cài không dính scope `/` của app học sinh
 * và hai app của em không dính nhau. Đường dẫn có dấu chấm nên `proxy.ts` không viết lại: route tự đọc host, hỏi api tên và icon (manifest không
 * gửi cookie nên chỉ dùng được endpoint công khai chỉ trả hai trường đó).
 */
export async function GET(_request: Request, { params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  if (!APP_TOKEN.test(token)) return new Response('Not found', { status: 404 });
  // Cùng quy ước với `proxy.ts` và manifest của app học sinh: tenant theo header `host`.
  const requestHeaders = await headers();
  const host = requestHeaders.get('host') ?? '';

  let meta;
  try {
    meta = await getAppMeta(host, token, clientIpOf(requestHeaders));
  } catch {
    return new Response('Unavailable', { status: 503, headers: { 'Retry-After': '5', 'Cache-Control': 'no-store' } });
  }
  if (!meta) return new Response('Not found', { status: 404, headers: { 'Cache-Control': 'no-store' } });

  const icon = appIcon(meta.icon);
  const path = `/my-apps/${token}`;
  const manifest = {
    id: path,
    name: meta.name,
    // Màn hình chính chỉ hiện khoảng 12 ký tự dưới icon.
    short_name: Array.from(meta.name).slice(0, 12).join('').trim(),
    start_url: path,
    scope: path,
    display: 'standalone',
    background_color: icon.color,
    theme_color: icon.color,
    icons: [
      { src: appIconUrl(icon.key, 192), sizes: '192x192', type: 'image/png' },
      { src: appIconUrl(icon.key, 512), sizes: '512x512', type: 'image/png' },
      { src: appIconUrl(icon.key, 512), sizes: '512x512', type: 'image/png', purpose: 'maskable' },
    ],
  };
  return new Response(JSON.stringify(manifest), {
    headers: { 'Content-Type': 'application/manifest+json; charset=utf-8', 'Cache-Control': 'no-store' },
  });
}
