'use client';

import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { useState } from 'react';
import { isRecord } from '@/features/activities/types';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useExamAttempt, useResetDevices, useStudentCourse, type ExamAttempt, type StudentCourseDetail } from './queries';
import { StudentAvatarMark } from './StudentAvatarMark';

type Lesson = NonNullable<StudentCourseDetail['lessons']>[number];
type Section = { name: string; pointsEarned: number; pointsPossible: number; ungradedAnswers: number };

/**
 * Một học sinh trong một khoá (Figma V5-11; api B6, B10): tiến độ và điểm từng bài theo chặng (mở ra xem từng bài tập), các
 * lần thi (lần ĐẦU, lần tính điểm) với điểm theo phần và bài viết, reset thiết bị. Điểm của bài là điểm lần làm ĐẦU (lần tính điểm, AGENTS.md mục
 * App học của học sinh). Khác Figma: không có tab các khoá khác (mỗi dòng của danh sách là một khoá), không có danh sách máy
 * và nút chấm bài viết (api chưa có).
 */
export function StudentCourseScreen({ studentId, courseId }: { studentId: string; courseId: string }) {
  const t = useTranslations('centerAdmin.students');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const detail = useStudentCourse(studentId, courseId);
  // Bộ lọc của danh sách (chuỗi query) gửi kèm từ danh sách: quay lại đúng khoá, trạng thái, trang đang xem.
  const backQuery = useSearchParams().get('back');

  const back = (
    <Link href={backQuery ? `/admin/students?${backQuery}` : '/admin/students'} className="text-sm text-muted underline-offset-2 hover:underline">
      {t('back')}
    </Link>
  );
  if (detail.isPending) return <p className="text-sm text-muted">…</p>;
  if (detail.isError) {
    return (
      <div className="flex flex-col items-start gap-3">
        {back}
        <Notice tone="error">{errorText(detail.error)}</Notice>
      </div>
    );
  }

  const data = detail.data;
  const name = data.nickname ?? data.contact ?? '';
  const lessons = data.lessons ?? [];
  const regular = lessons.filter((lesson) => lesson.kind !== 'EXAM');
  const doneLessons = regular.filter((lesson) => (lesson.activitiesTotal ?? 0) > 0 && lesson.activitiesDone === lesson.activitiesTotal).length;
  const exams = lessons.filter((lesson) => lesson.kind === 'EXAM');
  // Chặng theo thứ tự sườn khoá, gom theo id (hai chặng có thể trùng tên). Chặng chỉ có đề thi không hiện ở đây: đề thi có
  // thẻ riêng bên phải.
  const modules: { id: string; title: string; lessons: Lesson[] }[] = [];
  for (const lesson of regular) {
    const found = modules.find((module) => module.id === lesson.moduleId);
    if (found) found.lessons.push(lesson);
    else modules.push({ id: lesson.moduleId ?? '', title: lesson.moduleTitle ?? '', lessons: [lesson] });
  }

  return (
    <div className="flex flex-col gap-5">
      {back}
      <div className="flex flex-wrap items-center gap-4">
        <span aria-hidden="true" className="grid size-14 shrink-0 place-items-center rounded-full bg-accent-soft text-lg font-bold text-accent-ink">
          <StudentAvatarMark nickname={data.nickname} />
        </span>
        <div className="min-w-0 flex-1">
          <h1 className="text-2xl leading-8 font-bold">{name}</h1>
          <p className="num text-sm text-muted">
            {[data.nickname ? data.contact : null, data.courseTitle, t('streakXp', { streak: data.streak ?? 0, xp: format.number(data.xp ?? 0) })]
              .filter(Boolean)
              .join(' · ')}
          </p>
        </div>
        {data.expired ? <StatusPill tone="warning">{t('expired')}</StatusPill> : null}
      </div>

      <div className="grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,1.5fr)_minmax(0,1fr)] lg:items-start">
        <section aria-labelledby="progress-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
          <div className="mb-4 flex items-baseline justify-between gap-3">
            <h2 id="progress-title" className="text-base font-semibold">
              {t('progressTitle')}
            </h2>
            <p className="num text-sm text-muted">{t('lessonsDone', { done: doneLessons, total: regular.length })}</p>
          </div>
          {modules.length === 0 ? <p className="text-sm text-muted">{t('noLessons')}</p> : null}
          <div className="flex flex-col gap-3">
            {modules.map((module) => (
              <div key={module.id} className="overflow-hidden rounded-lg border border-border">
                <div className="flex items-baseline justify-between gap-3 bg-raised px-3.5 py-2.5">
                  <h3 className="text-sm font-semibold">{module.title}</h3>
                  <span className="num text-xs text-muted">
                    {t('lessonsDone', {
                      done: module.lessons.filter((lesson) => (lesson.activitiesTotal ?? 0) > 0 && lesson.activitiesDone === lesson.activitiesTotal).length,
                      total: module.lessons.length,
                    })}
                  </span>
                </div>
                <ul>
                  {module.lessons.map((lesson) => (
                    <LessonItem key={lesson.id} lesson={lesson} />
                  ))}
                </ul>
              </div>
            ))}
          </div>
        </section>

        <div className="flex flex-col gap-5">
          {exams.map((exam) => (
            <ExamCard key={exam.id} exam={exam} />
          ))}
          <DevicesCard studentId={studentId} />
        </div>
      </div>
    </div>
  );
}

