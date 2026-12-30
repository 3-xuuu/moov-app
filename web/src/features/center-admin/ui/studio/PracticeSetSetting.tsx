'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { subjectTypes } from '@/shared/courseSubjects';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { courseKey, findLesson, useCourseTree } from './courseTree';
import { SYSTEMS } from '../exams/grading';
import { fetchPracticeSet, practiceSetKey } from './practiceGaps';

type PracticeSet = components['schemas']['PracticeSet'];
type Skill = 'WRITING' | 'SPEAKING' | 'LISTENING' | 'READING';

/** Hệ thi của trang Luyện (api `PracticeSet.SYSTEMS`): nhiều hơn hàng chờ chấm Viết một hệ, vì Starters không có bài viết để chấm. */
const PRACTICE_SYSTEMS = ['STARTERS', ...SYSTEMS] as const;

const SELECT = 'block h-11 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm';

/** Hệ thi của bài học ở trang Luyện nói, Luyện viết của học sinh (Nhóm 15): hệ, kỹ năng, và Academic hay General với đề Viết IELTS. Chọn là lưu ngay. */
export function PracticeSetSetting({ courseId, lessonId }: { courseId: string; lessonId: string }) {
  const t = useTranslations('centerAdmin.practice.set');
  const tSystem = useTranslations('centerAdmin.writingDesk.system');
  const tSkill = useTranslations('centerAdmin.practice.create.skill');
  const queryClient = useQueryClient();
  const id = useId();
  const tree = useCourseTree(courseId);
  const current = useQuery({ queryKey: practiceSetKey(courseId, lessonId), queryFn: () => fetchPracticeSet(courseId, lessonId) });
  const save = useMutation({
    mutationFn: (set: PracticeSet) => api.put<PracticeSet>(`/api/admin/courses/${courseId}/lessons/${lessonId}/practice-set`, set),
    onSuccess: (data) => {
      queryClient.setQueryData(practiceSetKey(courseId, lessonId), data);
      void queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
    },
  });
  const types = subjectTypes(tree.data?.subject);
  const activities = findLesson(tree.data, lessonId)?.lesson.activities ?? [];
  const has = (...wanted: string[]) => activities.some((activity) => wanted.includes(activity.type ?? ''));
  // Môn có viết hay nói (như trước), hoặc bài này có bài nghe hay bài đọc. Trắc nghiệm thường thì không: bài toán chữ không phải bài luyện Đọc.
  if (current.isPending || current.isError || !(types.includes('WRITING') || types.includes('TALK') || has('LISTENING', 'PASSAGE') || current.data.system)) return null;
  const { system, skill, variant } = current.data;
  const defaultSkill: Skill = has('TALK', 'SPEAKING') ? 'SPEAKING' : has('WRITING') ? 'WRITING' : has('LISTENING') ? 'LISTENING' : has('PASSAGE') ? 'READING' : 'WRITING';

  function choose(nextSystem: string, nextSkill: string, nextVariant: string | undefined) {
    const needsVariant = nextSystem === 'IELTS' && nextSkill === 'WRITING';
    save.mutate(nextSystem ? { system: nextSystem, skill: nextSkill, variant: needsVariant ? (nextVariant ?? 'ACADEMIC') : undefined } : {});
  }

  return (
    <fieldset disabled={save.isPending} className="mt-3 min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-3">
      <legend className="sr-only">{t('title')}</legend>
      <div className="flex flex-wrap items-end gap-3">
        <div className="min-w-48 flex-1 sm:max-w-64">
          <label htmlFor={`${id}-system`} className="mb-1 block text-sm font-medium">{t('title')}</label>
          <select id={`${id}-system`} value={system ?? ''} onChange={(event) => choose(event.target.value, skill ?? defaultSkill, variant)} className={SELECT}>
            <option value="">{t('none')}</option>
            {PRACTICE_SYSTEMS.map((value) => (
              <option key={value} value={value}>{tSystem(value)}</option>
            ))}
          </select>
        </div>
        {system ? (
          <div className="min-w-32">
            <label htmlFor={`${id}-skill`} className="mb-1 block text-sm font-medium">{t('skill')}</label>
            <select id={`${id}-skill`} value={skill ?? defaultSkill} onChange={(event) => choose(system, event.target.value, variant)} className={SELECT}>
              {(['WRITING', 'SPEAKING', 'LISTENING', 'READING'] as const).map((value) => (
                <option key={value} value={value}>{tSkill(value)}</option>
              ))}
            </select>
          </div>
        ) : null}
        {system === 'IELTS' && skill === 'WRITING' ? (
          <div className="min-w-40">
            <label htmlFor={`${id}-variant`} className="mb-1 block text-sm font-medium">{t('variant')}</label>
            <select id={`${id}-variant`} value={variant ?? 'ACADEMIC'} onChange={(event) => choose(system, skill, event.target.value)} className={SELECT}>
              <option value="ACADEMIC">Academic</option>
              <option value="GENERAL">General Training</option>
            </select>
          </div>
        ) : null}
      </div>
      <p className="mt-1.5 text-xs text-muted">{t('hint')}</p>
      {save.isError ? <div className="mt-2"><ErrorNotice error={save.error} /></div> : null}
    </fieldset>
  );
}
