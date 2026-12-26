'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { BlockView } from '@/features/activities/BlockView';
import { DialoguePlayer } from '@/features/activities/dialogue/Player';
import { FillBlankPlayer } from '@/features/activities/fill-blank/Player';
import { MatchPlayer } from '@/features/activities/match/Player';
import { McqPlayer } from '@/features/activities/mcq/Player';
import { NumericPlayer } from '@/features/activities/numeric/Player';
import { OrderPlayer } from '@/features/activities/order/Player';
import { PassagePlayer } from '@/features/activities/passage/Player';
import { ListeningPlayer } from '@/features/activities/listening/Player';
import { NarratorBubble } from '@/features/activities/story/NarratorBubble';
import { parseAnswer, parseFeedback, type Activity, type Feedback, type Mood } from '@/features/activities/types';
import { WritingPlayer } from '@/features/activities/writing/Player';
import { BTN_ORANGE } from '../hub/styles';
import { PendingIcon, RetryIcon } from './icons';
import { StatusChip } from './StatusChip';
import { answerFits, NO_ANSWER, retryPath, statusOf, UNGRADED, type ReviewActivity, type ReviewStatus } from './model';

const MOOD: Record<ReviewStatus, Mood> = { right: 'PROUD', partial: 'CURIOUS', wrong: 'THINKING', seen: 'HAPPY', todo: 'HAPPY' };

/**
 * Nội dung chi tiết một bài tập (dùng trong bottom sheet ở điện thoại và cột phải ở máy rộng): câu trả lời của em ở CHẾ ĐỘ CHỈ XEM
 * (player nhận `feedback` khác null thì tự khoá nhập và hiện đúng sai, đáp án đúng), rồi lời giải của robot, nút "Làm lại".
 * `activity` là nội dung bài (bài học đã bỏ đáp án); thiếu thì chỉ có trạng thái.
 */
export function ReviewDetail({
  courseId,
  lessonId,
  item,
  activity,
  pending,
  titleId,
}: {
  courseId: string;
  lessonId: string;
  item: ReviewActivity;
  activity: Activity | null;
  pending: boolean;
  titleId: string;
}) {
  const t = useTranslations('student.review');
  const status = statusOf(item);
  const feedback = parseFeedback(item.feedback);
  const answer = parseAnswer(item.answer);
  const showPlayer = item.attempted && !NO_ANSWER.has(item.type) && activity !== null && answer !== null && isReadable(activity) && fits(activity, answer);

  return (
    <div className="flex flex-col gap-5">
      <div>
        <h2 id={titleId} className="font-display text-[22px] leading-tight font-bold text-site-ink">
          {item.title}
        </h2>
        <div className="mt-2 flex flex-wrap items-center gap-2">
          <StatusChip status={status} />
          {pending ? (
            <span className="inline-flex min-h-8 items-center gap-1.5 rounded-full border-2 border-site-orange bg-site-orange-soft px-3 font-display text-sm font-bold text-site-orange-ink">
              <PendingIcon size={16} />
              {t('pending')}
            </span>
          ) : null}
          {item.attempted && item.fraction !== null && !UNGRADED.has(item.type) ? <span className="num font-display text-sm font-bold text-site-text-2">{t('percent', { percent: Math.round(item.fraction * 100) })}</span> : null}
        </div>
      </div>

      {pending ? <p className="rounded-2xl bg-site-orange-soft px-4 py-3 text-[15px] text-site-orange-ink">{item.attempted ? t('pendingAgain') : t('pendingFirst')}</p> : null}
      {!item.attempted ? <p className="text-base text-site-text">{t('notAttempted')}</p> : null}
      {item.attempted && NO_ANSWER.has(item.type) ? <p className="text-base text-site-text">{t('noAnswer')}</p> : null}

      {showPlayer && activity && answer ? (
        <section aria-label={t('yourAnswer')} className="flex flex-col gap-3">
          <p className="font-display text-sm font-bold tracking-wide text-site-muted uppercase">{t('yourAnswer')}</p>
          <ReadOnly activity={activity} initial={answer} feedback={feedback} />
        </section>
      ) : null}

      {item.attempted && !NO_ANSWER.has(item.type) && !showPlayer ? <Summary item={item} activity={activity} feedback={feedback} /> : null}

      {feedback.explanation ? (
        <section aria-label={t('explanation')}>
          <NarratorBubble id={`review-${item.activityId}`} narration={{ text: feedback.explanation, mood: MOOD[status] }} />
        </section>
      ) : null}

      <Link
        href={retryPath(courseId, lessonId, item.activityId)}
        className={`${BTN_ORANGE} w-full sm:w-auto sm:self-start`}
      >
        <RetryIcon size={20} />
        {item.attempted ? t('retry') : t('doIt')}
      </Link>
    </div>
  );
}

