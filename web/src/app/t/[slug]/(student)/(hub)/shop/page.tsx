import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ShopScreen } from '@/features/student/ui/hub/ShopScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.shop');
  return { title: t('title') };
}

/** Cửa hàng vật phẩm ảo (Figma V2-04). Dữ liệu lấy ở trình duyệt. */
export default function StudentShopPage() {
  return <ShopScreen />;
}
