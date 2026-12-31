import { notFound } from 'next/navigation';
import { isLocale } from '@/i18n/config';
import { TranslationScreen } from '@/features/center-admin/ui/studio/TranslationScreen';

type Props = { params: Promise<{ courseId: string; lang: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/languages/<mã tiếng>: sửa chữ của khoá ở một ngôn ngữ thêm (V83; `?activity=` là bài đang dịch). */
export default async function TranslationPage({ params }: Props) {
  const { courseId, lang } = await params;
  if (!isLocale(lang)) notFound();
  return <TranslationScreen courseId={courseId} lang={lang} />;
}
