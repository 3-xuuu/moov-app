'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useId, useState, type FormEvent } from 'react';
import { AvatarFace } from '../hub/AvatarFace';
import { lookProps } from '../hub/avatars';
import { BTN_ORANGE, FOCUS_LIGHT, KID_INPUT } from '../hub/styles';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { ArenaHud, ArenaPanel, ArenaShell } from './ArenaShell';
import { usePracticeActions, usePracticeDuel, usePracticeTasks, type PracticeDuel, type PracticePlayer, type PracticeTask } from './practice';
import { CopyShare } from './ShareButtons';

/** Mã trận: 6 ký tự, bảng chữ không có 0, 1, I, L, O (cùng `PracticeDuels.ALPHABET` của api). */
const CODE_LENGTH = 6;
const cleanCode = (raw: string): string => raw.toUpperCase().replace(/[^A-HJKMNP-Z2-9]/g, '').slice(0, CODE_LENGTH);

function ErrorCard({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  return (
    <div className="rounded-2xl bg-white p-3 text-site-ink">
      <StudentError error={error} onRetry={onRetry} />
    </div>
  );
}

/**
 * Đấu thực hành: hai bạn cùng khoá nhận cùng một bài dự án (Scratch, ScratchJr, App Inventor) và đua làm trong ít phút. Em tạo trận rồi gửi mã cho bạn, hoặc nhập mã của bạn.
 * Bài làm ở trình dựng quen thuộc (nút "Mở bài"); thanh tiến độ của hai bạn là số tiêu chí của bài đã đạt. Trạng thái do api giữ, màn hỏi mỗi giây (`usePracticeDuel`).
 */
export function PracticeScreen() {
  const t = useTranslations('student.arena.practice');
  const me = useStudentMe();
  const current = usePracticeDuel();
  const duel = current.data?.duel ?? undefined;
  const hud = <ArenaHud backHref="/arena" title={t('title')} />;

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <ArenaShell>
        {hud}
        <main className="mx-auto w-full max-w-md px-4 py-10 text-center">
          <ArenaPanel>
            <a href="/" className={BTN_ORANGE}>
              {t('signIn')}
            </a>
          </ArenaPanel>
        </main>
      </ArenaShell>
    );
  }
  if (current.isPending) {
    return (
      <ArenaShell>
        {hud}
        <main aria-busy="true" className="mx-auto w-full max-w-[1200px] px-4 py-6 sm:px-7">
          <div className="h-72 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-white/10 motion-reduce:animate-none" />
        </main>
      </ArenaShell>
    );
  }
  if (current.isError) {
    return (
      <ArenaShell>
        {hud}
        <main className="mx-auto w-full max-w-xl px-4 py-8">
          <ErrorCard error={current.error} onRetry={() => void current.refetch()} />
        </main>
      </ArenaShell>
    );
  }
  return (
    <ArenaShell>
      {hud}
      <main className="mx-auto grid w-full max-w-[1200px] flex-1 content-start gap-4 px-4 py-5 sm:px-7 lg:grid-cols-2 lg:py-8">
        {duel ? (
          <ActiveDuel duel={duel} />
        ) : (
          <>
            <CreatePanel />
            <JoinPanel />
          </>
        )}
      </main>
    </ArenaShell>
  );
}

function typeLabel(t: ReturnType<typeof useTranslations>, type: PracticeTask['type']): string {
  return t(`type.${type}`);
}

