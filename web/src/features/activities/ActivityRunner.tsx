'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useRef, useState, type ReactNode } from 'react';
import { useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { lessonKey } from '@/features/student/ui/LessonScreen';
import { BTN_ORANGE, FOCUS } from '@/features/student/ui/hub/styles';
import { StudentError } from '@/features/student/ui/StudentError';
import { CheckIcon, CloseIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { ContentPlayer } from './content/Player';
import { FillBlankPlayer } from './fill-blank/Player';
import { FlashcardPlayer } from './flashcard/Player';
import { MatchPlayer } from './match/Player';
import { McqPlayer } from './mcq/Player';
import { NumericPlayer } from './numeric/Player';
import { OrderPlayer } from './order/Player';
import { defaultAnswer } from './player';
import { parseActivity, parseFeedback, type Activity, type Answer, type Feedback } from './types';

type ActivityView = components['schemas']['ActivityView'];
type AttemptResult = components['schemas']['AttemptResult'];
type LessonView = components['schemas']['LessonView'];

/** Tóm tắt một lần nộp cho màn hoàn thành bài học (XP, đúng sai, chuỗi ngày). */
export type AttemptSummary = { graded: boolean; correct: boolean; xpGained: number; streak: number | null };

/**
 * Một bài tập: hiện player, nộp, hiện kết quả. Điểm do server chấm; đáp án đúng và lời giải chỉ có trong phản hồi sau khi
 * nộp (AGENTS.md, quy tắc 6). Mỗi lần nộp có `clientAttemptId` (uuid) sinh ở lần bấm đầu và GIỮ NGUYÊN khi mạng lỗi, để gửi
 * lại không bị tính hai lần (plan mục 4.9). Làm lại là một lần nộp mới với id mới.
 */
export function ActivityRunner({
  courseId,
  lessonId,
  activity,
  isLast,
  onNext,
  onResult,
}: {
  courseId: string;
  lessonId: string;
  activity: ActivityView;
  isLast: boolean;
  onNext: () => void;
  onResult?: (summary: AttemptSummary) => void;
}) {
  const [round, setRound] = useState(0);
  const parsed = parseActivity(activity.type, activity.content);
  const t = useTranslations('student.learn');
  if (!parsed || !activity.id) return <Notice tone="error">{t('unsupported')}</Notice>;
  return (
    <Attempt
      key={round}
      courseId={courseId}
      lessonId={lessonId}
      activityId={activity.id}
      activity={parsed}
      points={activity.points ?? 0}
      isLast={isLast}
      onNext={onNext}
      onRetry={() => setRound(round + 1)}
      onResult={onResult}
    />
  );
}

function Attempt({
  courseId,
  lessonId,
  activityId,
  activity,
  points,
  isLast,
  onNext,
  onRetry,
  onResult,
}: {
  courseId: string;
  lessonId: string;
  activityId: string;
  activity: Activity;
  points: number;
  isLast: boolean;
  onNext: () => void;
  onRetry: () => void;
  onResult?: (summary: AttemptSummary) => void;
}) {
  const t = useTranslations('student.learn');
  const queryClient = useQueryClient();
  const [answer, setAnswer] = useState<Answer | null>(null);
  const [result, setResult] = useState<AttemptResult | null>(null);
  const attemptId = useRef<string | null>(null);
  const graded = activity.type !== 'CONTENT' && activity.type !== 'FLASHCARD';

  const submit = useMutation({
    mutationFn: (body: Answer) => {
      attemptId.current ??= crypto.randomUUID();
      return api.post<AttemptResult>(`/api/student/courses/${courseId}/activities/${activityId}/attempts`, { clientAttemptId: attemptId.current, answer: body });
    },
    onSuccess: (data) => {
      attemptId.current = null;
      setResult(data);
      // Gửi lại (replay) trả kết quả đã lưu: không cộng XP lần hai vào màn hoàn thành.
      if (!data.replay) onResult?.({ graded, correct: data.correct ?? false, xpGained: data.xpGained ?? 0, streak: data.streak ?? null });
      void queryClient.invalidateQueries({ queryKey: ['student', 'course', courseId] });
      // Trang chủ (học tiếp, tiến độ) và chuỗi ngày, XP ở thanh trên đổi sau mỗi lần nộp.
      void queryClient.invalidateQueries({ queryKey: ['student', 'home'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'progress'] });
      // Đánh dấu đã làm ngay trong cache của bài học (không tải lại: tải lại sẽ xáo ORDER/MATCH). Có dòng tiến độ nghĩa là đã
      // làm, đúng hay sai. Không có bước này thì vào lại bài trong 30 phút sẽ bắt đầu lại từ bài đầu.
      queryClient.setQueryData<LessonView>(lessonKey(courseId, lessonId), (old) =>
        old ? { ...old, activities: old.activities?.map((item) => (item.id === activityId ? { ...item, done: true } : item)) } : old);
    },
  });

  const current = answer ?? defaultAnswer(activity);
  const feedback: Feedback | null = result ? parseFeedback(result.feedback) : null;
  // Đổi câu trả lời là một lần nộp mới: id cũ chỉ để gửi lại CÙNG nội dung khi mạng lỗi. Nếu giữ id thì server trả kết quả của
  // câu trả lời cũ (`replay`) cho câu trả lời mới, và màn hình hiện đúng sai của câu đã bỏ.
  const changeAnswer = (next: Answer | null) => {
    attemptId.current = null;
    setAnswer(next);
  };
  const props = { feedback, onChange: changeAnswer };

  return (
    <div className="flex flex-col gap-5">
      {activity.type === 'CONTENT' ? <ContentPlayer {...props} activity={activity} /> : null}
      {activity.type === 'FLASHCARD' ? <FlashcardPlayer {...props} activity={activity} /> : null}
      {activity.type === 'MCQ' ? <McqPlayer {...props} activity={activity} /> : null}
      {activity.type === 'FILL_BLANK' ? <FillBlankPlayer {...props} activity={activity} /> : null}
      {activity.type === 'MATCH' ? <MatchPlayer {...props} activity={activity} /> : null}
      {activity.type === 'ORDER' ? <OrderPlayer {...props} activity={activity} /> : null}
      {activity.type === 'NUMERIC' ? <NumericPlayer {...props} activity={activity} /> : null}

      {submit.isError ? <StudentError error={submit.error} onResolved={() => submit.reset()} /> : null}

      {result ? (
        <FeedbackBar
          result={result}
          graded={graded}
          points={points}
          explanation={feedback?.explanation ?? null}
          isLast={isLast}
          onNext={onNext}
          onRetry={graded && !result.correct ? onRetry : null}
        />
      ) : (
        <ActionBar>
          <button
            type="button"
            disabled={current === null || submit.isPending}
            aria-busy={submit.isPending}
            onClick={() => (current ? submit.mutate(current) : undefined)}
            className={`${BTN_ORANGE} w-full disabled:opacity-50 sm:w-auto sm:min-w-64`}
          >
            {graded ? t('submit') : t('done')}
          </button>
        </ActionBar>
      )}
    </div>
  );
}

/** Thanh nút ghim đáy màn hình (V1-06): trên điện thoại ngón cái với tới, chừa safe-area. */
function ActionBar({ children, tone = 'bg-white border-site-lift' }: { children: ReactNode; tone?: string }) {
  return (
    <div className={`fixed inset-x-0 bottom-0 z-20 border-t-2 pb-[max(env(safe-area-inset-bottom),1rem)] ${tone}`}>
      <div className="mx-auto flex w-full max-w-[1180px] flex-wrap items-center justify-end gap-3 px-4 pt-4 sm:px-7">{children}</div>
    </div>
  );
}

const TONES = {
  right: { bar: 'bg-pill-positive-bg border-positive', title: 'text-pill-positive-ink', button: 'bg-positive text-white shadow-[0_5px_0_var(--site-edge-ink)]', mascot: '/site/mascot-celebrate.webp' },
  partial: { bar: 'bg-site-orange-soft border-site-orange', title: 'text-site-orange-ink', button: 'bg-site-orange text-site-night shadow-[0_5px_0_var(--site-orange-edge)]', mascot: '/site/mascot-hint.webp' },
  wrong: { bar: 'bg-pill-negative-bg border-negative', title: 'text-pill-negative-ink', button: 'bg-negative text-white shadow-[0_5px_0_var(--site-edge-ink)]', mascot: '/site/mascot-sad.webp' },
} as const;

/**
 * Dải phản hồi sau khi nộp (V1-08, V3-10): đúng, gần đúng hay sai bằng chữ và icon (không chỉ màu), điểm, lời giải, robot
 * Moov; nút đi tiếp mang màu của kết quả, có "Làm lại" khi chưa đúng. Lần làm lại không tính điểm nên nói rõ.
 */
function FeedbackBar({
  result,
  graded,
  points,
  explanation,
  isLast,
  onNext,
  onRetry,
}: {
  result: AttemptResult;
  graded: boolean;
  points: number;
  explanation: string | null;
  isLast: boolean;
  onNext: () => void;
  onRetry: (() => void) | null;
}) {
  const t = useTranslations('student.learn');
  const fraction = result.fraction ?? 0;
  const kind = !graded || result.correct ? 'right' : fraction > 0 ? 'partial' : 'wrong';
  const tone = TONES[kind];
  const title = !graded ? t('result.done') : t(`result.${kind}`);
  return (
    <ActionBar tone={tone.bar}>
      <div role="status" className="flex min-w-0 flex-1 basis-[22rem] items-start gap-3 lg:gap-5">
        {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh trong public/site */}
        <img src={tone.mascot} alt="" width={96} height={110} className="hidden h-[110px] w-auto shrink-0 -translate-y-6 sm:block" />
        <div className="min-w-0">
          <p className={`flex items-center gap-2 font-display text-2xl font-bold ${tone.title}`}>
            {kind === 'wrong' ? <CloseIcon /> : <CheckIcon />}
            {title}
          </p>
          {graded ? (
            <p className="num mt-0.5 text-[15px] text-site-text">
              {result.counted ? t('result.points', { earned: result.pointsEarned ?? 0, total: result.pointsPossible ?? points }) : t('result.notCounted')}
              {(result.xpGained ?? 0) > 0 ? ` · ${t('result.xp', { xp: result.xpGained ?? 0 })}` : ''}
            </p>
          ) : null}
          {explanation ? (
            <p className="mt-1.5 max-w-[46rem] text-[15px] leading-relaxed text-site-text">
              <span className="font-semibold">{t('result.explanation')} </span>
              {explanation}
            </p>
          ) : null}
        </div>
      </div>
      <div className="flex w-full gap-3 sm:w-auto">
        {onRetry ? (
          <button type="button" onClick={onRetry} className={`h-14 flex-1 touch-manipulation rounded-2xl border-2 border-current bg-white px-5 font-display text-lg font-bold sm:flex-none ${tone.title} ${FOCUS}`}>
            {t('retry')}
          </button>
        ) : null}
        <button
          type="button"
          onClick={onNext}
          className={`h-14 flex-[2] touch-manipulation rounded-2xl px-7 font-display text-lg font-bold transition-transform duration-[120ms] active:translate-y-0.5 motion-reduce:transition-none sm:flex-none sm:min-w-56 ${tone.button} ${FOCUS}`}
        >
          {isLast ? t('finish') : t('next')}
        </button>
      </div>
    </ActionBar>
  );
}
