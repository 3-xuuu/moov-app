import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AppPreviewScreen } from '@/features/workshop/AppPreviewScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.learn.appBuilder.preview');
  return { title: t('title') };
}

/** Chạy thử app trên máy thứ hai (B28, U20): nhập mã MV-XXXX, nhận dự án qua SSE. Dữ liệu lấy ở trình duyệt. */
export default function AppPreviewPage() {
  return <AppPreviewScreen />;
}
