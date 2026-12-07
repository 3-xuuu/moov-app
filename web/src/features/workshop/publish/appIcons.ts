/**
 * Icon dựng sẵn cho app của em (E1, E2): em chọn một trong mười, KHÔNG tải ảnh lên (ảnh học sinh gửi lên là rủi ro với dữ liệu trẻ em).
 * Danh sách khớp `AppIcons.KEYS` ở api (đổi một bên thì đổi cả hai). PNG ở `public/app-icons/<key>-<cỡ>.png`, nền kín nên cùng
 * một file dùng cho icon thường, maskable và apple-touch-icon; `color` là màu nền, dùng làm `theme_color` của manifest.
 */
export const APP_ICONS = [
  { key: 'rocket', color: '#4f46e5' },
  { key: 'star', color: '#2563eb' },
  { key: 'heart', color: '#fda4af' },
  { key: 'robot', color: '#0891b2' },
  { key: 'cat', color: '#ea580c' },
  { key: 'dog', color: '#92400e' },
  { key: 'game', color: '#7c3aed' },
  { key: 'music', color: '#fcd34d' },
  { key: 'book', color: '#16a34a' },
  { key: 'rainbow', color: '#0ea5e9' },
] as const;

export type AppIconKey = (typeof APP_ICONS)[number]['key'];

export const DEFAULT_APP_ICON: AppIconKey = 'rocket';

/** Icon lạ (api cũ, dữ liệu hỏng) rơi về icon mặc định: đường dẫn ảnh không bao giờ do chuỗi người dùng quyết định. */
export function appIcon(key: string | null | undefined) {
  return APP_ICONS.find((icon) => icon.key === key) ?? APP_ICONS[0];
}

export function appIconUrl(key: string | null | undefined, size: 180 | 192 | 512 = 192): string {
  return `/app-icons/${appIcon(key).key}-${size}.png`;
}

/** Token app: 32 ký tự hex (`AppTokens` ở api). Kiểm ở mọi chỗ web đọc token từ đường dẫn, trước khi đưa vào URL gọi api. */
export const APP_TOKEN = /^[0-9a-f]{32}$/;
