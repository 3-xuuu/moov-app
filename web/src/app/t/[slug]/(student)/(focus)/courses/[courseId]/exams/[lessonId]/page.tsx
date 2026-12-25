import { ExamEntry } from '@/features/student/ui/exam/ExamEntry';

type Props = { params: Promise<{ courseId: string; lessonId: string }>; searchParams: Promise<{ result?: string | string[] }> };

/**
 * <slug>.app.moovpark.com/courses/<id>/exams/<bài thi>: phòng thi (Figma V1-15 tới V1-17). `?result=` mở kết quả một lần đã nộp. Dữ liệu lấy ở trình duyệt.
 */
export default async function ExamPage({ params, searchParams }: Props) {
  const [{ courseId, lessonId }, { result }] = await Promise.all([params, searchParams]);
  // Id đi thẳng vào đường dẫn API: chỉ nhận `last` hay UUID.
  const wanted = typeof result === 'string' && /^(last|[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12})$/i.test(result) ? result : null;
  return <ExamEntry courseId={courseId} lessonId={lessonId} result={wanted} />;
}
