'use client';

import { useTranslations } from 'next-intl';
import { useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { ACTIVITY_TYPES, type ActivityTypeKey } from '../activityTypes';
import { CheckIcon, ChevronIcon, MapIcon } from './icons';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site (AGENTS.md, mục Giao diện) */

/**
 * "Trong mỗi bài có gì" (/worlds): chọn một dạng bài ở danh sách, bên cạnh là màn làm bài thu nhỏ dựng bằng HTML theo các
 * frame V1-05 tới V1-16 của Figma v3 (thanh tiến độ, thẻ câu hỏi, dải phản hồi có robot Moov). Trắc nghiệm chọn được thật
 * (đáp án đúng có sẵn trong trang vì đây là bài mẫu, không phải bài của học sinh) và thẻ từ lật được; các dạng khác hiện
 * trạng thái đã làm đúng. Danh sách là tablist theo mẫu ARIA: mũi tên, Home, End chuyển dạng bài. Chữ giao diện ở
 * `site.worlds.demo`; bài mẫu là từ vựng tiếng Anh nên viết thẳng trong code.
 */
export function ActivityTypes() {
  const t = useTranslations('site.worlds');
  const [active, setActive] = useState<ActivityTypeKey>('mcq');
  const tabs = useRef<Partial<Record<ActivityTypeKey, HTMLButtonElement | null>>>({});
  const text = (key: ActivityTypeKey) => ({ title: t(`${key}Title`), body: t(`${key}Body`) });

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    const index = ACTIVITY_TYPES.indexOf(active);
    const last = ACTIVITY_TYPES.length - 1;
    const next =
      event.key === 'ArrowRight' || event.key === 'ArrowDown' ? (index === last ? 0 : index + 1)
      : event.key === 'ArrowLeft' || event.key === 'ArrowUp' ? (index === 0 ? last : index - 1)
      : event.key === 'Home' ? 0
      : event.key === 'End' ? last
      : null;
    if (next === null) return;
    event.preventDefault();
    const key = ACTIVITY_TYPES[next];
    setActive(key);
    tabs.current[key]?.focus();
  }

  return (
    // grid-cols-1: cột ngầm định giãn theo dòng không xuống hàng trong màn làm bài, làm cả trang cuộn ngang.
    <div className="mt-8 grid grid-cols-1 gap-6 md:mt-12 lg:grid-cols-[280px_1fr] lg:gap-10">
      <div
        role="tablist"
        aria-label={t('typesLabel')}
        aria-orientation="vertical"
        onKeyDown={onKeyDown}
        className="-mr-4 flex gap-2 overflow-x-auto pr-4 pb-2 [scrollbar-width:none] sm:-mr-8 sm:pr-8 lg:mr-0 lg:flex-col lg:overflow-visible lg:pr-0 lg:pb-0 [&::-webkit-scrollbar]:hidden"
      >
        {ACTIVITY_TYPES.map((key, index) => {
          const selected = key === active;
          return (
            <button
              key={key}
              ref={(el) => {
                tabs.current[key] = el;
              }}
              type="button"
              role="tab"
              id={`activity-tab-${key}`}
              aria-selected={selected}
              aria-controls={`activity-panel-${key}`}
              tabIndex={selected ? 0 : -1}
              onClick={() => setActive(key)}
              className={`flex min-h-12 shrink-0 touch-manipulation items-center gap-3 rounded-2xl px-3 py-2 text-left font-display text-[15px] font-bold whitespace-nowrap transition-[background-color,color,transform] duration-150 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy active:translate-y-px lg:text-base ${
                selected ? 'bg-site-night text-white shadow-[0_4px_0_#050f26]' : 'bg-site-paper-2 text-site-text-2 hover:bg-site-lift'
              }`}
            >
              <span aria-hidden="true" className={`grid size-8 shrink-0 place-items-center rounded-[10px] text-sm font-extrabold ${selected ? 'bg-site-orange text-site-night' : 'bg-white text-site-muted'}`}>
                {index + 1}
              </span>
              {text(key).title}
            </button>
          );
        })}
      </div>
      {ACTIVITY_TYPES.map((key, index) => (
        <div key={key} role="tabpanel" id={`activity-panel-${key}`} aria-labelledby={`activity-tab-${key}`} hidden={key !== active}>
          <h3 className="font-display text-2xl leading-[1.2] font-extrabold">{text(key).title}</h3>
          <p className="mt-2 max-w-[640px] text-base leading-[1.6] text-site-text-2">{text(key).body}</p>
          <div className="mt-5">{key === active ? <LessonScreen kind={key} index={index} title={text(key).title} /> : null}</div>
        </div>
      ))}
    </div>
  );
}

