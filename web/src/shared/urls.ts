/**
 * Link giữa trang Moov (`app.moovpark.com`) và trang của trung tâm (`<slug>.app.moovpark.com`), dựng từ origin đang mở
 * nên giữ đúng giao thức và cổng (dev: http, :3000). Hàm thuần, dùng được ở cả Server Component; origin ở trình duyệt
 * lấy bằng `useOrigin` (`shared/useOrigin.ts`), ở server bằng `requestOrigin` (`shared/api/server.ts`).
 */

/** @param platformOrigin origin của trang Moov */
export function centerUrl(platformOrigin: string, slug: string, path: string): string {
  const url = new URL(platformOrigin);
  return `${url.protocol}//${slug}.${url.host}${path}`;
}

/** Tên miền của một trung tâm ("abc.app.moovpark.com") để hiển thị. Chưa có origin (lượt render ở server) thì chỉ slug. */
export function centerHost(platformOrigin: string | null, slug: string | undefined): string {
  if (!slug) return '';
  return platformOrigin ? new URL(centerUrl(platformOrigin, slug, '/')).host : slug;
}

/** @param centerOrigin origin của trang một trung tâm */
export function platformUrl(centerOrigin: string, path: string): string {
  const url = new URL(centerOrigin);
  return `${url.protocol}//${url.host.slice(url.host.indexOf('.') + 1)}${path}`;
}

/**
 * Trang đăng nhập của Moov, kèm `next` để quay lại đúng trang đang mở sau khi đăng nhập.
 * @param current URL đầy đủ của trang đang mở
 * @param onCenter trang đang mở là trang của một trung tâm: đăng nhập nằm ở trang Moov (`platformUrl`)
 */
export function loginUrl(current: string, onCenter: boolean): string {
  const path = `/login?next=${encodeURIComponent(current)}`;
  return onCenter ? platformUrl(new URL(current).origin, path) : path;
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