/** Phần trăm điểm lần đầu trên các bài tập đã làm; null khi chưa làm bài nào. */
function lessonScore(lesson: Lesson): number | null {
  const done = (lesson.activities ?? []).filter((activity) => activity.done);
  const possible = done.reduce((sum, activity) => sum + (activity.points ?? 0), 0);
  if (done.length === 0) return null;
  if (possible === 0) return 100;
  return Math.round((done.reduce((sum, activity) => sum + (activity.firstPoints ?? 0), 0) / possible) * 100);
}

function LessonItem({ lesson }: { lesson: Lesson }) {
  const t = useTranslations('centerAdmin.students');
  const tType = useTranslations('centerAdmin.activityType');
  const done = lesson.activitiesDone ?? 0;
  const total = lesson.activitiesTotal ?? 0;
  const score = lessonScore(lesson);
  const state = total > 0 && done === total ? 'done' : done > 0 ? 'started' : 'notStarted';
  const dot = state === 'done' ? 'bg-positive' : state === 'started' ? 'bg-accent' : 'bg-control';

  return (
    <li className="border-t border-rule first:border-t-0">
      <details className="group">
        <summary className="flex min-h-11 cursor-pointer list-none items-center gap-3 px-3.5 py-2 hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent">
          <span aria-hidden="true" className={`size-2 shrink-0 rounded-full ${dot}`} />
          <span className={`min-w-0 flex-1 truncate text-sm ${state === 'notStarted' ? 'text-muted' : 'text-ink'}`}>{lesson.title}</span>
          {state === 'started' ? <StatusPill tone="accent">{t('started')}</StatusPill> : null}
          <span className="num w-20 shrink-0 text-right text-sm font-semibold">{score === null ? <span className="font-normal text-muted">{t('notStarted')}</span> : `${score}%`}</span>
        </summary>
        <ul className="bg-raised px-3.5 py-2">
          {(lesson.activities ?? []).map((activity) => (
            <li key={activity.id} className="flex items-center gap-3 py-1.5 text-xs">
              <span className="min-w-0 flex-1 truncate">
                {activity.title}
                <span className="text-muted"> · {tType.has(activity.type ?? '') ? tType(activity.type ?? '') : activity.type}</span>
              </span>
              <span className="num text-muted">{activity.done ? t('attempts', { count: activity.attempts ?? 0 }) : t('notDone')}</span>
              <span className="num w-16 text-right font-medium">
                {activity.done ? `${activity.firstPoints ?? 0}/${activity.points ?? 0}` : '—'}
              </span>
            </li>
          ))}
        </ul>
      </details>
    </li>
  );
}

/** Điểm theo phần (`sections` của api là JsonNode): đọc bằng type guard, không ép kiểu. */
function parseSections(value: unknown): Section[] {
  if (!Array.isArray(value)) return [];
  return value.filter(isRecord).map((section) => ({
    name: typeof section.name === 'string' ? section.name : '',
    pointsEarned: typeof section.pointsEarned === 'number' ? section.pointsEarned : 0,
    pointsPossible: typeof section.pointsPossible === 'number' ? section.pointsPossible : 0,
    ungradedAnswers: typeof section.ungradedAnswers === 'number' ? section.ungradedAnswers : 0,
  }));
}

