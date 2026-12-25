'use client';

import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useCourseTree } from './courseTree';

type Gap = components['schemas']['Gap'];
type PracticeSet = components['schemas']['PracticeSet'];

export const practiceSetKey = (courseId: string, lessonId: string) => ['admin', 'practice-set', courseId, lessonId] as const;
export const fetchPracticeSet = (courseId: string, lessonId: string) => api.get<PracticeSet>(`/api/admin/courses/${courseId}/lessons/${lessonId}/practice-set`);

/**
 * Chỗ còn chưa soạn của một bài học (đề, hình, thông tin cho sẵn). Cây khoá đổi sau mỗi lần lưu nên khoá truy vấn đi theo `dataUpdatedAt` của cây: sửa xong câu nào là nhãn của câu đó đổi.
 * `practice` là bài học đã đặt hệ thi ở trang Luyện (bài tạo từ mẫu): chỉ bài đó mới ghi nhãn "Đủ".
 */
export function usePracticeGaps(courseId: string, lessonId: string) {
  const tree = useCourseTree(courseId);
  const set = useQuery({ queryKey: practiceSetKey(courseId, lessonId), queryFn: () => fetchPracticeSet(courseId, lessonId) });
  const gaps = useQuery({
    queryKey: ['admin', 'practice-gaps', courseId, lessonId, tree.dataUpdatedAt],
    queryFn: () => api.get<Gap[]>(`/api/admin/courses/${courseId}/lessons/${lessonId}/practice-gaps`),
    placeholderData: keepPreviousData,
  });
  const byActivity = new Map<string, string[]>();
  for (const gap of gaps.data ?? []) {
    const id = gap.activityId ?? '';
    byActivity.set(id, [...(byActivity.get(id) ?? []), gap.missing ?? '']);
  }
  return { practice: set.data?.system != null, loaded: gaps.data !== undefined, byActivity };
}

/** Nhãn cạnh một câu: còn thiếu gì, hay đã đủ (bài luyện thi). Chỉ có chữ viết, bài nói và luyện đọc mới có khái niệm "đủ đề". */
export function GapPills({ courseId, lessonId, activityId, type }: { courseId: string; lessonId: string; activityId: string; type: string | undefined }) {
  const t = useTranslations('centerAdmin.practice.gaps');
  const { practice, loaded, byActivity } = usePracticeGaps(courseId, lessonId);
  const missing = byActivity.get(activityId) ?? [];
  if (missing.length > 0) {
    return (
      <span className="flex flex-wrap gap-1">
        {missing.map((code) => (
          <StatusPill key={code} tone="warning">
            {t(`missing.${code as 'PROMPT'}`)}
          </StatusPill>
        ))}
      </span>
    );
  }
  return practice && loaded && (type === 'WRITING' || type === 'TALK' || type === 'SPEAKING') ? <StatusPill tone="positive">{t('done')}</StatusPill> : null;
}

/** Đầu bài: còn mấy câu chưa soạn đủ thì chưa xuất bản được. */
export function PracticeGapsBanner({ courseId, lessonId }: { courseId: string; lessonId: string }) {
  const t = useTranslations('centerAdmin.practice.gaps');
  const { byActivity } = usePracticeGaps(courseId, lessonId);
  return byActivity.size > 0 ? <Notice tone="warning">{t('banner', { count: byActivity.size })}</Notice> : null;
}
