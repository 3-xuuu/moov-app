'use client';

import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentMe } from '../useStudentMe';
import type { PracticeType } from './practiceTypes';

export type PracticeList = components['schemas']['Practice'];
export type PracticeItem = components['schemas']['PracticeItem'];

export { PRACTICE_TYPES, practiceTypeOf, type PracticeType } from './practiceTypes';

/**
 * Bài luyện (`GET /api/student/practice?type=`): các bài có bài tập loại đó trong khoá còn hạn. Chỉ liệt kê; làm bài là ở bài học hay phòng thi như mọi bài. Chỉ cần đăng nhập, không qua cổng "máy
 * đang học".
 */
export function usePractice(type: PracticeType) {
  const me = useStudentMe();
  return useQuery({ queryKey: ['student', 'practice', type, me.data?.student?.id], queryFn: () => api.get<PracticeList>('/api/student/practice', { type }), enabled: !!me.data });
}

/** Nơi mở một bài luyện: bài học thường vào trình phát bài học, đề thi vào phòng thi (có đồng hồ và phần Viết). */
export function practiceHref(item: Pick<PracticeItem, 'courseId' | 'lessonId' | 'lessonKind'>, type?: PracticeType): string {
  return item.lessonKind === 'EXAM' ? `/courses/${item.courseId}/exams/${item.lessonId}` : `/courses/${item.courseId}/lessons/${item.lessonId}${type ? `?only=${type}` : ''}`;
}
