'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { LoadError } from '@/shared/ui/LoadError';
import { useStudentMe } from '../useStudentMe';
import { ChevronDownIcon } from './icons';
import { BTN_ORANGE, CARD, FOCUS } from './styles';

type ExamItem = components['schemas']['ExamListItem'];
export const EXAMS_KEY = ['student', 'exams'] as const;

const KINDS = ['CHECKPOINT', 'MOCK', 'CERT'] as const;
type Kind = (typeof KINDS)[number];
/** Đề không đặt vai trò (đề luyện, đề IELTS...) nằm chung nhóm Thi thử. */
const kindOf = (exam: ExamItem): Kind => KINDS.find((kind) => kind === exam.rules?.role) ?? 'MOCK';
/** Quá số này thì phần "đang làm dở" lại thành một danh sách dài; đề còn lại vẫn có nút Làm tiếp trong nhóm của nó. */
const MAX_RESUME = 3;
/** Nút của từng dòng: nhẹ hơn nút cam, để nút cam chỉ còn ở đề đang làm dở. */
const BTN_ROW = `inline-flex h-12 shrink-0 touch-manipulation items-center justify-center rounded-2xl bg-site-lift px-5 font-display text-base font-bold whitespace-nowrap text-site-ink ${FOCUS}`;

/**
 * Phòng thi: đề của mọi khoá còn hạn của em ở trung tâm này. Đề đang làm dở ở trên cùng, dưới là ba nhóm (thử thách chặng, thi thử, thi chứng chỉ), trong nhóm gom theo khoá. Nhóm đang xem nằm ở {@code ?type=} để
 * em làm đề xong bấm quay lại vẫn đúng chỗ. Mở một đề là vào phòng thi của nó (`/courses/<khoá>/exams/<bài>`), nơi có nút bắt đầu: bắt đầu là lúc giờ chạy nên danh sách này không bao giờ tự bắt đầu thi.
 */
export function ExamsScreen() {
  const t = useTranslations('student.exams');
  const me = useStudentMe();
  const exams = useQuery({ queryKey: EXAMS_KEY, queryFn: () => api.get<ExamItem[]>('/api/student/exams'), enabled: !!me.data, staleTime: 0 });
  const picked = useSearchParams().get('type');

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
  if (exams.isError) return <LoadError error={exams.error} onRetry={() => exams.refetch()} />;

  const all = exams.data;
  const resume = all.filter((exam) => exam.last?.status === 'IN_PROGRESS').slice(0, MAX_RESUME);
  const rest = all.filter((exam) => !resume.includes(exam));
  const kinds = KINDS.filter((kind) => rest.some((exam) => kindOf(exam) === kind));
  const kind = kinds.find((k) => k === picked) ?? kinds[0];
  const courses = new Map<string, ExamItem[]>();
  for (const exam of rest) {
    if (kindOf(exam) === kind) courses.set(exam.courseId ?? '', [...(courses.get(exam.courseId ?? '') ?? []), exam]);
  }

  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-5">
      <h1 className="font-display text-2xl font-bold text-site-ink lg:text-[28px]">{t('title')}</h1>
      {all.length === 0 ? (
        <div className={`flex flex-col items-center gap-3 p-8 text-center ${CARD}`}>
          <img src="/site/mascot-empty.webp" alt="" width={140} height={140} className="size-32" />
          <p className="text-site-text-2">{t('empty')}</p>
        </div>
      ) : null}
      {resume.length > 0 ? (
        <section aria-labelledby="exams-resume" className={`px-4 pt-4 pb-1 sm:px-5 ${CARD}`}>
          <h2 id="exams-resume" className="font-display text-lg font-bold text-site-ink">{t('resumeTitle')}</h2>
          <ul className="divide-y-2 divide-site-lift">
            {resume.map((exam) => <ExamRow key={exam.lessonId} exam={exam} showCourse />)}
          </ul>
        </section>
      ) : null}
      {kinds.length > 1 ? (
        <div role="group" aria-label={t('filterByType')} className={`grid auto-cols-fr grid-flow-col gap-1.5 p-1.5 ${CARD}`}>
          {kinds.map((k) => (
            <button
              key={k}
              type="button"
              aria-pressed={k === kind}
              onClick={() => window.history.replaceState(null, '', `?type=${k}`)}
              className={`min-h-14 touch-manipulation rounded-xl px-2 py-1.5 font-display text-[15px] leading-tight font-bold sm:text-base ${FOCUS} ${k === kind ? 'bg-site-navy text-white' : 'text-site-ink hover:bg-site-paper-2'}`}
            >
              {t(`role.${k}`)} <span className="num font-semibold">({rest.filter((exam) => kindOf(exam) === k).length})</span>
            </button>
          ))}
        </div>
      ) : null}
      {kind ? (
        <div className="flex flex-col gap-3">
          <p className="w-fit rounded-xl bg-white px-3 py-1.5 text-base text-site-text-2">{t(`roleHint.${kind}`)}</p>
          {[...courses].map(([courseId, items], index) => {
            const passed = items.filter((exam) => exam.rules?.passed === true).length;
            return (
              // Một, hai khoá thì mở sẵn hết; nhiều khoá thì chỉ mở khoá đầu để em thấy đủ tên các khoá.
              <details key={`${kind}-${courseId}`} open={courses.size <= 2 || index === 0} className={`group ${CARD}`}>
                <summary className={`flex min-h-14 cursor-pointer touch-manipulation list-none items-center gap-3 rounded-[calc(18px*var(--tenant-radius-scale,1))] px-4 py-3 sm:px-5 [&::-webkit-details-marker]:hidden ${FOCUS}`}>
                  <h2 className="min-w-0 flex-1 font-display text-lg leading-snug font-bold text-site-ink">{items[0]?.courseTitle}</h2>
                  <span className="num flex-none text-right font-display text-sm font-semibold text-site-text-2">
                    {passed > 0 ? t('passedCount', { passed, total: items.length }) : t('examCount', { n: items.length })}
                  </span>
                  <ChevronDownIcon className="size-5 flex-none text-site-text-2 transition-transform group-open:rotate-180 motion-reduce:transition-none" />
                </summary>
                <ul aria-label={items[0]?.courseTitle} className="mx-4 divide-y-2 divide-site-lift border-t-2 border-site-lift sm:mx-5">
                  {items.map((exam) => <ExamRow key={exam.lessonId} exam={exam} />)}
                </ul>
              </details>
            );
          })}
        </div>
      ) : null}
    </div>
  );
}

