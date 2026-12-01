/**
 * Tên miền riêng của trung tâm (C5): host lạ (không phải `app.moovpark.com` hay `<slug>.app.moovpark.com`) có thể là tên miền riêng đã xác minh của một trung tâm. Hỏi api
 * (`/api/public/centers/current` với `X-Forwarded-Host` là host đó: api tự phân giải tenant, web không tự đoán) và nhớ cả kết quả CÓ (30 giây) lẫn KHÔNG (5 giây), để host lạ không biến mỗi request thành
 * một lượt gọi api. Chỉ dùng ở server (proxy.ts, route manifest).
 */
const API_INTERNAL_URL = process.env.API_INTERNAL_URL ?? 'http://localhost:8080';
/** Có: 30 giây. Không: 5 giây, để tên miền vừa xác minh xong không phải chờ lâu mới vào được (chủ trung tâm bấm "Kiểm tra" rồi mở thử ngay). */
const TTL_MS = 30_000;
const NEGATIVE_TTL_MS = 5_000;
const MAX_ENTRIES = 1_000;
/** Dạng host hợp lệ (chữ thường, ít nhất hai nhãn): khác dạng này thì không bao giờ là tên miền riêng, khỏi hỏi api. */
const HOST = /^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/;

type Entry = { slug: string | null; expiresAt: number };
const cache = new Map<string, Entry>();

/** Slug của trung tâm có tên miền riêng đã xác minh là `host` (không cổng); null nếu không có. Lỗi mạng hay api lỗi: null và KHÔNG nhớ (lượt sau thử lại). */
export async function slugOfCustomHost(host: string): Promise<string | null> {
  const h = host.toLowerCase();
  if (h.length > 253 || !HOST.test(h)) return null;
  const hit = cache.get(h);
  if (hit && hit.expiresAt > Date.now()) return hit.slug;
  let slug: string | null;
  try {
    const res = await fetch(`${API_INTERNAL_URL}/api/public/centers/current`, {
      headers: { 'X-Forwarded-Host': h, Accept: 'application/json' },
      cache: 'no-store',
      signal: AbortSignal.timeout(3_000),
    });
    if (res.status === 404) slug = null;
    else if (res.ok) slug = ((await res.json()) as { slug?: string }).slug ?? null;
    else return null;
  } catch {
    return null;
  }
  if (cache.size >= MAX_ENTRIES) cache.clear();
  cache.set(h, { slug, expiresAt: Date.now() + (slug ? TTL_MS : NEGATIVE_TTL_MS) });
  return slug;
}
