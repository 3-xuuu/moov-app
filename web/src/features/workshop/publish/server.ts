import { apiFetch } from '@/shared/api/apiFetch';

const API_INTERNAL_URL = process.env.API_INTERNAL_URL ?? 'http://localhost:8080';

export type AppMeta = { name: string; icon: string };

/**
 * Tên và icon của app, cho manifest và thẻ meta của trang `/my-apps/<token>`. Endpoint công khai chỉ trả hai trường này và không đòi
 * đăng nhập (manifest không gửi cookie). `host` là host người dùng mở (api quyết định nó có phải của trung tâm không), 404 nếu app không có
 * hay không thuộc host này (`clientIp`: IP người xem, để api giới hạn tần suất theo người chứ không theo server của web: không thì cả lớp học dùng chung một hạn mức); lỗi khác (kể cả 429) ném ra để người gọi chọn cách xử lý. Không cache: em gỡ app hay đổi tên là thấy ngay.
 */
export async function getAppMeta(host: string, token: string, clientIp: string | null): Promise<AppMeta | null> {
  const res = await apiFetch(`${API_INTERNAL_URL}/api/public/apps/${token}/meta`, {
    headers: { 'X-Forwarded-Host': host, Accept: 'application/json', ...(clientIp ? { 'X-Client-IP': clientIp } : {}) },
    cache: 'no-store',
    signal: AbortSignal.timeout(5_000),
  });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`/api/public/apps/{token}/meta trả ${res.status}`);
  const body = (await res.json()) as Partial<AppMeta>;
  return typeof body.name === 'string' ? { name: body.name, icon: typeof body.icon === 'string' ? body.icon : '' } : null;
}
