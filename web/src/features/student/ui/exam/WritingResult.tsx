'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { isMaterial, isRecord } from '@/features/activities/types';
import { HourglassIcon } from '@/features/activities/writing/icons';
import { countWords } from '@/features/activities/writing/words';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { EXAMS_KEY } from '../hub/ExamsScreen';
import { ArrowLeftIcon, BellIcon, CheckIcon, TrophyIcon } from '../hub/icons';
import { BTN_ORANGE, CARD, FOCUS } from '../hub/styles';
import { flattenLessons, type CourseState } from '../map/model';
import { CriteriaList, ScoreBar } from './CriteriaList';
import { CriterionName } from './CriterionName';
import type { ExamResult, ExamScale, ExamState, WritingGrade } from './model';

type Task = { id: string; title: string; answered: boolean; text: string | null; minWords: number | null; grade: WritingGrade | null };

const PRACTICE = '/practice/writing';
const SECONDARY = `flex h-14 touch-manipulation items-center justify-center rounded-2xl border-2 border-site-lift bg-white px-5 font-display font-bold text-site-ink ${FOCUS}`;
/** IELTS: hai tiêu chí đầu của Task 1 và Task 2 khác mã nhưng đứng chung một dòng. */
const ROW_OF: Record<string, string> = { TASK_ACHIEVEMENT: 'TASK', TASK_RESPONSE: 'TASK' };

/** Band làm tròn tới 0,5 như `ExamScoring.roundBand` của api. */
const roundBand = (value: number) => Math.floor(value * 2 + 0.5) / 2;

/** Đề chỉ có bài viết và không đặt luật đạt: kết quả dùng màn riêng theo từng bài và từng tiêu chí. */
export function isWritingResult(result: ExamResult, verdict: ExamState['verdict'] | null): boolean {
  const questions = result.items.filter((item) => !isMaterial(item.type));
  return !verdict && questions.length > 0 && questions.every((item) => item.type === 'WRITING');
}

/**
 * Kết quả của đề chỉ có bài viết (mockup 80, khung 10 và 11): còn bài chờ giáo viên thì màn "đã nộp", chấm đủ thì điểm cả bài, điểm từng tiêu chí và nhận xét. Em chỉ thấy điểm giáo viên chấm, không
 * bao giờ thấy bản AI nháp.
 */