/* Ô đáp án theo `.opt` của bộ game kit v3: viền dày, gờ dưới 4px. */
const OPT = 'flex min-h-12 items-center gap-2.5 rounded-2xl border-[3px] border-b-[5px] px-3 py-2 font-display text-[15px] font-bold md:text-base';
const OPT_IDLE = `${OPT} border-[#d8e5f2] bg-white text-site-text`;
const OPT_OK = `${OPT} border-[#22a55b] bg-[#e8f8ee] text-[#0f5132]`;
const OPT_PICK = `${OPT} border-[#50cddf] bg-[#e6f8fb] text-site-text`;

function Letter({ children, tone = 'idle' }: { children: ReactNode; tone?: 'idle' | 'ok' | 'pick' }) {
  const colors = tone === 'ok' ? 'bg-[#22a55b] text-white border-transparent' : tone === 'pick' ? 'bg-[#50cddf] text-white border-transparent' : 'border-[#d8e5f2] text-site-muted';
  return <span className={`grid size-7 shrink-0 place-items-center rounded-[10px] border-2 text-[13px] font-extrabold ${colors}`}>{children}</span>;
}

/** Khung màn làm bài: thanh trên (bản đồ, tiến độ, năng lượng), thẻ câu hỏi, dải dưới (phản hồi hoặc nút). */
function LessonScreen({ kind, index, title }: { kind: ActivityTypeKey; index: number; title: string }) {
  const t = useTranslations('site.worlds');
  const d = useTranslations('site.worlds.demo');
  const total = ACTIVITY_TYPES.length;
  const exam = kind === 'exam';

  return (
    <div data-ui className="overflow-hidden rounded-[26px] bg-[#eef4fb]">
      {exam ? (
        <div className="flex items-center justify-between gap-3 bg-site-night px-4 py-3 text-white md:px-6">
          <div>
            <p className="font-display text-[15px] font-extrabold md:text-lg">{d('examTitle')}</p>
            <p className="text-[13px] text-site-sky-text">{d('examPart')}</p>
          </div>
          <span className="rounded-xl bg-white px-3 py-1.5 font-display text-[15px] font-extrabold text-site-text tabular-nums md:text-lg">{t('examTime')}</span>
        </div>
      ) : (
        <div className="flex items-center gap-3 bg-white px-4 py-3 md:px-6">
          <span aria-hidden="true" className="hidden h-10 items-center gap-1.5 rounded-xl border-2 border-site-line px-3 font-display text-sm font-bold text-site-navy sm:flex">
            <MapIcon size={16} />
            {d('map')}
          </span>
          <div className="min-w-0 flex-1">
            <p className="truncate text-[13px] font-medium text-site-muted">{d('crumb')}</p>
            <span aria-hidden="true" className="mt-1.5 block h-3 overflow-hidden rounded-full bg-[#dbe6f2]">
              <span className="block h-full rounded-full bg-site-cyan transition-[width] duration-500" style={{ width: `${((index + 1) / total) * 100}%` }} />
            </span>
            <p className="mt-1.5 font-display text-[13px] font-bold text-site-text">
              {d('step', { n: index + 1, total })} · {title}
            </p>
          </div>
          <img src="/site/icon-energy.webp" alt="" width={96} height={95} className="size-9 shrink-0 md:size-11" />
        </div>
      )}
      <div className="p-3 md:p-5">
        <Exercise kind={kind} index={index} total={total} />
      </div>
    </div>
  );
}

function Card({ prompt, question, count, children }: { prompt: string; question: string; count: string; children: ReactNode }) {
  return (
    <div className="rounded-[22px] bg-white p-4 md:p-6">
      <div className="flex items-start justify-between gap-3">
        <div>
          <p className="text-[13px] font-semibold text-site-muted">{prompt}</p>
          <p className="mt-1 font-display text-xl leading-[1.25] font-extrabold md:text-2xl">{question}</p>
        </div>
        <span className="shrink-0 rounded-full bg-site-paper-2 px-3 py-1.5 font-display text-[13px] font-bold text-site-text-2">{count}</span>
      </div>
      <div className="mt-5">{children}</div>
    </div>
  );
}

