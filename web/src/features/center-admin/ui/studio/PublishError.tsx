'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { ApiError } from '@/shared/api/http';
import { isRecord } from '@/features/activities/types';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { findLesson, type CourseTree } from './courseTree';
import { listeningAudioHref } from './ListeningAudioDialog';

/** Bài còn thiếu mà api kèm theo lỗi xuất bản (`PRACTICE_INCOMPLETE`, `TALK_INCOMPLETE`, `LISTENING_AUDIO_MISSING`: `details.lessons`). */
function incompleteLessons(error: unknown): { lessonId: string; title: string; questions: number }[] {
  if (!(error instanceof ApiError) || !Array.isArray(error.details.lessons)) return [];
  return error.details.lessons.flatMap((entry: unknown) =>
    isRecord(entry) && typeof entry.lessonId === 'string' && typeof entry.title === 'string' && typeof entry.questions === 'number'
      ? [{ lessonId: entry.lessonId, title: entry.title, questions: entry.questions }]
      : [],
  );
}

/** Lỗi ghi và xuất bản của khoá, chung cho Studio, màn soạn đề và trình soạn bài học: lỗi "còn đề chưa soạn" kèm lối tới từng bài thiếu. */
export function PublishError({ error, courseId, tree }: { error: unknown; courseId: string; tree: CourseTree | undefined }) {
  const t = useTranslations('centerAdmin.practice.gaps');
  const errorText = useErrorMessage();
  const lessons = incompleteLessons(error);
  // Bài nghe thiếu âm thanh: `questions` là số file còn thiếu, không phải số câu.
  const linkKey = error instanceof ApiError && error.code === 'LISTENING_AUDIO_MISSING' ? 'listeningLink' : 'lessonLink';
  return (
    <ErrorNotice error={error} message={<p>{errorText(error)}</p>}>
      {lessons.length > 0 ? (
        <ul className="mt-1">
          {lessons.map((lesson) => (
            <li key={lesson.lessonId}>
              <Link
                href={`/admin/courses/${courseId}/${findLesson(tree, lesson.lessonId)?.lesson.kind === 'EXAM' ? 'exams' : 'lessons'}/${lesson.lessonId}`}
                className="inline-flex min-h-11 items-center font-semibold underline underline-offset-2"
              >
                {t(linkKey, { title: lesson.title, count: lesson.questions })}
              </Link>
            </li>
          ))}
        </ul>
      ) : null}
      {linkKey === 'listeningLink' ? (
        <Link href={listeningAudioHref(courseId)} className="inline-flex min-h-11 items-center font-semibold underline underline-offset-2">
          {t('listeningAll')}
        </Link>
      ) : null}
    </ErrorNotice>
  );
}
