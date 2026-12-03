import { notFound } from 'next/navigation';
import { TranslationScreen } from '@/features/center-admin/ui/studio/TranslationScreen';

type Props = { params: Promise<{ courseId: string; lang: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/languages/<vi|en>: sửa chữ của khoá ở một ngôn ngữ thêm (V83; `?activity=` là bài đang dịch). */
export default async function TranslationPage({ params }: Props) {
  const { courseId, lang } = await params;
  if (lang !== 'vi' && lang !== 'en') notFound();
  return <TranslationScreen courseId={courseId} lang={lang} />;
}
