import type { SiteArea } from './ui/SiteHeader';

/** Query của các trang dùng chung hai khu (/terms, /privacy, /contact). */
export type AreaSearch = { from?: string | string[] };

/**
 * Trang dùng chung hai khu chọn thanh trên và chân trang theo `?from=educators` (link ở chân trang khu trung tâm); không có
 * thì là khu gia đình. Chỉ nhận đúng giá trị `educators`, giá trị khác bỏ qua. Canonical vẫn là đường dẫn không query.
 */
export function siteArea(search: AreaSearch): SiteArea {
  const from = Array.isArray(search.from) ? search.from[0] : search.from;
  return from === 'educators' ? 'educators' : 'family';
}
