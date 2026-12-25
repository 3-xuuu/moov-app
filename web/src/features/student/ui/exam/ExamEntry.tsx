'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { EXAMS_KEY } from '../hub/ExamsScreen';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { ExamScreen } from './ExamScreen';
import type { ExamState } from './model';

/**
 * Cửa vào phòng thi. Thường là sảnh của đề; `?result=<id lần thi>` (chuông chấm bài) hay `?result=last` (trang chọn đề) mở thẳng kết quả của lần đã nộp. Lần thi còn đang làm thì vẫn vào sảnh để bấm
 * "Làm tiếp".
 */
export function ExamEntry({ courseId, lessonId, result }: { courseId: string; lessonId: string; result: string | null }) {
  return result ? <Reopened courseId={courseId} lessonId={lessonId} result={result} /> : <ExamScreen courseId={courseId} lessonId={lessonId} />;
}

function Reopened({ courseId, lessonId, result }: { courseId: string; lessonId: string; result: string }) {
  const t = useTranslations('student.writingRoom.result');
  const me = useStudentMe();
  // Đọc xong một lần rồi thì phòng thi tự lo: danh sách đề đổi sau khi em thi lại không được tháo màn đang hiện.
  const [opened, setOpened] = useState<{ result: ExamState | null } | null>(null);
  const reading = !opened && !!me.data;
  const exams = useQuery({
    queryKey: EXAMS_KEY,
    queryFn: () => api.get<components['schemas']['ExamListItem'][]>('/api/student/exams'),
    enabled: result === 'last' && reading,
    staleTime: 0,
  });
  // Bản còn trong cache có thể chưa thấy lần vừa nộp: chờ lượt đọc mới.
  const listed = result !== 'last' || exams.isFetchedAfterMount;
  const last = exams.data?.find((exam) => exam.lessonId === lessonId)?.last;
  const attemptId = result !== 'last' ? result : listed && last?.status === 'SUBMITTED' ? last.attemptId : undefined;
  const attempt = useQuery({
    queryKey: ['student', 'exam-attempt', attemptId],
    queryFn: () => api.get<ExamState>(`/api/student/exams/${attemptId}`),
    enabled: !!attemptId && reading,
    // Kết quả đổi khi giáo viên chấm: mỗi lần mở đều đọc lại.
    staleTime: 0,
    gcTime: 0,
  });
  const failed = exams.error ?? attempt.error;
  if (!opened && me.data && listed && !failed && (!attemptId || attempt.data)) setOpened({ result: attempt.data?.status === 'SUBMITTED' ? attempt.data : null });

  // Chưa đăng nhập: phòng thi tự hiện màn mời đăng nhập.
  if (opened || (!me.isPending && !me.data)) return <ExamScreen courseId={courseId} lessonId={lessonId} initialResult={opened?.result ?? null} />;
  if (failed) {
    return (
      <div className="mx-auto max-w-xl p-6">
        <StudentError
          error={failed}
          onResolved={() => {
            void exams.refetch();
            if (attemptId) void attempt.refetch();
          }}
        />
      </div>
    );
  }
  return (
    <p className="p-6 text-site-muted" role="status">
      {t('opening')}
    </p>
  );
}