/** Dải phản hồi dưới thẻ: robot Moov và lời nhắn, như dải kết quả của V1-07, V1-08. */
function Feedback({ tone, title, note, action, mascot }: { tone: 'ok' | 'bad' | 'hint'; title: string; note: string; action?: ReactNode; mascot: string }) {
  const colors = tone === 'ok' ? 'bg-[#e8f8ee] text-[#0f5132]' : tone === 'bad' ? 'bg-[#fdecec] text-[#9b1c1c]' : 'bg-white text-site-text';
  return (
    <div className={`mt-3 flex items-center gap-3 rounded-[22px] px-4 py-3 md:gap-4 md:px-6 ${colors}`} aria-live="polite">
      <img src={mascot} alt="" width={123} height={220} className="h-16 w-auto shrink-0 md:h-20" />
      <div className="min-w-0 flex-1">
        <p className="font-display text-lg leading-[1.2] font-extrabold md:text-xl">{title}</p>
        <p className="mt-0.5 text-sm leading-[1.4] opacity-90">{note}</p>
      </div>
      {action}
    </div>
  );
}

function NextButton({ label, tone = 'ok' }: { label: string; tone?: 'ok' | 'orange' }) {
  return (
    <span aria-hidden="true" className={`ml-auto hidden h-11 shrink-0 items-center rounded-xl px-5 font-display text-[15px] font-extrabold sm:flex ${tone === 'ok' ? 'bg-[#22a55b] text-white shadow-[0_4px_0_#167a40]' : 'bg-site-orange text-site-night shadow-[0_4px_0_var(--site-orange-edge)]'}`}>
      {label}
    </span>
  );
}

const ISLANDS = [
  { img: 'island-language', name: 'Book island' },
  { img: 'island-life', name: 'Market street' },
  { img: 'island-math', name: 'Crystal lab' },
  { img: 'island-coding', name: 'Gear forest' },
] as const;
const MCQ_ANSWER = 1;
const EXAM_QUESTIONS = [
  { q: 'Where did they go?', options: ['the park', 'the market'], chosen: 1 },
  { q: 'What did they want?', options: ['apples', 'cakes'], chosen: 0 },
];

/** Trắc nghiệm nghe và chọn hình (V1-06): chọn được thật, sai thì robot buồn và mời thử lại. */
function McqExercise({ count }: { count: string }) {
  const d = useTranslations('site.worlds.demo');
  const [picked, setPicked] = useState<number | null>(null);
  const done = picked === MCQ_ANSWER;

  return (
    <>
      <Card prompt={d('mcqPrompt')} question={d('mcqQ')} count={count}>
        <span aria-hidden="true" className="mb-4 inline-flex h-10 items-center gap-2 rounded-xl bg-site-cyan px-4 font-display text-[15px] font-extrabold text-site-night shadow-[0_4px_0_#1b9fb4]">
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round">
            <path d="M11 5 6 9H2v6h4l5 4V5z" />
            <path d="M15.5 8.5a5 5 0 0 1 0 7" />
          </svg>
          {d('listen')}
        </span>
        <div className="grid grid-cols-2 gap-2.5 md:grid-cols-4 md:gap-3">
          {ISLANDS.map((island, index) => {
            const state = picked === index ? (index === MCQ_ANSWER ? 'ok' : 'pick') : 'idle';
            return (
              <button
                key={island.img}
                type="button"
                aria-pressed={picked === index}
                onClick={() => setPicked(index)}
                className={`flex touch-manipulation flex-col rounded-[18px] border-[3px] border-b-[5px] p-2 transition-[border-color,background-color,transform] duration-150 hover:-translate-y-0.5 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${
                  state === 'ok' ? 'border-[#22a55b] bg-[#e8f8ee]' : state === 'pick' ? 'border-[#e05252] bg-[#fdecec]' : 'border-[#d8e5f2] bg-white'
                }`}
              >
                <span className="grid aspect-square w-full place-items-center overflow-hidden rounded-xl bg-[#eef6fd]">
                  <img src={`/site/${island.img}.webp`} alt="" width={316} height={320} className="size-[85%] object-contain" />
                </span>
                <span className="mt-2 flex items-center justify-center gap-2 font-display text-sm font-bold text-site-text md:text-[15px]">
                  <Letter tone={state === 'ok' ? 'ok' : 'idle'}>{String.fromCharCode(65 + index)}</Letter>
                  {island.name}
                </span>
              </button>
            );
          })}
        </div>
      </Card>
      {picked === null ? (
        <Feedback tone="hint" title={d('tryHint')} note={d('mcqQ')} mascot="/site/mascot-hint.webp" />
      ) : done ? (
        <Feedback tone="ok" title={d('correct')} note={d('correctNote')} mascot="/site/mascot-celebrate.webp" action={<NextButton label={d('next')} />} />
      ) : (
        <Feedback tone="bad" title={d('wrong')} note={d('wrongNote')} mascot="/site/mascot-sad.webp" />
      )}
    </>
  );
}

