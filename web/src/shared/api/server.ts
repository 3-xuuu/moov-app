import { cache } from 'react';
import type { components } from './schema';

/**
 * Server của web chỉ gọi endpoint công khai `/api/public/...` (plan mục 4.4): dữ liệu cần đăng nhập chỉ lấy ở trình
 * duyệt. Gọi thẳng `API_INTERNAL_URL` (container `api` ở prod, localhost:8080 ở dev), kèm `X-Forwarded-Host` để api biết
 * trung tâm, như Caddy gửi.
 */
const API_INTERNAL_URL = process.env.API_INTERNAL_URL ?? 'http://localhost:8080';
const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

export type PublicCenter = components['schemas']['PublicCenterResponse'];

const HEX_COLOR = /^#[0-9a-f]{6}$/i;

/**
 * Trung tâm của slug, null nếu không có (hoặc là trung tâm MOOV). `cache` của React: layout, metadata và page trong
 * cùng một request chỉ gọi api một lần. Không cache giữa các request: chủ trung tâm đổi logo là thấy ngay.
 */
export const getPublicCenter = cache(async (slug: string): Promise<PublicCenter | null> => {
  const res = await fetch(`${API_INTERNAL_URL}/api/public/centers/current`, {
    headers: { 'X-Forwarded-Host': `${slug}.${APP_DOMAIN}`, Accept: 'application/json' },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`/api/public/centers/current trả ${res.status}`);
  return (await res.json()) as PublicCenter;
});

/** Màu chính đưa vào CSS variable: chỉ nhận đúng dạng #rrggbb, dù api đã kiểm tra (giá trị đi thẳng vào thuộc tính style). */
export function safeColor(color: string | undefined): string | undefined {
  return color && HEX_COLOR.test(color) ? color : undefined;
}
