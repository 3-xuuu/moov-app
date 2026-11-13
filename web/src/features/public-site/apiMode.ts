import { getTranslations } from 'next-intl/server';
import { CONTACT } from './contact';

/**
 * Chế độ "chưa có backend" của trang công khai (plan mục "Web công khai", deploy tạm lên Vercel 13/11): bật bằng biến môi
 * trường `SITE_WITHOUT_API=true` khi web chạy một mình, không có api phía sau. Lúc đó trang không gọi api: ô Pass Code thành
 * hướng dẫn quét QR, danh bạ báo sắp mở, các nút Đăng ký trung tâm thành "Nhắn Zalo tư vấn", nút Studio ẩn, và `proxy.ts`
 * chuyển các trang cần api (đăng ký, đăng nhập, Moov admin) sang /contact. Dev và VM không đặt biến này.
 * Chỉ đọc ở server (Server Component, `proxy.ts`): biến không có tiền tố NEXT_PUBLIC nên client không thấy.
 */
export function siteWithoutApi(): boolean {
  return process.env.SITE_WITHOUT_API === 'true';
}

/** Nút đăng ký trung tâm: trang /register khi có api; chưa có api thì nhắn Zalo tư vấn (kèm nhãn tương ứng). */
export async function registerCta(label: string): Promise<{ href: string; label: string; external: boolean }> {
  if (!siteWithoutApi()) return { href: '/register', label, external: false };
  const t = await getTranslations('site.contact');
  return { href: CONTACT.zalo, label: t('consult'), external: true };
}