/** Id mục lưu có còn khớp bản xuất bản đang hiện không (xem `answerFits`); không khớp thì hạ xuống Summary, không dựng player với đáp án sai chỗ. */
function fits(activity: Activity, answer: NonNullable<ReturnType<typeof parseAnswer>>): boolean {
  if (activity.type === 'ORDER') return answerFits('ORDER', { itemIds: activity.items.map((item) => item.id) }, 'itemIds' in answer ? answer : {});
  if (activity.type === 'MATCH') return answerFits('MATCH', { lefts: activity.lefts.map((item) => item.id), rights: activity.rights.map((item) => item.id) }, 'pairs' in answer ? answer : {});
  return true;
}

/** Loại bài có player dựng lại được câu trả lời ở chế độ chỉ xem. */
function isReadable(activity: Activity): boolean {
  return ['MCQ', 'FILL_BLANK', 'NUMERIC', 'MATCH', 'ORDER', 'DIALOGUE', 'PASSAGE', 'LISTENING', 'WRITING'].includes(activity.type);
}

/** Player hiện câu trả lời đã nộp. `feedback` luôn khác null nên player khoá nhập; `onChange` bỏ trống (không nộp gì). */
function ReadOnly({ activity, initial, feedback }: { activity: Activity; initial: NonNullable<ReturnType<typeof parseAnswer>>; feedback: Feedback }) {
  const props = { feedback, initial, onChange: () => undefined };
  switch (activity.type) {
    case 'MCQ':
      return <McqPlayer {...props} activity={activity} />;
    case 'FILL_BLANK':
      return <FillBlankPlayer {...props} activity={activity} />;
    case 'NUMERIC':
      return <NumericPlayer {...props} activity={activity} />;
    case 'MATCH':
      return <MatchPlayer {...props} activity={activity} />;
    case 'ORDER':
      return <OrderPlayer {...props} activity={activity} />;
    case 'DIALOGUE':
      return <DialoguePlayer {...props} activity={activity} />;
    case 'PASSAGE':
      return <PassagePlayer {...props} activity={activity} />;
    case 'LISTENING':
      return <ListeningPlayer {...props} activity={activity} />;
    case 'WRITING':
      return <WritingPlayer {...props} activity={activity} />;
    default:
      return null;
  }
}

/**
 * Tóm tắt cho loại bài không dựng lại được (lập trình, dự án, luyện nói): điều kiện của bài dự án (`checks`), kết quả từng test,
 * kết quả chạy Robot, còn lại là "đúng x%". Đề bài hiện kèm nếu có.
 */
function Summary({ item, activity, feedback }: { item: ReviewActivity; activity: Activity | null; feedback: Feedback }) {
  const t = useTranslations('student.review');
  const prompt = activity && 'prompt' in activity && Array.isArray(activity.prompt) ? activity.prompt : null;
  const checks = feedback.appChecks;
  const tests = feedback.codeText;
  const grid = feedback.codeGrid?.result ?? null;
  return (
    <section aria-label={t('summary')} className="flex flex-col gap-3">
      {prompt ? <BlockView blocks={prompt} /> : null}
      {checks && checks.length > 0 ? (
        <div>
          <p className="num font-display text-base font-bold text-site-ink">{t('checksDone', { ok: checks.filter((c) => c.ok).length, total: checks.length })}</p>
          <ul className="mt-2 flex flex-col gap-1.5">
            {checks.map((check, index) => (
              <li key={`${check.kind}-${check.name}-${index}`} className={`flex min-h-10 items-center gap-2 rounded-xl px-3 py-1.5 text-[15px] ${check.ok ? 'bg-pill-positive-bg text-pill-positive-ink' : 'bg-pill-negative-bg text-pill-negative-ink'}`}>
                <StatusChip status={check.ok ? 'right' : 'wrong'} iconOnly />
                <span className="min-w-0 flex-1">{check.name}</span>
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      {tests && tests.length > 0 ? (
        <div>
          <p className="num font-display text-base font-bold text-site-ink">{t('testsDone', { ok: tests.filter((x) => x.passed).length, total: tests.length })}</p>
          <ul className="mt-2 flex flex-col gap-1.5">
            {tests.map((test, index) => (
              <li key={test.id} className={`flex min-h-10 items-center gap-2 rounded-xl px-3 py-1.5 text-[15px] ${test.passed ? 'bg-pill-positive-bg text-pill-positive-ink' : 'bg-pill-negative-bg text-pill-negative-ink'}`}>
                <StatusChip status={test.passed ? 'right' : 'wrong'} iconOnly />
                <span className="min-w-0 flex-1">{test.hidden ? t('hiddenTest', { n: index + 1 }) : t('test', { n: index + 1 })}</span>
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      {grid ? (
        <p className="num rounded-2xl bg-site-paper-2 px-4 py-3 text-[15px] text-site-text">
          {grid.reached ? t('gridReached') : t('gridNotReached')} · {t('gridCoins', { coins: grid.coins, total: grid.coinsTotal })} · {t('gridBlocks', { blocks: grid.blocks })}
        </p>
      ) : null}
      {!checks?.length && !tests?.length && !grid && item.fraction !== null && !UNGRADED.has(item.type) ? (
        <p className="num rounded-2xl bg-site-paper-2 px-4 py-3 text-[15px] text-site-text">{t('percentLong', { percent: Math.round(item.fraction * 100) })}</p>
      ) : null}
    </section>
  );
}