function ExamRow({ exam, showCourse = false }: { exam: ExamItem; showCourse?: boolean }) {
  const t = useTranslations('student.exams');
  const format = useFormatter();
  const last = exam.last;
  const inProgress = last?.status === 'IN_PROGRESS';
  const overall = last?.overall;
  const rules = exam.rules;
  const locked = !inProgress && rules?.lockedCode != null;
  const facts = [
    t('minutes', { n: exam.timeLimitMinutes ?? 0 }),
    ...(exam.sections ?? []).map((section) => (section.minutes ? `${section.name} ${t('minutesShort', { n: section.minutes })}` : section.name)),
    rules?.passMode === 'CORRECT_COUNT' && rules.passCount != null ? t('passCount', { n: rules.passCount }) : rules?.passScore != null ? t('passScore', { n: rules.passScore }) : null,
    rules?.drawAll != null ? t('drawn', { n: rules.drawAll }) : null,
    rules?.maxAttempts != null ? t('attemptsOf', { used: rules.attemptsUsed ?? 0, max: rules.maxAttempts }) : null,
  ];
  const score =
    last && !inProgress
      ? overall != null
        ? last.overallMax != null
          ? t('raw', { score: overall, max: last.overallMax })
          : t(exam.scoreScale === 'IELTS_BAND' ? 'band' : 'scaled', { score: overall })
        : last.pendingWriting
          ? t('pendingWriting')
          : t('points', { earned: last.pointsEarned ?? 0, total: last.pointsPossible ?? 0 })
      : null;
  const best = rules?.passMode === 'CORRECT_COUNT' ? (rules.bestCorrect != null ? t('bestCorrect', { n: rules.bestCorrect }) : null) : rules?.bestPercent != null ? t('best', { n: Math.round(rules.bestPercent) }) : null;
  const result = inProgress ? [t('inProgress'), best] : last ? [last.submittedAt ? t('lastAt', { date: format.dateTime(new Date(last.submittedAt), { dateStyle: 'medium' }) }) : null, score, best] : [t('neverTaken')];
  const action = inProgress ? t('resume') : last ? t('retake') : t('open');
  return (
    <li className="flex flex-col gap-3 py-4 sm:flex-row sm:items-center sm:justify-between sm:gap-6">
      <div className="min-w-0">
        {showCourse ? <p className="text-sm text-site-text-2">{exam.courseTitle}</p> : null}
        <h3 className="flex flex-wrap items-center gap-x-2 gap-y-1 font-display text-base leading-snug font-bold text-site-ink">
          <span>{exam.title}</span>
          {rules?.passed === true ? <span className="rounded-lg bg-site-cyan-soft px-2 py-0.5 text-sm font-semibold">{t('passed')}</span> : null}
        </h3>
        <p className="mt-0.5 text-[15px] text-site-text-2">{facts.filter(Boolean).join(' · ')}</p>
        <p className="text-[15px] text-site-text-2">{result.filter(Boolean).join(' · ')}</p>
        {/* Khoá chỉ là gợi ý: server vẫn kiểm ở lúc bắt đầu (EXAM_LOCKED, EXAM_WAIT, EXAM_ATTEMPTS_EXHAUSTED). */}
        {locked ? <p role="status" className="mt-2 rounded-xl bg-site-paper-2 px-3 py-2 text-[15px] text-site-text-2">{rules?.lockedReason}</p> : null}
      </div>
      {locked ? null : (
        <Link href={`/courses/${exam.courseId}/exams/${exam.lessonId}`} aria-label={`${action}: ${exam.title}`} className={inProgress ? `${BTN_ORANGE} sm:w-36` : `${BTN_ROW} sm:w-36`}>
          {action}
        </Link>
      )}
    </li>
  );
}
