'use client';

import { useTranslations } from 'next-intl';
import { useState, type ComponentProps } from 'react';
import { ActivityRunner, type AttemptSummary } from '@/features/activities/ActivityRunner';
import { LockIcon, RecordIcon, UploadIcon } from '@/features/activities/talk/icons';
import type { Room, RoomQuestion } from '@/features/activities/talk/parts';
import { SpeakingSessionProvider, useSpeakingSession } from '@/features/activities/talk/session';
import type { components } from '@/shared/api/schema';
import { talkGradingOn, useAiSpeaking, useAiStatus } from '../ai/ai';
import { ArrowLeftIcon, CheckIcon } from '../hub/icons';
import { FOCUS } from '../hub/styles';
import type { SessionStats } from '../lesson/LessonComplete';
import { SelectionLookup } from '../lookup/SelectionLookup';
import type { MapLesson } from '../map/model';
import { PANEL, RoomShell, Tag } from './chrome';
import { MicCheck, micChecked } from './MicCheck';
import { SpeakingResult } from './SpeakingResult';

type LessonView = components['schemas']['LessonView'];

type Props = {
  courseId: string;
  lessonId: string;
  lesson: LessonView;
  room: Room;
  /** Bài tập đang làm; bằng số bài là đã xong, hiện màn kết thúc. */
  index: number;
  setIndex: (index: number) => void;
  onNext: () => void;
  onResult: (summary: AttemptSummary) => void;
  stats: SessionStats;
  next: MapLesson | null;
};

/**
 * Phòng nói của một đề nói (bài học có câu nói tự do; Nhóm 15, mockup v9 màn 81): thử micro một lần, rồi từng câu với thanh tiến độ theo phần của đề, cuối cùng là màn kết thúc. Cách nộp bài vẫn là
 * `ActivityRunner` như mọi bài học; chỉ khung bày khác.
 */
export function SpeakingRoom(props: Props) {
  return (
    <SpeakingSessionProvider courseId={props.courseId} room={props.room} goTo={props.setIndex}>
      <Screens {...props} />
    </SpeakingSessionProvider>
  );
}

function Screens(props: Props) {
  const { courseId, lesson, room, index, setIndex } = props;
  const [checked, setChecked] = useState(micChecked);
  const total = lesson.activities?.length ?? 0;
  const finished = index >= total;
  // Đã xem màn kết thúc một lần mà quay lại làm câu nào thì có nút về thẳng đó.
  const [seenResult, setSeenResult] = useState(false);
  if (finished && !seenResult) setSeenResult(true);
  if (finished) {
    return <SpeakingResult courseId={courseId} title={lesson.title ?? ''} activities={lesson.activities ?? []} room={room} stats={props.stats} next={props.next} />;
  }
  if (!checked) return <MicCheck courseId={courseId} title={lesson.title ?? ''} room={room} onDone={() => setChecked(true)} />;
  return <Question {...props} onResultView={seenResult ? () => setIndex(total) : null} />;
}

function Question({ courseId, lessonId, lesson, room, index, setIndex, onNext, onResult, onResultView }: Props & { onResultView: (() => void) | null }) {
  const t = useTranslations('student.speakingRoom');
  const session = useSpeakingSession();
  const ai = useAiStatus().data;
  const activities = lesson.activities ?? [];
  const current = activities[index];
  const question = room.questions.find((item) => item.activityId === current?.id);
  // Câu nói tự do có nút "AI chấm bài nói" thì bản ghi có thể được gửi đi: không treo nhãn "chỉ ở máy em".
  const talkAi = useAiSpeaking(courseId, current?.id ?? '', question?.type === 'TALK' && talkGradingOn(ai, room.system)).state.data;
  if (!current?.id) return null;
  const system = t(`system.${room.system}`);
  const part = question ? t(`partName.${question.kind}`) : null;
  const count = question ? t('questionOf', { n: question.no, total: room.questions.length }) : null;
  // Câu đọc to chỉ gửi âm thanh đi khi Moov AI chấm được; không chấm thì không nói là gửi.
  const graded = !!ai?.pronunciationEnabled && !!ai.parentAllowed;
  const gradable = question?.type === 'TALK' && !!talkAi?.available;
  const talkTag = (
    <Tag icon={gradable ? <UploadIcon size={16} /> : <LockIcon size={16} />}>
      <span className="lg:hidden">{gradable ? t('sendOnAskShort') : t('localOnlyShort')}</span>
      <span className="hidden lg:inline">{gradable ? t('sendOnAsk') : t('localOnly')}</span>
    </Tag>
  );
  const tag = session?.recording ? (
    <>
      <span className="lg:hidden">
        <Tag icon={<RecordIcon size={16} />} tone="bg-site-red-ink text-white">
          {t('recording')}
        </Tag>
      </span>
      <span className="hidden lg:inline">{talkTag}</span>
    </>
  ) : question?.type === 'TALK' ? (
    talkTag
  ) : question && graded ? (
    <Tag icon={<UploadIcon size={16} />}>{t('sentForGrading')}</Tag>
  ) : null;
  const ielts = room.system === 'IELTS';
  const title = question ? (
    <>
      <span className="lg:hidden">{ielts ? `IELTS · ${t(`ieltsPart.${question.kind}`)}` : `${system} · ${count}`}</span>
      <span className="hidden lg:inline">{`${system} · ${part} · ${count}`}</span>
    </>
  ) : (
    (lesson.title ?? '')
  );
  const speaking = current.type === 'TALK' || current.type === 'SPEAKING';
  const runner = (
    <ActivityRunner
      key={current.id}
      courseId={courseId}
      lessonId={lessonId}
      activity={current as ComponentProps<typeof ActivityRunner>['activity']}
      isLast={index === activities.length - 1}
      onNext={onNext}
      onResult={onResult}
      language={lesson.language}
    />
  );
  const iconButton = `flex h-12 min-w-12 shrink-0 items-center justify-center rounded-2xl bg-white px-3 font-display text-sm font-bold text-site-ink shadow-[0_3px_0_var(--site-lift)] ${FOCUS}`;
  return (
    <RoomShell
      courseId={courseId}
      title={title}
      subtitle={ielts ? count : part}
      tag={tag}
      back={
        <>
          {index > 0 ? (
            // Điện thoại: chữ thay cho mũi tên, để không lẫn với nút Thoát ngay bên cạnh.
            <button type="button" onClick={() => setIndex(index - 1)} className={iconButton}>
              <span className="hidden lg:mr-1.5 lg:inline">
                <ArrowLeftIcon size={18} />
              </span>
              {t('previous')}
            </button>
          ) : null}
          {onResultView ? (
            <button type="button" onClick={onResultView} className={iconButton}>
              {t('result')}
            </button>
          ) : null}
        </>
      }
    >
      <Steps room={room} activities={activities} current={question ?? null} />
      <main data-lookup-scope className="mx-auto w-full max-w-[1440px] flex-1 px-3.5 pt-3 pb-[calc(var(--action-bar,0px)+1rem)] lg:px-7 lg:pt-4">
        <section aria-labelledby="activity-title" className={speaking ? undefined : `mx-auto max-w-[920px] ${PANEL}`}>
          <h1 className="sr-only">{lesson.title}</h1>
          <h2 id="activity-title" className={speaking ? 'sr-only' : 'mb-5 font-display text-[22px] leading-tight font-bold text-site-ink lg:text-[28px]'}>
            {current.title}
          </h2>
          {runner}
        </section>
      </main>
      <SelectionLookup />
    </RoomShell>
  );
}

