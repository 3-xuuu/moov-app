import { api } from '@/shared/api/http';

/**
 * Web push phía trình duyệt (U18). KHÔNG BAO GIỜ tự hiện hộp xin quyền: `enable` chỉ chạy khi em bấm nút. Service worker (`/sw.js`) xử lý sự kiện `push` và
 * `notificationclick`; đăng ký gửi lên api (`PUT /api/student/push/subscription`), api mã hoá endpoint và khoá khi lưu.
 */
export type PushConfig = { enabled: boolean; publicKey: string | null };

/** iPhone/iPad (kể cả iPadOS giả Mac). iOS chỉ cho web push ở app đã cài ra màn hình chính, từ iOS 16.4. */
export function isIos(): boolean {
  if (typeof navigator === 'undefined') return false;
  return /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
}

export function isStandalone(): boolean {
  if (typeof window === 'undefined') return false;
  return window.matchMedia('(display-mode: standalone)').matches || (navigator as Navigator & { standalone?: boolean }).standalone === true;
}

export function pushSupported(): boolean {
  return typeof window !== 'undefined' && 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
}

export const fetchPushConfig = () => api.get<PushConfig>('/api/student/push');

/** Endpoint này đang đăng ký cho CHÍNH em đang đăng nhập? (POST: endpoint là bí mật, không để trong URL.) */
export const ownsSubscription = (endpoint: string) => api.post<{ subscribed: boolean }>('/api/student/push/status', { endpoint }).then((status) => status.subscribed);

async function registration(): Promise<ServiceWorkerRegistration | null> {
  return (await navigator.serviceWorker.getRegistration()) ?? null;
}

/** Đăng ký đang có của trình duyệt này (nếu có). */
export async function currentSubscription(): Promise<PushSubscription | null> {
  const reg = await registration();
  return reg ? reg.pushManager.getSubscription() : null;
}

/** Đăng ký của trình duyệt có dùng đúng khoá VAPID hiện tại không (đổi khoá thì đăng ký cũ vô dụng). */
export function sameKey(sub: PushSubscription, publicKey: string): boolean {
  if (!sub.options.applicationServerKey) return false;
  const existing = new Uint8Array(sub.options.applicationServerKey);
  const wanted = keyBytes(publicKey);
  return existing.length === wanted.length && existing.every((byte, i) => byte === wanted[i]);
}

/** applicationServerKey cần mảng byte, api trả base64url. */
function keyBytes(base64Url: string): Uint8Array<ArrayBuffer> {
  const padded = base64Url.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(base64Url.length / 4) * 4, '=');
  const raw = atob(padded);
  const bytes = new Uint8Array(new ArrayBuffer(raw.length));
  for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
  return bytes;
}

export type EnableResult = 'on' | 'denied' | 'failed';

/** Xin quyền (chỉ khi em bấm), đăng ký với dịch vụ đẩy rồi gửi đăng ký lên api. */
export async function enablePush(publicKey: string): Promise<EnableResult> {
  try {
    const permission = await Notification.requestPermission();
    if (permission !== 'granted') return 'denied';
    const reg = await navigator.serviceWorker.ready;
    let sub = await reg.pushManager.getSubscription();
    // Đăng ký cũ gắn với khoá VAPID khác (đổi khoá) thì không dùng được: bỏ rồi đăng ký lại.
    if (sub && !sameKey(sub, publicKey)) {
      await sub.unsubscribe();
      sub = null;
    }
    sub ??= await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(publicKey) });
    const json = sub.toJSON();
    if (!json.endpoint || !json.keys?.p256dh || !json.keys.auth) return 'failed';
    await api.put<void>('/api/student/push/subscription', { endpoint: json.endpoint, keys: { p256dh: json.keys.p256dh, auth: json.keys.auth } });
    return 'on';
  } catch {
    return 'failed';
  }
}

/** Tắt: báo api xoá đăng ký rồi huỷ đăng ký ở trình duyệt. Lỗi mạng thì vẫn huỷ ở trình duyệt (api xoá khi dịch vụ đẩy trả 410). */
export async function disablePush(): Promise<void> {
  const sub = await currentSubscription();
  if (!sub) return;
  try {
    await api.del<void>('/api/student/push/subscription', { endpoint: sub.endpoint });
  } catch {
    // api không tới được: đăng ký ở máy vẫn huỷ bên dưới.
  }
  await sub.unsubscribe().catch(() => false);
}