function CreatePanel() {
  const t = useTranslations('student.arena.practice');
  const tasks = usePracticeTasks(true);
  const { create } = usePracticeActions();
  const [picked, setPicked] = useState<string | null>(null);
  const list = tasks.data?.tasks ?? [];
  const task = list.find((item) => item.activityId === picked) ?? list[0];

  return (
    <ArenaPanel className="flex flex-col gap-4">
      <div>
        <h2 className="font-display text-xl font-bold">{t('createTitle')}</h2>
        <p className="mt-1 text-[15px] text-white/85">{t('createText')}</p>
      </div>
      {tasks.isPending ? <div aria-busy="true" className="h-24 animate-pulse rounded-2xl bg-white/10 motion-reduce:animate-none" /> : null}
      {tasks.isError ? <ErrorCard error={tasks.error} onRetry={() => void tasks.refetch()} /> : null}
      {tasks.data && list.length === 0 ? <p className="rounded-xl bg-white/10 px-3 py-2 text-[15px] text-white/90">{t('noTasks')}</p> : null}
      {list.length > 0 ? (
        <div role="radiogroup" aria-label={t('pickTask')} className="flex max-h-72 flex-col gap-2 overflow-y-auto">
          {list.map((item) => {
            const active = item.activityId === task?.activityId;
            return (
              <button
                key={item.activityId}
                type="button"
                role="radio"
                aria-checked={active}
                disabled={create.isPending}
                onClick={() => setPicked(item.activityId)}
                className={`flex min-h-12 touch-manipulation items-center justify-between gap-3 rounded-xl px-3 py-2 text-left transition-colors duration-150 disabled:opacity-60 ${FOCUS_LIGHT} ${
                  active ? 'bg-white text-site-ink' : 'bg-white/15 text-white hover:bg-white/25'
                }`}
              >
                <span className="min-w-0 truncate font-display text-[15px] font-bold">{item.title}</span>
                <span className={`shrink-0 rounded-full px-2.5 py-0.5 text-xs font-semibold ${active ? 'bg-site-navy text-white' : 'bg-white/20'}`}>{typeLabel(t, item.type)}</span>
              </button>
            );
          })}
        </div>
      ) : null}
      {create.isError ? <ErrorCard error={create.error} /> : null}
      <button type="button" disabled={create.isPending || !task} aria-busy={create.isPending} onClick={() => task && create.mutate(task)} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
        {t('create')}
      </button>
    </ArenaPanel>
  );
}

function JoinPanel() {
  const t = useTranslations('student.arena.practice');
  const { join } = usePracticeActions();
  const [code, setCode] = useState('');
  const id = useId();

  function submit(event: FormEvent) {
    event.preventDefault();
    if (code.length === CODE_LENGTH) join.mutate(code);
  }

  return (
    <ArenaPanel className="flex flex-col gap-4">
      <div>
        <h2 className="font-display text-xl font-bold">{t('joinTitle')}</h2>
        <p className="mt-1 text-[15px] text-white/85">{t('joinText')}</p>
      </div>
      <form onSubmit={submit} className="flex flex-col gap-3">
        <label htmlFor={`${id}-code`} className="font-display text-sm font-semibold text-site-night-text">
          {t('joinLabel')}
        </label>
        <input
          id={`${id}-code`}
          value={code}
          onChange={(event) => setCode(cleanCode(event.target.value))}
          inputMode="text"
          autoCapitalize="characters"
          autoComplete="off"
          autoCorrect="off"
          spellCheck={false}
          maxLength={CODE_LENGTH}
          className={`${KID_INPUT} num text-center font-display text-2xl font-bold tracking-[0.3em] uppercase`}
        />
        {join.isError ? <ErrorCard error={join.error} /> : null}
        <button type="submit" disabled={join.isPending || code.length !== CODE_LENGTH} aria-busy={join.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t('join')}
        </button>
      </form>
    </ArenaPanel>
  );
}