/** Thanh tiến độ của đề: IELTS theo ba phần, TOEIC theo từng câu có tên nhóm (máy tính), Cambridge theo tên phần. Bấm để sang câu khác. */
function Steps({ room, activities, current }: { room: Room; activities: readonly { id?: string; done?: boolean }[]; current: RoomQuestion | null }) {
  const t = useTranslations('student.speakingRoom');
  const session = useSpeakingSession();
  const done = (question: RoomQuestion) => !!(question.type === 'TALK' ? session?.talks[question.activityId] : session?.reads[question.activityId]) || !!activities[question.index]?.done;
  const base = `min-h-11 touch-manipulation rounded-xl px-3 font-display text-sm font-bold shadow-[0_2px_0_var(--site-lift)] ${FOCUS}`;
  if (room.system === 'TOEIC') {
    return (
      <nav aria-label={t('progress')} className="mx-auto hidden w-full max-w-[1440px] gap-3 px-7 pt-3 lg:flex">
        {room.parts.map((part) => (
          <div key={part.questions[0].activityId} className="flex flex-col items-center gap-1" style={{ flexGrow: part.questions.length, flexBasis: 0 }}>
            <ol className="flex w-full gap-1">
              {part.questions.map((question) => {
                const active = question === current;
                return (
                  <li key={question.activityId} className="flex-1">
                    <button
                      type="button"
                      aria-current={active ? 'step' : undefined}
                      aria-label={t(done(question) ? 'stepDone' : 'step', { n: question.no })}
                      onClick={() => session?.goTo(question.index)}
                      className={`num flex w-full items-center justify-center gap-1 ${base} ${active ? 'bg-site-navy text-white' : 'bg-white text-site-ink'}`}
                    >
                      {done(question) && !active ? <CheckIcon size={14} /> : null}
                      {active ? t('stepLabel', { n: question.no }) : question.no}
                    </button>
                  </li>
                );
              })}
            </ol>
            <p className="rounded-lg bg-white px-2.5 py-0.5 text-center font-display text-[13px] font-bold text-site-text-2">{t(`partName.${part.kind}`)}</p>
          </div>
        ))}
      </nav>
    );
  }
  return (
    <nav aria-label={t('progress')} className="mx-auto hidden w-full max-w-[1440px] px-7 pt-3 lg:block">
      <ol className="flex flex-wrap gap-2">
        {room.parts.map((part) => {
          const active = !!current && part.questions.includes(current);
          const complete = part.questions.every(done);
          return (
            <li key={part.questions[0].activityId}>
              <button
                type="button"
                aria-current={active ? 'step' : undefined}
                onClick={() => session?.goTo(part.questions[0].index)}
                className={`flex items-center gap-1.5 ${base} ${active ? 'bg-site-navy text-white' : 'bg-white text-site-ink'}`}
              >
                {complete && !active ? <CheckIcon size={16} /> : null}
                {complete && !active ? t(`partDone.${part.kind}`) : t(`partChip.${part.kind}`)}
              </button>
            </li>
          );
        })}
      </ol>
    </nav>
  );
}
