'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useStudentMe } from '../useStudentMe';
import { BTN_ORANGE, CARD, FOCUS } from './styles';

type ExamItem = components['schemas']['ExamListItem'];
export const EXAMS_KEY = ['student', 'exams'] as const;
const TRACKS = ['CAMBRIDGE', 'IELTS_TOEIC'] as const;
type Track = (typeof TRACKS)[number];

/**
 * Phòng thi (Figma V1-15, U16): đề của mọi khoá còn hạn của em ở trung tâm này, chia hai nhóm theo thang điểm của đề: Cambridge (điểm thô) và IELTS·TOEIC (có band hay
 * điểm thang). Mỗi đề có lần thi gần nhất (đang làm dở, điểm, hay "chờ chấm Writing"). Mở một đề là vào phòng thi của nó (`/courses/<khoá>/exams/<bài>`), nơi có nút
 * bắt đầu: bắt đầu là lúc giờ chạy nên danh sách này không bao giờ tự bắt đầu thi.
 */
export function ExamsScreen() {
  const t = useTranslations('student.exams');
  const errorText = useErrorMessage();
  const me = useStudentMe();
  const exams = useQuery({ queryKey: EXAMS_KEY, queryFn: () => api.get<ExamItem[]>('/api/student/exams'), enabled: !!me.data, staleTime: 0 });
  const [picked, setPicked] = useState<Track | null>(null);
  const [pickedCourse, setPickedCourse] = useState<string | null>(null);

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <div className={`mx-auto mt-6 max-w-xl p-6 text-center ${CARD}`}>
        <p className="text-base text-site-text-2">{t('signedOut')}</p>
        <Link href="/" className={`${BTN_ORANGE} mt-4`}>
          {t('signIn')}
        </Link>
      </div>
    );
  }
  if (exams.isPending) return <div aria-busy="true" className="h-40 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />;
  if (exams.isError) return <Notice tone="error">{errorText(exams.error)}</Notice>;

  const all = exams.data;
  const byTrack = (track: Track) => all.filter((exam) => exam.track === track);
  // Mở đúng nhóm có đề: có đề IELTS·TOEIC mà không có Cambridge thì mở thẳng nhóm đó.
  const track: Track = picked ?? (byTrack('CAMBRIDGE').length === 0 && byTrack('IELTS_TOEIC').length > 0 ? 'IELTS_TOEIC' : 'CAMBRIDGE');
  const inTrack = byTrack(track);
  // Lọc theo khoá: mỗi khoá có đề trong nhóm này là một lựa chọn (chỉ hiện khi có từ hai khoá trở lên). Khoá đã chọn mà nhóm mới không có đề thì quay về "Tất cả".
  const courses: [string, string][] = [...new Map(inTrack.flatMap((exam): [string, string][] => (exam.courseId ? [[exam.courseId, exam.courseTitle ?? '']] : []))).entries()];
  const course = courses.some(([id]) => id === pickedCourse) ? pickedCourse : null;
  const shown = course ? inTrack.filter((exam) => exam.courseId === course) : inTrack;

  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-5">
      <h1 className="font-display text-2xl font-bold text-site-ink lg:text-[28px]">{t('title')}</h1>
      <div role="tablist" aria-label={t('title')} className="flex gap-2">
        {TRACKS.map((item) => (
          <button
            key={item}
            id={`exams-tab-${item}`}
            type="button"
            role="tab"
            aria-selected={track === item}
            aria-controls="exams-panel"
            onClick={() => setPicked(item)}
            className={`h-11 touch-manipulation rounded-xl border-2 px-4 font-display text-[15px] font-bold ${FOCUS} ${track === item ? 'border-site-navy bg-site-navy text-white' : 'border-site-lift bg-white text-site-ink'}`}
          >
            {t(`track.${item}`)} <span className="num font-semibold opacity-80">({byTrack(item).length})</span>
          </button>
        ))}
      </div>
      {courses.length > 1 ? (
        <div role="group" aria-label={t('filterByCourse')} className="flex flex-wrap items-center gap-2">
          {([[null, t('allCourses')], ...courses] as [string | null, string][]).map(([id, title]) => (
            <button
              key={id ?? 'all'}
              type="button"
              aria-pressed={course === id}
              onClick={() => setPickedCourse(id)}
              className={`min-h-10 touch-manipulation rounded-full border-2 px-4 py-1.5 text-left font-display text-sm font-bold ${FOCUS} ${course === id ? 'border-site-navy bg-site-navy text-white' : 'border-site-lift bg-white text-site-ink'}`}
            >
              {title}
              <span className="num ml-1.5 font-semibold opacity-80">({id === null ? inTrack.length : inTrack.filter((exam) => exam.courseId === id).length})</span>
            </button>
          ))}
        </div>
      ) : null}
      <div id="exams-panel" role="tabpanel" aria-labelledby={`exams-tab-${track}`} className="flex flex-col gap-4">
        {shown.length === 0 ? (
          <div className={`flex flex-col items-center gap-3 p-8 text-center ${CARD}`}>
            <img src="/site/mascot-empty.webp" alt="" width={140} height={140} className="size-32" />
            <p className="text-site-text-2">{t('empty')}</p>
          </div>
        ) : (
          <ul aria-label={t(`track.${track}`)} className="flex flex-col gap-4">
            {shown.map((exam) => (
              <ExamCard key={exam.lessonId} exam={exam} />
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}

function ExamCard({ exam }: { exam: ExamItem }) {
  const t = useTranslations('student.exams');
  const format = useFormatter();
  const last = exam.last;
  const sections = exam.sections ?? [];
  const inProgress = last?.status === 'IN_PROGRESS';
  const overall = last?.overall;
  const rules = exam.rules;
  const locked = !inProgress && rules?.lockedCode != null;
  return (
    <li className={`flex flex-col gap-3 p-5 ${CARD}`}>
      <div>
        <p className="font-display text-sm font-semibold text-site-muted">{exam.courseTitle}</p>
        <h2 className="font-display text-xl font-bold text-site-ink">{exam.title}</h2>
      </div>
      <ul className="flex flex-wrap gap-2 font-display text-sm font-semibold text-site-text-2">
        <li className="rounded-lg bg-site-paper-2 px-2.5 py-1">{t('minutes', { n: exam.timeLimitMinutes ?? 0 })}</li>
        {sections.map((section) => (
          <li key={section.name} className="rounded-lg bg-site-paper-2 px-2.5 py-1">
            {section.name}
            {section.minutes ? <span className="num"> · {t('minutesShort', { n: section.minutes })}</span> : null}
          </li>
        ))}
      </ul>
      {rules ? (
        <ul className="flex flex-wrap gap-2 font-display text-sm font-semibold text-site-text-2">
          {rules.role ? <li className="rounded-lg bg-site-navy px-2.5 py-1 text-white">{t(`role.${rules.role as 'CHECKPOINT' | 'MOCK' | 'CERT'}`)}</li> : null}
          {rules.passMode === 'CORRECT_COUNT' && rules.passCount != null ? (
            <li className="rounded-lg bg-site-paper-2 px-2.5 py-1">{t('passCount', { n: rules.passCount })}</li>
          ) : rules.passScore != null ? (
            <li className="rounded-lg bg-site-paper-2 px-2.5 py-1">{t('passScore', { n: rules.passScore })}</li>
          ) : null}
          {rules.drawAll != null ? <li className="num rounded-lg bg-site-paper-2 px-2.5 py-1">{t('drawn', { n: rules.drawAll })}</li> : null}
          {rules.maxAttempts != null ? <li className="num rounded-lg bg-site-paper-2 px-2.5 py-1">{t('attemptsOf', { used: rules.attemptsUsed ?? 0, max: rules.maxAttempts })}</li> : null}
          {rules.passMode === 'CORRECT_COUNT' ? (
            rules.bestCorrect != null ? <li className="num rounded-lg bg-site-paper-2 px-2.5 py-1">{t('bestCorrect', { n: rules.bestCorrect })}</li> : null
          ) : rules.bestPercent != null ? (
            <li className="num rounded-lg bg-site-paper-2 px-2.5 py-1">{t('best', { n: Math.round(rules.bestPercent) })}</li>
          ) : null}
          {rules.passed === true ? <li className="rounded-lg bg-site-cyan-soft px-2.5 py-1 text-site-ink">{t('passed')}</li> : null}
        </ul>
      ) : null}
      {last ? (
        <p className="text-[15px] text-site-text-2">
          {inProgress
            ? t('inProgress')
            : [
                last.submittedAt ? t('lastAt', { date: format.dateTime(new Date(last.submittedAt), { dateStyle: 'medium' }) }) : null,
                overall !== undefined && overall !== null ? t(exam.scoreScale === 'IELTS_BAND' ? 'band' : 'scaled', { score: overall }) : last.pendingWriting ? t('pendingWriting') : t('points', { earned: last.pointsEarned ?? 0, total: last.pointsPossible ?? 0 }),
              ]
                .filter(Boolean)
                .join(' · ')}
        </p>
      ) : (
        <p className="text-[15px] text-site-muted">{t('neverTaken')}</p>
      )}
      {locked ? (
        // Khoá chỉ là gợi ý: server vẫn kiểm ở lúc bắt đầu (EXAM_LOCKED, EXAM_WAIT, EXAM_ATTEMPTS_EXHAUSTED).
        <p role="status" className="rounded-xl bg-site-paper-2 p-3 text-[15px] text-site-text-2">{rules?.lockedReason}</p>
      ) : (
        <Link href={`/courses/${exam.courseId}/exams/${exam.lessonId}`} className={`${BTN_ORANGE} w-full sm:w-auto`}>
          {inProgress ? t('resume') : last ? t('retake') : t('open')}
        </Link>
      )}
    </li>
  );
}