export function WritingResult({
  courseId,
  state,
  result,
  scale,
  grades,
  title,
  titles,
  retaking,
  onRetake,
  retakeError,
}: {
  courseId: string;
  state: ExamState;
  result: ExamResult;
  scale: ExamScale | null;
  grades: WritingGrade[];
  title: string;
  titles: Record<string, string>;
  retaking: boolean;
  onRetake: () => void;
  retakeError: ReactNode;
}) {
  const t = useTranslations('student.writingRoom.result');
  const tExam = useTranslations('student.exam');
  const format = useFormatter();
  const [showText, setShowText] = useState(false);
  // Kết quả không kèm tên bài và giờ nộp: tên lấy từ sườn khoá, giờ nộp từ danh sách đề (hai query đã có sẵn trong cache của phòng thi).
  const course = useQuery({ queryKey: ['student', 'course', courseId], queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}`) });
  const exams = useQuery({ queryKey: EXAMS_KEY, queryFn: () => api.get<components['schemas']['ExamListItem'][]>('/api/student/exams'), staleTime: 0 });
  const submittedAt = exams.data?.map((exam) => exam.last).find((last) => last?.attemptId === state.attemptId)?.submittedAt;
  const known = new Map((course.data ? flattenLessons(course.data) : []).flatMap((entry) => entry.lesson.activities ?? []).map((activity) => [activity.id ?? '', activity.title ?? '']));
  const tasks: Task[] = result.items
    .filter((item) => item.type === 'WRITING')
    .map((item, index) => {
      const answer: unknown = state.answers?.[item.id];
      return {
        id: item.id,
        title: titles[item.id] || known.get(item.id) || t('task', { n: index + 1 }),
        answered: item.answered,
        text: isRecord(answer) && typeof answer.text === 'string' ? answer.text : null,
        minWords: isRecord(answer) && typeof answer.minWords === 'number' ? answer.minWords : null,
        grade: grades.find((grade) => grade.activityId === item.id) ?? null,
      };
    });
  const waiting = tasks.some((task) => task.answered && !task.grade);
  const written = tasks.filter((task) => task.text !== null);
  const texts =
    showText && written.length > 0 ? (
      <section aria-label={t('yourWriting')} className={`flex flex-col gap-4 p-5 text-left ${CARD}`}>
        {written.map((task) => (
          <div key={task.id}>
            <h2 className="font-display font-bold text-site-ink">{task.title}</h2>
            <p className="mt-1 rounded-2xl bg-site-paper-2 p-4 leading-relaxed break-words whitespace-pre-wrap text-site-text">{task.text}</p>
          </div>
        ))}
      </section>
    ) : null;
  const toggle = (label: string) =>
    written.length > 0 ? (
      <button type="button" aria-expanded={showText} onClick={() => setShowText(!showText)} className={SECONDARY}>
        {showText ? t('hide') : label}
      </button>
    ) : null;
  const other = (
    <Link href={PRACTICE} className={BTN_ORANGE}>
      {t('other')}
    </Link>
  );

  return (
    <div className="mx-auto flex min-h-dvh w-full max-w-[1100px] flex-col gap-4 px-3.5 pt-[max(env(safe-area-inset-top),0.75rem)] pb-6 sm:px-7">
      <div className="flex items-center gap-3">
        <Link href={PRACTICE} className={`flex h-12 shrink-0 items-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-3 font-display font-bold text-site-ink sm:px-4 ${FOCUS}`}>
          <ArrowLeftIcon size={20} />
          <span className="sr-only sm:not-sr-only">{t('back')}</span>
        </Link>
        <div className="min-w-0">
          <h1 className="truncate font-display text-lg font-bold text-site-ink sm:text-2xl">{tExam('resultTitle', { title })}</h1>
          <p className="text-sm text-site-muted">{t('subtitle')}</p>
        </div>
      </div>
      {state.autoSubmitted ? <p className="rounded-2xl bg-site-reward-soft px-4 py-3 text-[15px] text-site-orange-ink">{tExam('autoSubmitted')}</p> : null}
      {waiting ? (
        <>
          <section className={`mx-auto flex w-full max-w-[860px] flex-col items-center gap-4 p-5 text-center sm:p-10 ${CARD}`}>
            <img src="/site/mascot-sent.webp" alt="" width={140} height={150} className="h-32 w-auto" />
            <div>
              <h2 className="font-display text-2xl font-bold text-site-ink sm:text-3xl">{t('submittedTitle')}</h2>
              <p className="mt-1 text-site-text-2">{t('submittedText')}</p>
            </div>
            <ol aria-label={t('steps')} className="grid w-full grid-cols-3 gap-2 font-display text-sm font-bold sm:gap-3">
              <li className="flex flex-col items-center gap-1 rounded-2xl bg-pill-positive-bg p-3 text-pill-positive-ink">
                <CheckIcon size={22} />
                {submittedAt ? t('stepSubmittedAt', { time: format.dateTime(new Date(submittedAt), { hour: '2-digit', minute: '2-digit' }) }) : t('stepSubmitted')}
              </li>
              <li aria-current="step" className="flex flex-col items-center gap-1 rounded-2xl bg-site-reward-soft p-3 text-site-orange-ink">
                <HourglassIcon />
                {t('stepWaiting')}
              </li>
              <li className="flex flex-col items-center gap-1 rounded-2xl bg-site-paper-2 p-3 text-site-muted">
                <TrophyIcon size={22} />
                {t('stepScore')}
              </li>
            </ol>
            <ul aria-label={t('tasks')} className="w-full divide-y divide-site-line rounded-2xl border-2 border-site-lift px-4 text-left">
              {tasks.map((task) => (
                <li key={task.id} className="flex items-center justify-between gap-3 py-3">
                  <span className="min-w-0 font-display font-bold text-site-ink">{task.title}</span>
                  <span className="num shrink-0 text-right">
                    <span className="font-display text-lg font-bold text-site-ink">{!task.answered ? t('blank') : task.text === null ? t('sent') : t('wordCount', { n: countWords(task.text) })}</span>
                    {task.minWords !== null ? <span className="text-sm text-site-muted"> {t('minimum', { n: task.minWords })}</span> : null}
                  </span>
                </li>
              ))}
            </ul>
            <p className="flex w-full items-center gap-2 rounded-2xl bg-site-cyan-soft px-4 py-3 text-left text-[15px] text-site-ink">
              <span className="shrink-0">
                <BellIcon size={20} />
              </span>
              {t('bell')}
            </p>
            <div className="flex w-full flex-col-reverse gap-3 sm:w-auto sm:flex-row">
              {toggle(t('view'))}
              {other}
            </div>
          </section>
          {texts}
        </>
      ) : (
        <Graded tasks={tasks} scale={scale} texts={texts}>
          {toggle(t('viewShort'))}
          {other}
          <button type="button" disabled={retaking} onClick={onRetake} className={`h-14 touch-manipulation rounded-2xl font-display font-bold text-site-navy underline disabled:opacity-60 ${FOCUS}`}>
            {tExam('retake')}
          </button>
          {retakeError}
        </Graded>
      )}
    </div>
  );
}

function Graded({ tasks, scale, texts, children }: { tasks: Task[]; scale: ExamScale | null; texts: ReactNode; children: ReactNode }) {
  const t = useTranslations('student.writingRoom.result');
  const tExam = useTranslations('student.exam');
  const ielts = scale?.kind === 'IELTS_BAND';
  // Điểm luôn viết dấu chấm ("Band 6.5"), như đề thi và chứng chỉ thật.
  const band = (value: number) => value.toFixed(1);
  const plain = (value: number) => String(Math.round(value * 100) / 100);
  // Đề không đặt thang (Cambridge): điểm mỗi bài trên 100, cả đề là trung bình (bài bỏ trống tính 0), cùng cách `PracticeService` tính điểm cao nhất.
  const mean = tasks.reduce((sum, task) => sum + (task.grade?.score ?? 0), 0) / Math.max(1, tasks.length);
  const overall = scale?.overall ?? (scale ? null : Math.round(mean * 100) / 100);
  const big = overall === null ? '–' : ielts ? band(overall) : plain(overall);
  const outOf = scale ? scale.max : 100;
  const score = (task: Task) => (task.grade === null ? t('noMark') : ielts ? band(task.grade.score) : plain(task.grade.score));
  // Công thức cộng tay ra đúng band: chỉ khi đề đúng là một cặp Task 1, Task 2 và kết quả khớp số api.
  const [one, two] = tasks;
  const pair = tasks.length === 2 && one && two ? ((one.grade?.score ?? 0) + (two.grade?.score ?? 0) * 2) / 3 : null;
  const formula = ielts && pair !== null && one && two && roundBand(pair) === overall;
  const marked = tasks.filter((task) => task.grade && task.grade.criteria.length > 0);
  const rows = [...new Set(marked.flatMap((task) => task.grade?.criteria.map((criterion) => ROW_OF[criterion.code] ?? criterion.code) ?? []))];
  const table = tasks.length === 2 && marked.length === 2;
  const comments = tasks.filter((task) => task.grade?.comment);

  return (
    <div className="grid grid-cols-1 items-start gap-4 lg:grid-cols-[minmax(0,360px)_minmax(0,1fr)]">
      <div className="flex flex-col gap-4">
        <section aria-labelledby="writing-score" className={`flex items-center gap-4 p-4 sm:p-5 ${CARD}`}>
          <p className="grid size-24 shrink-0 place-items-center rounded-3xl bg-site-navy text-center text-white">
            <span>
              <span className="num block font-display text-4xl leading-none font-bold">{big}</span>
              {!ielts && overall !== null && outOf !== null ? <span className="num mt-1 block text-sm text-site-sky-text">/{outOf}</span> : null}
            </span>
          </p>
          <div className="min-w-0">
            <h2 id="writing-score" className="font-display text-lg font-bold text-site-ink">
              {t(ielts ? 'bandTitle' : 'scoreTitle')}
            </h2>
            <p className="mt-1 inline-flex items-center gap-1.5 rounded-xl bg-pill-positive-bg px-2.5 py-1 font-display text-[13px] font-bold text-pill-positive-ink">
              <CheckIcon size={14} />
              {t('marked')}
            </p>
            {formula && one && two && pair !== null ? (
              <p className="num mt-1 text-sm text-site-muted">
                {t('formula', { first: band(one.grade?.score ?? 0), second: band(two.grade?.score ?? 0), mean: plain(pair) })}
                <br />
                {t('rounded', { band: band(roundBand(pair)) })}
              </p>
            ) : null}
          </div>
        </section>
        <div className="hidden flex-col gap-3 lg:flex">{children}</div>
      </div>
      <div className="flex min-w-0 flex-col gap-4">
        {table ? (
          <section aria-label={t('criteria')} className={`p-4 sm:p-5 ${CARD}`}>
            <table className="w-full text-left text-[15px]">
              <thead>
                <tr className="border-b-2 border-site-line font-display text-sm text-site-ink">
                  <th scope="col" className="py-2">
                    {t('criterion')}
                  </th>
                  {tasks.map((task) => (
                    <th key={task.id} scope="col" className="w-20 py-2 pl-2 text-right sm:w-32">
                      {task.title}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => (
                  <tr key={row} className="border-b border-site-line">
                    <th scope="row" className="py-2 font-normal">
                      <CriterionName codes={[...new Set(marked.flatMap((task) => task.grade?.criteria.filter((entry) => (ROW_OF[entry.code] ?? entry.code) === row).map((entry) => entry.code) ?? []))]} />
                    </th>
                    {tasks.map((task) => {
                      const criterion = task.grade?.criteria.find((entry) => (ROW_OF[entry.code] ?? entry.code) === row);
                      return (
                        <td key={task.id} className="py-2 pl-2 text-right">
                          {criterion ? (
                            <>
                              <span className="num font-display text-lg font-bold text-site-ink">{criterion.score}</span>
                              <span className="num text-xs text-site-muted">/{criterion.max}</span>
                              <ScoreBar score={criterion.score} max={criterion.max} className="ml-auto mt-1 w-14 sm:w-24" />
                            </>
                          ) : (
                            '–'
                          )}
                        </td>
                      );
                    })}
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr className="font-display font-bold text-site-navy">
                  <th scope="row" className="pt-3">
                    {t(ielts ? 'perTask' : 'total')}
                  </th>
                  {tasks.map((task) => (
                    <td key={task.id} className="num pt-3 pl-2 text-right text-lg">
                      {score(task)}
                    </td>
                  ))}
                </tr>
              </tfoot>
            </table>
          </section>
        ) : (
          <section aria-label={t('criteria')} className={`flex flex-col gap-4 p-4 sm:p-5 ${CARD}`}>
            {tasks.map((task) => (
              <div key={task.id}>
                <div className="flex items-baseline justify-between gap-3">
                  <h2 className="min-w-0 font-display font-bold text-site-ink">{task.title}</h2>
                  <p className="num shrink-0 font-display font-bold text-site-navy">
                    {task.grade === null ? t('blank') : task.grade.criteria.length > 0 ? `${score(task)}${scale === null ? '/100' : ''}` : tExam('teacherScore', { score: task.grade.score })}
                  </p>
                </div>
                {task.grade && task.grade.criteria.length > 0 ? <CriteriaList criteria={task.grade.criteria} /> : null}
              </div>
            ))}
          </section>
        )}
        {comments.length > 0 ? (
          <section aria-labelledby="writing-comment" className={`flex flex-col gap-2 p-4 sm:p-5 ${CARD}`}>
            <h2 id="writing-comment" className="font-display font-bold text-site-ink">
              {t('comment')}
            </h2>
            {comments.map((task) => (
              <p key={task.id} className="break-words whitespace-pre-wrap text-site-text">
                {tasks.length > 1 ? <span className="font-display font-bold">{task.title}: </span> : null}
                {task.grade?.comment}
              </p>
            ))}
          </section>
        ) : null}
        {texts}
      </div>
      <div className="flex flex-col gap-3 lg:hidden">{children}</div>
    </div>
  );
}
