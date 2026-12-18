'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { isApiError } from '@/shared/api/http';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { sfx } from '../fx/sfx';
import { CheckIcon, XIcon } from '../hub/icons';
import { answerArena, type ArenaSnapshot } from './arena';
import { initialOf, orderPlayers, PlayerCard, TimerRing } from './MatchParts';
import { ShotOverlay } from './ShotOverlay';
import { SlotsAnswer } from './SlotsAnswer';

type OptionState = 'idle' | 'picked' | 'correct' | 'wrong' | 'dim';

const LETTERS = ['A', 'B', 'C', 'D'];

/**
 * Trong trận (Figma V2-12): thẻ người chơi và điểm, câu hỏi kèm đồng hồ và chuỗi đúng, bốn lựa chọn. Hai giai đoạn: QUESTION (chọn, KHÔNG có đáp án nào
 * trong dữ liệu; chỉ thấy bạn đã trả lời hay chưa) và REVEAL (đáp án đúng, ai chọn gì, ai bắn). Lựa chọn của em hiện ngay (lạc quan) rồi api xác nhận ở ảnh
 * chụp kế tiếp. Phím 1 đến 4 chọn nhanh trên máy tính.
 */
export function QuestionStage({ matchId, snapshot, receivedAt }: { matchId: string; snapshot: ArenaSnapshot; receivedAt: number }) {
  const t = useTranslations('student.arena');
  const errorText = useErrorMessage();
  const question = snapshot.question;
  const reveal = snapshot.reveal;
  const no = question?.no ?? snapshot.questionNo ?? 0;
  const open = snapshot.phase === 'QUESTION';
  const players = orderPlayers(snapshot.players ?? []);
  const me = players.find((player) => player.me);
  const maxScore = Math.max(0, ...players.map((player) => player.score ?? 0));

  const [picked, setPicked] = useState<{ no: number; id: number } | null>(null);
  const [error, setError] = useState<unknown>(null);
  const chosen = question?.myChoice ?? (picked && picked.no === no ? picked.id : null);
  const options = useMemo(() => question?.options ?? [], [question?.options]);
  // Loại câu nhiều ô (xếp thứ tự, nối cặp, điền chỗ trống) trả lời bằng `SlotsAnswer`; trắc nghiệm giữ bốn nút như trước.
  const kind = question?.kind === 'ORDER' || question?.kind === 'MATCH' || question?.kind === 'FILL' ? question.kind : null;

  const pick = useCallback(
    (id: number) => {
      if (!open || chosen !== null) return;
      sfx.tap();
      setPicked({ no, id });
      setError(null);
      answerArena(matchId, no, id).catch((failure: unknown) => {
        // Đã có câu trả lời của em ở api (bấm đúp): giữ lựa chọn, ảnh chụp kế tiếp sẽ xác nhận. Lỗi khác (trễ, câu chưa mở...): bỏ lựa chọn tạm và báo.
        if (isApiError(failure, 'ARENA_ALREADY_ANSWERED')) return;
        setPicked(null);
        setError(failure);
      });
    },
    [open, chosen, no, matchId],
  );

  useEffect(() => {
    if (!open || chosen !== null || kind) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.ctrlKey || event.metaKey || event.altKey) return;
      const index = Number(event.key) - 1;
      const option = Number.isInteger(index) ? options[index] : undefined;
      if (option?.id !== undefined) pick(option.id);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, chosen, options, pick, kind]);

  const mine = reveal?.answers?.find((answer) => answer.nickname === me?.nickname);
  const outcome = !reveal ? null : mine?.correct ? 'right' : mine?.optionId !== undefined && mine.optionId !== null ? 'wrong' : 'none';
  useEffect(() => {
    if (outcome === 'right') sfx.correct();
    else if (outcome === 'wrong') sfx.wrong();
  }, [no, outcome]);

  if (!question) return null;
  const fired = reveal?.answers?.find((answer) => answer.fired);
  const firedSeat = fired ? players.findIndex((player) => player.nickname === fired.nickname) : -1;
  const hitSeats = firedSeat >= 0 ? players.map((_, index) => index).filter((index) => index !== firedSeat) : [];
  const streak = me?.streak ?? 0;

  const stateOf = (id: number | undefined): OptionState => {
    if (!reveal) return chosen === id ? 'picked' : 'idle';
    if (id === reveal.correctOptionId) return 'correct';
    return chosen === id ? 'wrong' : 'dim';
  };

  return (
    <main className="mx-auto flex w-full max-w-[1100px] flex-1 flex-col gap-4 px-4 py-4 sm:px-7 sm:py-6">
      <h1 className="sr-only">{t('title')}</h1>
      <ul className={`grid gap-3 ${players.length > 2 ? 'grid-cols-2 lg:grid-cols-4' : 'grid-cols-1 sm:grid-cols-2'}`}>
        {players.map((player, seat) => (
          <li key={player.nickname ?? seat} className="min-w-0">
            <PlayerCard player={player} seat={seat} maxScore={maxScore} answeredHint={open} hit={reveal !== undefined && hitSeats.includes(seat)} />
          </li>
        ))}
      </ul>

      <section aria-live="polite" className="flex items-center gap-4 rounded-[calc(24px*var(--tenant-radius-scale,1))] bg-white p-4 text-site-ink shadow-[0_6px_0_var(--site-lift)] sm:p-6">
        <div className="min-w-0 flex-1 text-center">
          <p className="flex flex-wrap items-center justify-center gap-2 font-display text-sm font-bold text-site-text-2 sm:text-base">
            {t('questionOf', { no, total: snapshot.totalQuestions ?? 0 })}
            {streak >= 2 ? (
              <span className="inline-flex items-center gap-1 rounded-full bg-site-reward-soft px-3 py-0.5 text-site-orange-ink">
                <img src="/site/badge-streak.webp" alt="" width={22} height={22} className="size-5" />
                {t('combo', { count: streak })}
              </span>
            ) : null}
          </p>
          <p className="mt-1 font-display text-3xl leading-tight font-bold break-words sm:text-5xl">{question.prompt}</p>
        </div>
        <TimerRing phaseEndsInMs={snapshot.phaseEndsInMs ?? 0} receivedAt={receivedAt} totalMs={snapshot.questionMs ?? 0} running={open} size={80} />
      </section>

      {reveal ? (
        <p role="status" className={`rounded-2xl px-4 py-3 text-center font-display text-lg font-bold ${outcome === 'right' ? 'bg-white text-site-ink' : 'bg-site-night/80 text-white'}`}>
          {outcome === 'right' ? t('revealRight', { points: mine?.points ?? 0 }) : outcome === 'wrong' ? t('revealWrong') : t('revealNone')}
          {fired?.nickname === me?.nickname && fired ? ` · ${t('fastest')}` : ''}
        </p>
      ) : chosen !== null ? (
        <p role="status" className="rounded-2xl bg-site-night/80 px-4 py-3 text-center font-display text-lg font-bold text-white">
          {t('waitingOthers')}
        </p>
      ) : null}
      {error ? <Notice tone="error">{errorText(error)}</Notice> : null}

      {/* Lựa chọn nằm sát đáy (Figma V2-12; vùng ngón cái trên điện thoại), phần giữa màn để trống cho hiệu ứng bắn trên nền đấu trường. */}
      {kind ? (
        <SlotsAnswer
          key={`slots-${no}`}
          kind={kind}
          options={options}
          lefts={question.lefts}
          slots={question.slots ?? options.length}
          chosen={chosen}
          correct={reveal?.correctOptionId}
          open={open}
          onSubmit={pick}
        />
      ) : (
        <ul className="mt-auto grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
          {options.map((option, index) => (
            <li key={option.id ?? index} className="min-w-0">
              <OptionButton
                letter={LETTERS[index] ?? String(index + 1)}
                text={option.text ?? ''}
                state={stateOf(option.id)}
                disabled={!open || chosen !== null}
                onPick={() => option.id !== undefined && pick(option.id)}
                pickers={reveal?.answers?.filter((answer) => answer.optionId === option.id) ?? []}
              />
            </li>
          ))}
        </ul>
      )}
      {reveal && firedSeat >= 0 ? <ShotOverlay key={`shot-${no}`} fromSeat={firedSeat} toSeats={hitSeats} /> : null}
    </main>
  );
}