/** Thẻ từ (V1-05): chạm để lật, mặt sau là nghĩa. */
function FlashcardExercise() {
  const d = useTranslations('site.worlds.demo');
  const [flipped, setFlipped] = useState(false);

  return (
    <>
      <div className="relative mx-auto max-w-[420px] py-3">
        <span aria-hidden="true" className="absolute inset-x-6 inset-y-5 -rotate-3 rounded-[26px] bg-[#fde3cf]" />
        <span aria-hidden="true" className="absolute inset-x-6 inset-y-5 rotate-3 rounded-[26px] bg-[#d6f3ea]" />
        <button
          type="button"
          aria-pressed={flipped}
          onClick={() => setFlipped((value) => !value)}
          className="relative block w-full touch-manipulation overflow-hidden rounded-[26px] border-b-[6px] border-[#d8e5f2] bg-white text-center transition-transform duration-200 hover:-translate-y-0.5 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
        >
          {flipped ? (
            <span className="flex min-h-[260px] flex-col items-center justify-center gap-2 px-6 py-8">
              <span className="font-display text-3xl font-extrabold text-site-navy">{d('flashMeaning')}</span>
              <span className="rounded-xl bg-site-paper-2 px-3 py-1.5 text-[15px] font-semibold text-site-text-2">I eat an apple every day.</span>
              <span className="mt-2 text-[13px] font-bold text-[#1b9fb4]">{d('flashBack')}</span>
            </span>
          ) : (
            <span className="block">
              <span className="grid h-[150px] place-items-center bg-[#e6f4fd]">
                <img src="/site/island-life.webp" alt="" width={316} height={320} className="h-[130px] w-auto" />
              </span>
              <span className="block px-6 pt-3 pb-5">
                <span className="block font-display text-4xl font-extrabold text-site-text">apple</span>
                <span className="mt-1 block text-base text-site-muted">/ˈæp.əl/</span>
                <span className="mt-2 block text-[13px] font-bold text-[#1b9fb4]">{d('flashFlip')}</span>
              </span>
            </span>
          )}
        </button>
      </div>
      <div className="mt-3 flex items-center justify-between gap-3 rounded-[22px] bg-white px-4 py-3 md:px-6">
        <p className="font-display text-sm font-bold text-site-text-2">{d('flashCount', { n: 3, total: 8 })}</p>
        <div aria-hidden="true" className="flex gap-2">
          <span className="flex h-11 items-center rounded-xl border-2 border-site-line px-4 font-display text-sm font-extrabold text-site-text-2">{d('flashAgain')}</span>
          <span className="flex h-11 items-center gap-1.5 rounded-xl bg-[#22a55b] px-4 font-display text-sm font-extrabold text-white shadow-[0_4px_0_#167a40]">
            <CheckIcon size={16} />
            {d('flashKnown')}
          </span>
        </div>
      </div>
    </>
  );
}

