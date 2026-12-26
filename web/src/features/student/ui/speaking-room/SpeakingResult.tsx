'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useRef } from 'react';
import { bandOf, type Band } from '@/features/activities/speaking/score';
import { clockText } from '@/features/activities/talk/Clock';
import { AlertIcon, LockIcon, TargetIcon, UploadIcon } from '@/features/activities/talk/icons';
import { checkSetOf, type Room, type RoomQuestion } from '@/features/activities/talk/parts';
import { ReplayButton } from '@/features/activities/talk/Replay';
import { useSpeakingSession } from '@/features/activities/talk/session';
import { parseActivity } from '@/features/activities/types';
import { talkGradingOn, useAiStatus } from '../ai/ai';
import { sfx } from '../fx/sfx';
import { ChestOpenCard } from '../hub/ChestOpenCard';
import { ArrowRightIcon, MicIcon } from '../hub/icons';
import { BTN_ORANGE, FOCUS } from '../hub/styles';
import type { SessionStats } from '../lesson/LessonComplete';
import { lessonHref } from '../map/lessonLink';
import type { MapLesson } from '../map/model';
import { PANEL, RoomShell } from './chrome';

const CHIP: Record<Band, string> = { good: 'bg-pill-positive-bg text-pill-positive-ink', fair: 'bg-site-orange-soft text-site-orange-ink', poor: 'bg-pill-negative-bg text-pill-negative-ink' };
const SMALL = 'inline-flex items-center gap-1.5 rounded-lg bg-site-paper-2 px-2.5 py-1 font-display text-[13px] font-bold text-site-text-2';
const PLAIN = `inline-flex min-h-13 items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-5 font-display font-bold text-site-ink ${FOCUS}`;
/** Dưới mức này thì gợi ý đọc lại (cùng mốc "tốt" khi tô màu điểm). */
const WORTH_RETRY = 80;

/**
 * Màn kết thúc đề nói (khung 10, 12), thay màn "Hoàn thành bài học": số câu đã nói, thời gian nói, nghe lại những gì còn trong bộ nhớ, điểm ước lượng của câu đọc to. Câu nói tự do không có điểm vào tiến độ và bản
 * ghi không tới thầy cô: nói rõ ở đây để em không tưởng đã được chấm hay đã nộp ghi âm.
 */