const BUBBLE: Record<OptionState, string> = {
  idle: 'bg-white text-site-ink shadow-[0_5px_0_var(--site-lift)] hover:-translate-y-0.5 active:translate-y-0.5 active:shadow-[0_2px_0_var(--site-lift)]',
  picked: 'bg-site-cyan-soft text-site-ink ring-4 ring-site-cyan',
  correct: 'bg-white text-site-ink ring-4 ring-site-green',
  wrong: 'bg-site-red-soft text-site-red-ink ring-4 ring-site-red-ink',
  dim: 'bg-white/75 text-site-text-2',
};

function OptionButton({
  letter,
  text,
  state,
  disabled,
  onPick,
  pickers,
}: {
  letter: string;
  text: string;
  state: OptionState;
  disabled: boolean;
  onPick: () => void;
  pickers: { nickname?: string }[];
}) {
  const t = useTranslations('student.arena');
  return (
    <button
      type="button"
      disabled={disabled}
      aria-pressed={state === 'picked' || state === 'wrong' || state === 'correct' ? true : undefined}
      onClick={onPick}
      className={`relative flex min-h-[76px] w-full touch-manipulation items-center gap-3 rounded-[calc(20px*var(--tenant-radius-scale,1))] px-4 py-3 text-left font-display text-2xl font-bold transition-[transform,box-shadow] duration-[120ms] focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-white motion-reduce:transition-none lg:min-h-[104px] lg:flex-col lg:justify-center lg:text-center lg:text-3xl ${BUBBLE[state]} ${
        disabled && state === 'idle' ? 'opacity-70' : ''
      }`}
    >
      <span aria-hidden="true" className="grid size-9 shrink-0 place-items-center rounded-full bg-site-navy text-base text-white">
        {state === 'correct' ? <CheckIcon size={20} stroke={3.5} /> : state === 'wrong' ? <XIcon size={20} stroke={3.5} /> : letter}
      </span>
      <span className="min-w-0 break-words">{text}</span>
      {state === 'correct' ? <span className="sr-only">{t('correctOption')}</span> : null}
      {state === 'wrong' ? <span className="sr-only">{t('wrongOption')}</span> : null}
      {pickers.length > 0 ? (
        <span className="ml-auto flex gap-1 lg:absolute lg:right-3 lg:bottom-2.5 lg:ml-0">
          {pickers.map((picker, index) => (
            <span key={picker.nickname ?? index} aria-hidden="true" className="grid size-7 place-items-center rounded-full bg-site-night text-xs text-white">
              {initialOf(picker.nickname)}
            </span>
          ))}
          <span className="sr-only">{t('pickedBy', { names: pickers.map((picker) => picker.nickname ?? '').join(', ') })}</span>
        </span>
      ) : null}
    </button>
  );
}
