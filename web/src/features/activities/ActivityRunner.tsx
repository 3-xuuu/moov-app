'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import { useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { lessonKey } from '@/features/student/ui/LessonScreen';
import { StudentError } from '@/features/student/ui/StudentError';
import { Button } from '@/shared/ui/Button';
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

/**
 * Một bài tập: hiện player, nộp, hiện kết quả. Điểm do server chấm; đáp án đúng và lời giải chỉ có trong phản hồi sau khi
 * nộp (AGENTS.md, quy tắc 6). Mỗi lần nộp có `clientAttemptId` (uuid) sinh ở lần bấm đầu và GIỮ NGUYÊN khi mạng lỗi, để gửi
 * lại không bị tính hai lần (plan mục 4.9). Làm lại là một lần nộp mới với id mới.
 */
export function ActivityRunner({ courseId, lessonId, activity, isLast, onNext }: { courseId: string; lessonId: string; activity: ActivityView; isLast: boolean; onNext: () => void }) {
  const [round, setRound] = useState(0);
  const parsed = parseActivity(activity.type, activity.content);
  const t = useTranslations('student.learn');
  if (!parsed || !activity.id) return <Notice tone="error">{t('unsupported')}</Notice>;
  return <Attempt key={round} courseId={courseId} lessonId={lessonId} activityId={activity.id} activity={parsed} points={activity.points ?? 0} isLast={isLast} onNext={onNext} onRetry={() => setRound(round + 1)} />;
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
}: {
  courseId: string;
  lessonId: string;
  activityId: string;
  activity: Activity;
  points: number;
  isLast: boolean;
  onNext: () => void;
  onRetry: () => void;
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

      {result && graded ? <ResultBanner result={result} points={points} explanation={feedback?.explanation ?? null} /> : null}

      <div className="flex flex-wrap gap-2">
        {result ? (
          <>
            <Button variant="primary" className="h-12 min-w-36 flex-1" onClick={onNext}>
              {isLast ? t('finish') : t('next')}
            </Button>
            {graded && !result.correct ? (
              <Button className="h-12" onClick={onRetry}>
                {t('retry')}
              </Button>
            ) : null}
          </>
        ) : (
          <Button
            variant="primary"
            className="h-12 w-full sm:w-auto sm:min-w-44"
            disabled={current === null}
            pending={submit.isPending}
            onClick={() => (current ? submit.mutate(current) : undefined)}
          >
            {graded ? t('submit') : t('done')}
          </Button>
        )}
      </div>
    </div>
  );
}

/** Kết quả: đúng, một phần hay sai bằng chữ (không chỉ màu). Lần làm lại không tính điểm nên nói rõ. */
function ResultBanner({ result, points, explanation }: { result: AttemptResult; points: number; explanation: string | null }) {
  const t = useTranslations('student.learn.result');
  const fraction = result.fraction ?? 0;
  const title = result.correct ? t('right') : fraction > 0 ? t('partial') : t('wrong');
  return (
    <div className="flex flex-col gap-2">
      <Notice tone={result.correct ? 'success' : fraction > 0 ? 'info' : 'error'}>
        <p className="text-base font-semibold">{title}</p>
        <p className="num mt-0.5">
          {result.counted ? t('points', { earned: result.pointsEarned ?? 0, total: result.pointsPossible ?? points }) : t('notCounted')}
        </p>
      </Notice>
      {explanation ? (
        <p className="rounded-[var(--radius-card)] bg-raised px-4 py-3 text-sm leading-relaxed">
          <span className="font-medium">{t('explanation')} </span>
          {explanation}
        </p>
      ) : null}
    </div>
  );
}
