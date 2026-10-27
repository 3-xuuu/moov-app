import { useSyncExternalStore } from 'react';

/**
 * Link giữa trang Moov (`app.moovpark.com`) và trang của trung tâm (`<slug>.app.moovpark.com`), dựng từ origin đang mở
 * nên giữ đúng giao thức và cổng (dev: http, :3000).
 */

const noSubscribe = () => () => {};

/**
 * Origin của trang, null khi render ở server. Dùng `useSyncExternalStore` thay vì đọc `window` lúc render: server và lần
 * hydrate đầu cùng ra null, rồi React render lại với giá trị thật, không lệch hydration.
 */
export function useOrigin(): string | null {
  return useSyncExternalStore(noSubscribe, () => window.location.origin, () => null);
}

/** @param platformOrigin origin của trang Moov */
export function centerUrl(platformOrigin: string, slug: string, path: string): string {
  const url = new URL(platformOrigin);
  return `${url.protocol}//${slug}.${url.host}${path}`;
}

/** @param centerOrigin origin của trang một trung tâm */
export function platformUrl(centerOrigin: string, path: string): string {
  const url = new URL(centerOrigin);
  return `${url.protocol}//${url.host.slice(url.host.indexOf('.') + 1)}${path}`;
}

/**
 * Link `next` sau đăng nhập chỉ được trỏ về trang Moov hoặc một trung tâm của nó: không để kẻ xấu gửi link đăng nhập
 * chuyển người dùng sang trang lạ (open redirect).
 */
export function safeNext(next: string | null | undefined, platformOrigin: string): string | null {
  if (!next) return null;
  try {
    const home = new URL(platformOrigin);
    const url = new URL(next, home);
    const sameSite = url.host === home.host || url.host.endsWith(`.${home.host}`);
    return sameSite && url.protocol === home.protocol ? url.toString() : null;
  } catch {
    return null;
  }
}