/** Lần thi gần nhất của một đề: điểm theo phần, phần còn bài viết chờ chấm, và bài viết của học sinh (mở mới tải). */
function ExamCard({ exam }: { exam: Lesson }) {
  const t = useTranslations('centerAdmin.students');
  const format = useFormatter();
  const attempts = exam.examAttempts ?? [];
  // Lần thi ĐẦU đã nộp là lần tính điểm (thi lại thì đã thấy đáp án; AGENTS.md mục "Làm bài thi"). Api xếp mới nhất trước.
  const submitted = attempts.filter((attempt) => attempt.status === 'SUBMITTED');
  const latest: ExamAttempt | undefined = submitted.at(-1) ?? attempts[0];
  const [open, setOpen] = useState(false);
  const detail = useExamAttempt(latest?.id ?? '', open && !!latest?.id);
  const sections = parseSections(latest?.sections);
  const writing = Object.entries(detail.data?.writing ?? {});

  return (
    <section aria-label={exam.title} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="mb-3 flex items-baseline justify-between gap-3">
        <h2 className="text-base font-semibold">{exam.title}</h2>
        {latest?.submittedAt ? <span className="num text-xs text-muted">{format.dateTime(new Date(latest.submittedAt), { day: '2-digit', month: '2-digit', year: 'numeric' })}</span> : null}
      </div>
      {!latest ? <p className="text-sm text-muted">{t('noExam')}</p> : null}
      {latest && latest.status !== 'SUBMITTED' ? <p className="text-sm text-muted">{t('examInProgress')}</p> : null}
      {latest?.status === 'SUBMITTED' ? (
        <>
          <p className="num mb-3 text-sm">
            {t('examScore', { earned: latest.pointsEarned ?? 0, possible: latest.pointsPossible ?? 0 })}
            {submitted.length > 1 ? <span className="text-muted"> · {t('retakes', { count: submitted.length - 1 })}</span> : null}
          </p>
          <ul className="flex flex-col gap-2.5">
            {sections.map((section, index) => {
              const percent = section.pointsPossible > 0 ? Math.min(100, Math.round((section.pointsEarned / section.pointsPossible) * 100)) : 0;
              return (
                // Tên phần là duy nhất trong một đề (api gom bài theo tên phần), nên dùng làm key.
                <li key={section.name || 'default'} className="grid grid-cols-[6.5rem_minmax(0,1fr)_3rem] items-center gap-3 text-sm">
                  <span className="truncate">{section.name || t('sectionDefault', { n: index + 1 })}</span>
                  {section.pointsPossible === 0 && section.ungradedAnswers > 0 ? (
                    <span className="col-span-2">
                      {/* Phần 0 điểm: bài viết (giáo viên chấm tay) hoặc chỉ có tài liệu đọc. Api không tách hai trường hợp ở đây. */}
                      <StatusPill tone="warning">{t('notAutoScored')}</StatusPill>
                    </span>
                  ) : (
                    <>
                      <ProgressBar done={section.pointsEarned} total={section.pointsPossible} label={section.name || t('sectionDefault', { n: index + 1 })} />
                      <span className="num text-right font-semibold">{percent}%</span>
                    </>
                  )}
                </li>
              );
            })}
          </ul>
          <Button className="mt-4" aria-expanded={open} onClick={() => setOpen((value) => !value)}>
            {open ? t('hideWriting') : t('showWriting')}
          </Button>
          {open && detail.isPending ? <p className="mt-3 text-sm text-muted">…</p> : null}
          {open && detail.isSuccess && writing.length === 0 ? <p className="mt-3 text-sm text-muted">{t('noWriting')}</p> : null}
          {open && writing.length > 0 ? (
            <div className="mt-3 flex flex-col gap-2">
              {writing.map(([activityId, text]) => (
                <blockquote key={activityId} className="rounded-lg bg-raised p-3 text-sm whitespace-pre-line">
                  {text}
                </blockquote>
              ))}
            </div>
          ) : null}
        </>
      ) : null}
    </section>
  );
}

/** Reset thiết bị: hỏi lại trước, vì học sinh phải đăng nhập lại trên mọi máy. Không tính vào lượt tự xoá của em. */
function DevicesCard({ studentId }: { studentId: string }) {
  const t = useTranslations('centerAdmin.students');
  const errorText = useErrorMessage();
  const reset = useResetDevices(studentId);
  const [confirming, setConfirming] = useState(false);

  return (
    <section aria-labelledby="devices-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 id="devices-title" className="text-base font-semibold">
        {t('devicesTitle')}
      </h2>
      <p className="mt-1 text-sm text-muted">{t('devicesText')}</p>
      {reset.isSuccess ? (
        <div className="mt-3">
          <Notice tone="success">{t('resetDone', { count: reset.data.removedDevices ?? 0 })}</Notice>
        </div>
      ) : null}
      {reset.isError ? (
        <div className="mt-3">
          <Notice tone="error">{errorText(reset.error)}</Notice>
        </div>
      ) : null}
      {confirming ? (
        <div role="alertdialog" aria-labelledby="reset-title" className="mt-3 rounded-lg bg-raised p-3">
          <p id="reset-title" className="text-sm font-semibold">
            {t('resetTitle')}
          </p>
          <p className="mt-1 text-sm text-muted">{t('resetText')}</p>
          <div className="mt-3 flex gap-2">
            <Button variant="danger" pending={reset.isPending} onClick={() => reset.mutate(undefined, { onSuccess: () => setConfirming(false) })}>
              {t('resetConfirm')}
            </Button>
            <Button variant="ghost" autoFocus onClick={() => setConfirming(false)}>
              {t('resetCancel')}
            </Button>
          </div>
        </div>
      ) : (
        <Button
          variant="danger"
          className="mt-3"
          onClick={() => {
            reset.reset();
            setConfirming(true);
          }}
        >
          {t('reset')}
        </Button>
      )}
    </section>
  );
}
