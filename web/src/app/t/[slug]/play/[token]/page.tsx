import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { SharePlayScreen } from '@/features/showcase/SharePlayScreen';

/**
 * Link chạy thử sản phẩm của con cho phụ huynh (Nhóm 11, K7b). Nằm NGOÀI `(student)` như `my-apps`: không service worker, không dữ liệu của em, chạy được khi chưa đăng nhập. Không bao giờ
 * để công cụ tìm kiếm lập chỉ mục và không gửi Referer đi (token nằm trong địa chỉ). Dữ liệu lấy ở trình duyệt (`SharePlayScreen`), mọi lỗi là cùng một lời "link không còn dùng được".
 */
export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('sharePlay');
  return { title: t('title'), robots: { index: false, follow: false }, referrer: 'no-referrer' };
}

export default async function SharePlayPage({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  return <SharePlayScreen token={token} />;
}
