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
/** Dạng host hợp lệ (chữ thường, ít nhất hai nhãn, nhãn cuối có chữ cái nên KHÔNG nhận địa chỉ IP): khác dạng này thì không bao giờ là tên miền riêng, khỏi hỏi api. */
const HOST = /^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]([a-z0-9-]{0,61}[a-z0-9])?$/;

type Entry = { slug: string | null; expiresAt: number };
/** Theo thứ tự thêm vào (Map giữ thứ tự), nên khi đầy thì bỏ mục cũ nhất, không xoá cả bộ nhớ của các tên miền thật. */
const cache = new Map<string, Entry>();
/** Lượt hỏi đang chạy theo host: nhiều request cùng host chờ chung MỘT lượt gọi api. */
const inflight = new Map<string, Promise<Lookup>>();
/** Trần số lượt hỏi api đang chạy cùng lúc: host lạ bịa ra hàng loạt không thể dồn api (vượt thì coi là chưa trả lời được). */
const MAX_INFLIGHT = 20;

export type Lookup = { status: 'ok'; slug: string | null } | { status: 'unavailable' };

/**
 * Hỏi api host này là của trung tâm nào. `unavailable` khi api lỗi, quá hạn hay đang quá tải: KHÔNG nhớ kết quả, nhưng nếu còn mục cũ có slug thì dùng tiếp (api khởi động lại lúc deploy
 * không làm tên miền thật báo "không tìm thấy"). Người gọi trả 503 chứ không 404 cho `unavailable`.
 */
export async function lookupCustomHost(host: string): Promise<Lookup> {
  const h = host.toLowerCase();
  if (h.length > 253 || !HOST.test(h)) return { status: 'ok', slug: null };
  const hit = cache.get(h);
  if (hit && hit.expiresAt > Date.now()) return { status: 'ok', slug: hit.slug };
  const running = inflight.get(h);
  if (running) return running;
  if (inflight.size >= MAX_INFLIGHT) return hit?.slug ? { status: 'ok', slug: hit.slug } : { status: 'unavailable' };
  const lookup = fetchSlug(h, hit).finally(() => inflight.delete(h));
  inflight.set(h, lookup);
  return lookup;
}

async function fetchSlug(h: string, stale: Entry | undefined): Promise<Lookup> {
  const fallback: Lookup = stale?.slug ? { status: 'ok', slug: stale.slug } : { status: 'unavailable' };
  let slug: string | null;
  try {
    const res = await fetch(`${API_INTERNAL_URL}/api/public/centers/current`, {
      headers: { 'X-Forwarded-Host': h, Accept: 'application/json' },
      cache: 'no-store',
      signal: AbortSignal.timeout(3_000),
    });
    if (res.status === 404) slug = null;
    else if (res.ok) slug = ((await res.json()) as { slug?: string }).slug ?? null;
    else return fallback;
  } catch {
    return fallback;
  }
  cache.delete(h);
  if (cache.size >= MAX_ENTRIES) {
    const oldest = cache.keys().next().value;
    if (oldest !== undefined) cache.delete(oldest);
  }
  cache.set(h, { slug, expiresAt: Date.now() + (slug ? TTL_MS : NEGATIVE_TTL_MS) });
  return { status: 'ok', slug };
}

/** Slug của trung tâm có tên miền riêng đã xác minh là `host` (không cổng); null nếu không có hay chưa hỏi được (route manifest: lượt sau thử lại). */
export async function slugOfCustomHost(host: string): Promise<string | null> {
  const result = await lookupCustomHost(host);
  return result.status === 'ok' ? result.slug : null;
}
