import { Suspense } from 'react';
import { LessonScreen } from '@/features/student/ui/LessonScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }> };

/** <slug>.app.moovpark.com/courses/<id>/lessons/<id>: làm bài. JSON bài học lấy ở trình duyệt, SSR chỉ dựng vỏ (AGENTS.md, mục Hiệu năng). */
export default async function LessonPage({ params }: Props) {
  const { courseId, lessonId } = await params;
  // Suspense vì màn đọc `?activity=` (useSearchParams).
  return (
    <Suspense>
      <LessonScreen courseId={courseId} lessonId={lessonId} />
    </Suspense>
  );
}
