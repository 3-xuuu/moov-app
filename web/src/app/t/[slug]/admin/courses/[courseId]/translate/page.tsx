import { AiTranslateScreen } from '@/features/center-admin/ui/studio/ai/AiTranslateScreen';

type Props = { params: Promise<{ courseId: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/translate: dịch khoá bằng AI (V6-05; `?job=` là job đang xem). */
export default async function AiTranslatePage({ params }: Props) {
  const { courseId } = await params;
  return <AiTranslateScreen courseId={courseId} />;
}