export function SpeakingResult({
  courseId,
  title,
  activities,
  room,
  stats,
  next,
}: {
  courseId: string;
  title: string;
  activities: readonly { id?: string; type?: string; content?: unknown }[];
  room: Room;
  stats: SessionStats;
  next: MapLesson | null;
}) {
  const t = useTranslations('student.speakingRoom');
  const tc = useTranslations('student.learn.complete');
  const session = useSpeakingSession();
  // Moov mở AI chấm thì bản ghi có thể đã (hay được) gửi đi khi em bấm: không nói "chỉ ở máy em" hay "chưa có máy chấm".
  const canAsk = talkGradingOn(useAiStatus().data, room.system);
  const played = useRef(false);
  useEffect(() => {
    if (played.current) return;
    played.current = true;
    sfx.complete();
  }, []);

  const talk = room.questions.filter((question) => question.type === 'TALK');
  const aloud = room.questions
    .filter((question) => question.type === 'SPEAKING')
    .map((question) => {
      const parsed = parseActivity('SPEAKING', activities[question.index]?.content);
      const sentences = (parsed?.type === 'SPEAKING' ? parsed.sentences : []).map((sentence, i) => {
        const read = session?.reads[question.activityId]?.[sentence.id];
        return { id: sentence.id, label: `${question.no}.${i + 1}`, take: read?.take, score: read ? (read.result.best ?? read.result.score ?? 0) : null };
      });
      return { question, sentences, scored: sentences.flatMap((sentence) => (sentence.score === null ? [] : [sentence.score])) };
    });
  const takes = [...talk.flatMap((question) => session?.talks[question.activityId] ?? []), ...aloud.flatMap((item) => item.sentences.flatMap((sentence) => sentence.take ?? []))];
  const spoken = talk.filter((question) => session?.talks[question.activityId]).length + aloud.filter((item) => item.scored.length > 0).length;
  const seconds = takes.reduce((sum, take) => sum + take.seconds, 0);
  const weakest = aloud
    .flatMap((item) => item.sentences.map((sentence) => ({ ...sentence, question: item.question })))
    .filter((sentence) => sentence.score !== null && sentence.score < WORTH_RETRY)
    .sort((a, b) => (a.score ?? 0) - (b.score ?? 0))[0];
  const lastTalk: RoomQuestion | undefined = talk.filter((question) => session?.talks[question.activityId]).pop();

  return (
    <RoomShell courseId={courseId} title={title}>
      <main className="mx-auto flex w-full max-w-[1440px] flex-col gap-3 px-3.5 py-3 lg:gap-4 lg:px-7 lg:py-5">
        <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
          <div className={`lg:py-3 ${PANEL}`}>
            <h1 className="font-display text-[26px] leading-tight font-bold text-site-ink lg:text-[32px]">{spoken > 0 ? t('doneTitle', { count: spoken }) : t('doneNone')}</h1>
            <p className="num text-base text-site-text-2">
              {spoken > 0 ? `${t('doneSub')} ${t('totalTime', { time: clockText(seconds) })}` : t('doneNoneSub')}
            </p>
          </div>
          {takes.length > 0 ? (
            <p className="flex gap-3 rounded-2xl bg-site-orange-soft px-4 py-3 text-[15px] text-site-orange-ink">
              <AlertIcon className="mt-0.5 shrink-0" />
              <span>
                <b>{t('lostTitle')}</b> {t('lostText')}
              </span>
            </p>
          ) : null}
        </div>
        <div className="flex flex-col gap-3 lg:grid lg:grid-cols-[minmax(0,2fr)_minmax(0,3fr)] lg:items-start lg:gap-6">
          <div className="contents lg:flex lg:flex-col lg:gap-4">
            {aloud.length > 0 ? (
              <section className={`order-1 flex flex-col gap-3 ${PANEL}`}>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h2 className="font-display text-xl font-bold text-site-ink">{t('aloudScored')}</h2>
                  {aloud.some((item) => item.scored.length > 0) ? (
                    <span className={SMALL}>
                      <UploadIcon size={15} />
                      {t('sentNotKept')}
                    </span>
                  ) : null}
                </div>
                {aloud.map(({ question, sentences, scored }) => (
                  <div key={question.activityId} className="flex flex-col gap-3 rounded-2xl border-2 border-site-lift p-3 lg:p-4">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <h3 className="num font-display text-[17px] font-bold text-site-ink">{t('aloudName', { n: question.no })}</h3>
                      {scored.length > 0 ? (
                        <p className="num flex items-center gap-2">
                          <span className="font-display font-bold text-site-ink">
                            <span className="text-[28px]">{Math.round(scored.reduce((sum, value) => sum + value, 0) / scored.length)}</span>/100
                          </span>
                          <span className="rounded-lg bg-site-cyan-soft px-2.5 py-1 font-display text-[13px] font-bold text-site-cyan-ink">{t('estimate')}</span>
                        </p>
                      ) : (
                        <span className={SMALL}>{t('noScore')}</span>
                      )}
                    </div>
                    <ul className="num grid grid-cols-2 gap-1.5 sm:grid-cols-4">
                      {sentences.map((sentence) => (
                        <li key={sentence.id} className={`rounded-xl px-2 py-1.5 text-center text-sm font-semibold ${sentence.score === null ? 'bg-site-paper-2 text-site-text-2' : CHIP[bandOf(sentence.score)]}`}>
                          {sentence.label}: {sentence.score ?? t('unread')}
                        </li>
                      ))}
                    </ul>
                    {scored.length > 0 ? (
                      <div className="flex flex-col gap-2 lg:flex-row lg:items-center lg:gap-3">
                        <ReplayButton urls={sentences.flatMap((sentence) => sentence.take?.url ?? [])} label={t('replay')} />
                        <p className="text-sm text-site-text-2">{t('average', { count: scored.length })}</p>
                      </div>
                    ) : null}
                  </div>
                ))}
              </section>
            ) : null}
            <section className={`order-3 flex flex-col gap-3 ${PANEL}`}>
              <h2 className="font-display text-xl font-bold text-site-ink">{t('practiseMore')}</h2>
              {weakest || lastTalk ? (
                <ul className="num flex flex-col gap-2 text-base text-site-text">
                  {weakest ? (
                    <li className="flex gap-2">
                      <TargetIcon size={18} className="mt-1 shrink-0" />
                      {t('retrySentence', { label: weakest.label, score: weakest.score ?? 0 })}
                    </li>
                  ) : null}
                  {lastTalk ? (
                    <li className="flex gap-2">
                      <TargetIcon size={18} className="mt-1 shrink-0" />
                      {t('relisten', { n: lastTalk.no, question: t(`checks.${checkSetOf(lastTalk.kind)}.q1`, { count: 4 }) })}
                    </li>
                  ) : null}
                </ul>
              ) : null}
              {stats.xp > 0 || stats.streak !== null ? (
                <p className="num font-display text-[15px] font-bold text-site-ink">
                  {[stats.xp > 0 ? t('xpGained', { xp: stats.xp }) : null, stats.streak !== null ? `${tc('streak')}: ${tc('days', { count: stats.streak })}` : null].filter(Boolean).join(' · ')}
                </p>
              ) : null}
              {stats.chests.map((chest) => (
                <ChestOpenCard key={chest.moduleId} moduleId={chest.moduleId} energy={chest.energy} />
              ))}
              <div className="flex flex-col gap-2 lg:flex-row lg:flex-wrap">
                {weakest ? (
                  <button type="button" onClick={() => session?.goTo(weakest.question.index, weakest.id)} className={BTN_ORANGE}>
                    <MicIcon />
                    {t('rereadSentence', { label: weakest.label })}
                  </button>
                ) : null}
                <Link href="/practice/speaking" className={weakest ? PLAIN : BTN_ORANGE}>
                  {t('toPractice')}
                </Link>
                {next ? (
                  <Link href={lessonHref(courseId, next)} className={PLAIN}>
                    {tc('next')}
                    <ArrowRightIcon size={20} />
                  </Link>
                ) : null}
              </div>
            </section>
          </div>
          {talk.length > 0 ? (
            <section className={`order-2 flex flex-col gap-3 ${PANEL}`}>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="font-display text-xl font-bold text-site-ink">{t('freeTalk')}</h2>
                <span className={SMALL}>
                  {canAsk ? <UploadIcon size={15} /> : <LockIcon size={15} />}
                  {canAsk ? t('sendOnAsk') : t('localOnly')}
                </span>
              </div>
              <p className="text-[15px] text-site-text-2">{canAsk ? t('teacherNoneAsk') : t('teacherNone')}</p>
              <ul className="lg:grid lg:grid-cols-[repeat(auto-fill,minmax(220px,1fr))] lg:gap-3">
                {talk.map((question) => {
                  const take = session?.talks[question.activityId];
                  return (
                    <li key={question.activityId} className="flex items-center justify-between gap-3 border-b border-site-lift py-2.5 lg:flex-col lg:items-stretch lg:rounded-2xl lg:border-2 lg:p-4">
                      <div className="min-w-0">
                        <h3 className="num font-display text-[17px] font-bold text-site-ink">{t('questionName', { n: question.no })}</h3>
                        <p className="text-sm text-site-text-2">{t(`partName.${question.kind}`)}</p>
                        <p className="mt-1 flex items-start gap-1.5 text-sm text-site-text lg:mt-3">
                          <MicIcon size={16} />
                          {!take ? t('notRecorded') : !canAsk ? t('recordedNoScore') : session?.graded[question.activityId] === take.url ? t('aiGraded') : t('recordedOnly')}
                        </p>
                      </div>
                      {take ? (
                        <ReplayButton
                          urls={[take.url]}
                          className="shrink-0"
                          label={
                            <span className="num">
                              <span className="max-lg:sr-only">{t('replay')} · </span>
                              {clockText(take.seconds)}
                            </span>
                          }
                        />
                      ) : (
                        <button type="button" onClick={() => session?.goTo(question.index)} className={`${PLAIN} min-h-11 shrink-0 text-[15px]`}>
                          {t('speakIt')}
                        </button>
                      )}
                    </li>
                  );
                })}
              </ul>
            </section>
          ) : null}
        </div>
      </main>
    </RoomShell>
  );
}