function ActiveDuel({ duel }: { duel: PracticeDuel }) {
  const t = useTranslations('student.arena.practice');
  const { leave } = usePracticeActions();
  const { task } = duel;
  const lessonHref = `/courses/${task.courseId}/lessons/${task.lessonId}?activity=${task.activityId}`;
  const waiting = duel.status === 'WAITING';
  const running = duel.status === 'RUNNING';
  const minutes = Math.floor(duel.remainingSeconds / 60);
  const seconds = String(duel.remainingSeconds % 60).padStart(2, '0');

  return (
    <>
      <ArenaPanel className="flex flex-col gap-4 lg:col-span-2">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="min-w-0">
            <p className="font-display text-sm font-semibold text-site-night-text">{typeLabel(t, task.type)}</p>
            <h2 className="truncate font-display text-xl font-bold">{task.title}</h2>
          </div>
          {running ? (
            <p role="timer" aria-label={t('timeLeft')} className="num rounded-2xl bg-white px-4 py-2 font-display text-2xl font-bold text-site-ink">
              {minutes}:{seconds}
            </p>
          ) : null}
        </div>

        {waiting ? (
          <>
            <div>
              <p className="font-display text-sm font-semibold text-site-night-text">{t('codeLabel')}</p>
              <p aria-label={duel.code.split('').join(' ')} className="num mt-2 flex max-w-sm gap-2">
                {duel.code.split('').map((char, index) => (
                  <span key={`${index}-${char}`} aria-hidden="true" className="grid h-14 flex-1 place-items-center rounded-xl bg-white font-display text-2xl font-bold text-site-ink">
                    {char}
                  </span>
                ))}
              </p>
              <p className="mt-2 text-sm text-site-night-text">{t('waitingExpires', { count: Math.max(1, Math.ceil(duel.waitExpiresInSeconds / 60)) })}</p>
            </div>
            <CopyShare copyText={duel.code} shareText={t('shareText', { code: duel.code })} copyLabel={t('copy')} copiedLabel={t('copied')} shareLabel={t('share')} />
            <p role="status" className="font-display text-lg font-bold motion-safe:animate-pulse">
              {t('waiting')}
            </p>
            {leave.isError ? <ErrorCard error={leave.error} /> : null}
            <button type="button" disabled={leave.isPending} onClick={() => leave.mutate()} className={`${BTN_ORANGE} w-full max-w-xs bg-white/15 shadow-none disabled:opacity-60`}>
              {t('leave')}
            </button>
          </>
        ) : (
          <>
            <div className="grid gap-3 sm:grid-cols-2">
              <Racer player={duel.me} tone="me" youLabel={t('you')} />
              {duel.other ? <Racer player={duel.other} tone="other" youLabel={null} /> : null}
            </div>
            {running ? (
              <>
                <p className="text-[15px] text-white/90">{t('raceText')}</p>
                <Link href={lessonHref} className={`${BTN_ORANGE} w-full max-w-xs`}>
                  {t('openTask')}
                </Link>
              </>
            ) : (
              <Result duel={duel} />
            )}
          </>
        )}
      </ArenaPanel>
    </>
  );
}

function Racer({ player, tone, youLabel }: { player: PracticePlayer; tone: 'me' | 'other'; youLabel: string | null }) {
  const t = useTranslations('student.arena.practice');
  return (
    <div className="flex items-center gap-3 rounded-2xl bg-white/10 p-3">
      <AvatarFace size={56} initial={Array.from(player.nickname ?? '?')[0]?.toUpperCase()} {...lookProps(player.look)} borderClass={tone === 'me' ? 'border-site-cyan' : 'border-site-orange'} />
      <div className="min-w-0 flex-1">
        <p className="truncate font-display text-base font-bold">
          {player.nickname}
          {youLabel ? <span className="sr-only"> ({youLabel})</span> : null}
        </p>
        <div
          role="progressbar"
          aria-label={t('progress')}
          aria-valuemin={0}
          aria-valuemax={100}
          aria-valuenow={player.percent}
          className="mt-2 h-4 overflow-hidden rounded-full bg-white/20"
        >
          <div className={`h-full rounded-full transition-[width] duration-300 motion-reduce:transition-none ${tone === 'me' ? 'bg-site-cyan' : 'bg-site-orange'}`} style={{ width: `${player.percent}%` }} />
        </div>
        <p className="num mt-1 text-sm text-site-night-text">{t('percent', { percent: player.percent })}</p>
      </div>
    </div>
  );
}

function Result({ duel }: { duel: PracticeDuel }) {
  const t = useTranslations('student.arena.practice');
  const { dismiss } = usePracticeActions();
  const result = duel.result ?? 'DRAW';
  return (
    <div className="flex flex-col gap-3" role="status">
      <p className="font-display text-2xl font-bold">{t(`result.${result}`)}</p>
      <p className="text-[15px] text-white/90">{duel.energy > 0 ? t('energy', { count: duel.energy }) : t(`resultText.${result}`)}</p>
      <button type="button" onClick={dismiss} className={`${BTN_ORANGE} w-full max-w-xs`}>
        {t('again')}
      </button>
    </div>
  );
}