/** Các dạng còn lại: trạng thái đã làm đúng, như các frame "nộp đúng" của Figma. Chỉ là hình minh hoạ. */
function Exercise({ kind, index, total }: { kind: ActivityTypeKey; index: number; total: number }) {
  const d = useTranslations('site.worlds.demo');
  const count = d('question', { n: index + 1, total });
  const ok = <Feedback tone="ok" title={d('correct')} note={d('correctNote')} mascot="/site/mascot-celebrate.webp" action={<NextButton label={d('next')} />} />;

  switch (kind) {
    case 'mcq':
      return <McqExercise count={count} />;
    case 'flashcard':
      return <FlashcardExercise />;
    case 'fill':
      return (
        <div aria-hidden="true">
          <Card prompt={d('fillPrompt')} question={d('fillQ')} count={count}>
            <p className="flex flex-wrap items-center gap-x-3 gap-y-3 font-display text-2xl font-bold text-site-text md:text-3xl">
              I
              <span className="inline-flex h-14 min-w-28 items-center justify-center rounded-2xl border-[3px] border-b-[5px] border-[#22a55b] bg-[#e8f8ee] px-4 text-[#0f5132]">have</span>
              a pet cat.
            </p>
            <p className="mt-4 flex flex-wrap gap-2">
              {['have', 'has', 'having'].map((word, i) => (
                <span key={word} className={i === 0 ? OPT_OK : `${OPT_IDLE} opacity-60`}>
                  {word}
                </span>
              ))}
            </p>
          </Card>
          {ok}
        </div>
      );
    case 'match':
      return (
        <div aria-hidden="true">
          <Card prompt={d('matchPrompt')} question={d('matchQ')} count={count}>
            <div className="flex flex-col gap-2.5">
              {[['monkey', 'con khỉ'], ['parrot', 'con vẹt'], ['waterfall', 'thác nước']].map(([left, right]) => (
                <div key={left} className="grid grid-cols-[1fr_32px_1fr] items-center sm:grid-cols-[1fr_72px_1fr]">
                  <span className={OPT_OK}>{left}</span>
                  <span className="relative h-1 rounded-full bg-[#22a55b]">
                    <span className="absolute top-1/2 -left-1 size-3 -translate-y-1/2 rounded-full bg-[#22a55b]" />
                    <span className="absolute top-1/2 -right-1 size-3 -translate-y-1/2 rounded-full bg-[#22a55b]" />
                  </span>
                  <span className={OPT_OK}>{right}</span>
                </div>
              ))}
            </div>
          </Card>
          {ok}
        </div>
      );
    case 'order':
      return (
        <div aria-hidden="true">
          <Card prompt={d('orderPrompt')} question={d('orderQ')} count={count}>
            <div className="grid gap-4 md:grid-cols-[1fr_220px]">
              <ol className="flex flex-col gap-2">
                {['My sister', 'has a red', 'bike.'].map((part, i) => (
                  <li key={part} className={`${i === 1 ? `${OPT_PICK} md:translate-x-2` : OPT_IDLE} justify-between`}>
                    <span className="flex items-center gap-2.5">
                      <Letter tone={i === 1 ? 'pick' : 'idle'}>{i + 1}</Letter>
                      {part}
                    </span>
                    <span className="flex gap-1.5 text-site-navy">
                      <span className="grid size-8 place-items-center rounded-lg border-2 border-site-line bg-white">
                        <ChevronIcon dir="left" size={16} stroke={2.5} className="rotate-90" />
                      </span>
                      <span className="grid size-8 place-items-center rounded-lg border-2 border-site-line bg-white">
                        <ChevronIcon dir="right" size={16} stroke={2.5} className="rotate-90" />
                      </span>
                    </span>
                  </li>
                ))}
              </ol>
              <div className="flex items-end justify-between gap-2 rounded-2xl border-2 border-[#fcd9bd] bg-[#fff6ee] p-4">
                <div>
                  <p className="text-[13px] font-semibold text-[#9a3c0a]">{d('orderYours')}</p>
                  <p className="mt-1 font-display text-lg leading-[1.3] font-extrabold">My sister has a red bike.</p>
                </div>
                <img src="/site/mascot-hint.webp" alt="" width={123} height={220} className="hidden h-24 w-auto md:block" />
              </div>
            </div>
          </Card>
          {ok}
        </div>
      );
    case 'numeric':
      return (
        <div aria-hidden="true">
          <Card prompt={d('numericPrompt')} question={d('numericQ')} count={count}>
            <div className="flex flex-wrap items-center gap-6">
              <p className="flex items-center gap-3 font-display text-4xl font-extrabold text-site-text md:text-5xl">
                12 + 8 =
                <span className="grid h-16 min-w-24 place-items-center rounded-2xl border-[3px] border-b-[5px] border-[#22a55b] bg-[#e8f8ee] px-4 text-[#0f5132] md:h-20">20</span>
              </p>
              <img src="/site/island-math.webp" alt="" width={320} height={315} className="ml-auto hidden h-28 w-auto sm:block" />
            </div>
          </Card>
          {ok}
        </div>
      );
    case 'dialogue':
      return (
        <div aria-hidden="true">
          <Card prompt={d('dialoguePrompt')} question={d('dialogueQ')} count={count}>
            <div className="flex flex-col gap-3">
              <div className="flex items-end gap-2.5">
                <img src="/site/avatar-1.webp" alt="" width={120} height={120} className="size-11 shrink-0 rounded-full md:size-12" />
                <div>
                  <p className="mb-1 text-xs font-semibold text-site-muted">{d('dialogueWho')}</p>
                  <p className="rounded-2xl rounded-bl-sm bg-[#e6f4fd] px-4 py-2.5 font-display text-[15px] font-bold text-site-text md:text-base">Good morning! What would you like?</p>
                </div>
              </div>
              <div className="flex items-end justify-end gap-2.5">
                <div className="text-right">
                  <p className="mb-1 text-xs font-semibold text-site-muted">{d('dialogueMe')}</p>
                  <p className="rounded-2xl rounded-br-sm bg-[#fff1e6] px-4 py-2.5 font-display text-[15px] font-bold text-site-text md:text-base">Two cupcakes, please.</p>
                </div>
                <img src="/site/avatar-2.webp" alt="" width={120} height={120} className="size-11 shrink-0 rounded-full md:size-12" />
              </div>
              <div className="mt-1 grid gap-2 sm:grid-cols-3">
                {['Yes, I am.', 'Two cupcakes, please.', 'It’s two o’clock.'].map((reply, i) => (
                  <span key={reply} className={i === 1 ? OPT_OK : `${OPT_IDLE} opacity-60`}>
                    <Letter tone={i === 1 ? 'ok' : 'idle'}>{String.fromCharCode(65 + i)}</Letter>
                    {reply}
                  </span>
                ))}
              </div>
            </div>
          </Card>
          {ok}
        </div>
      );
    case 'exam':
      return (
        <div aria-hidden="true">
          <div className="grid gap-3 md:grid-cols-[5fr_7fr]">
            <div className="rounded-[22px] bg-white p-4 md:p-5">
              <p className="text-[13px] font-semibold text-site-muted">Part 2</p>
              <p className="mt-1 font-display text-lg font-extrabold">A trip to the market</p>
              <div className="mt-3 flex gap-3">
                <img src="/site/island-life.webp" alt="" width={316} height={320} className="size-20 shrink-0 rounded-xl bg-[#eef6fd] object-contain p-1" />
                <p className="text-sm leading-[1.55] text-site-text-2">Last Saturday, Vicky and her grandpa went to the market on the hill to buy apples.</p>
              </div>
            </div>
            <div className="flex flex-col gap-2 rounded-[22px] bg-white p-4 md:p-5">
              {EXAM_QUESTIONS.map((item) => (
                <div key={item.q} className="rounded-2xl border-2 border-site-line p-3">
                  <p className="font-display text-[15px] font-bold">{item.q}</p>
                  <p className="mt-2 flex flex-wrap gap-2">
                    {item.options.map((option, i) => (
                      <span key={option} className={`flex h-9 items-center gap-2 rounded-xl border-2 px-3 text-sm font-bold ${i === item.chosen ? 'border-site-cyan bg-[#e6f8fb]' : 'border-site-line'}`}>
                        <span className={`size-3.5 rounded-full border-2 ${i === item.chosen ? 'border-[#1b9fb4] bg-[#1b9fb4]' : 'border-site-line-2'}`} />
                        {option}
                      </span>
                    ))}
                  </p>
                </div>
              ))}
            </div>
          </div>
          <div className="mt-3 flex items-center gap-2 overflow-hidden rounded-[22px] bg-site-night px-4 py-3">
            <span className="mr-1 shrink-0 text-[13px] font-bold text-white">{d('examQuestions')}</span>
            {Array.from({ length: 8 }, (_, i) => (
              <span key={i} className={`grid size-8 shrink-0 place-items-center rounded-lg text-[13px] font-bold ${i < 5 ? 'bg-white text-site-night' : 'border-2 border-white/30 text-white'}`}>
                {i + 1}
              </span>
            ))}
            <NextButton label={d('examSubmit')} tone="orange" />
          </div>
        </div>
      );
  }
}
