'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect, useId, useState, type FormEvent } from 'react';
import { useNow } from '@/shared/useNow';
import { AvatarFace } from '../hub/AvatarFace';
import { lookProps } from '../hub/avatars';
import { BTN_NAVY, BTN_ORANGE, FOCUS_LIGHT, KID_INPUT } from '../hub/styles';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { ArenaHud, ArenaPanel, ArenaShell, useTierName } from './ArenaShell';
import { useArenaChallenge, useArenaLobby, useChallengeActions, type ArenaChallenge as Challenge } from './arena';
import { CopyShare } from './ShareButtons';

/** Mã thách đấu: 6 ký tự, bảng chữ không có 0, 1, I, L, O (cùng `ArenaChallenges.CODE` của api). */
const CODE_LENGTH = 6;
const cleanCode = (raw: string): string => raw.toUpperCase().replace(/[^A-HJKMNP-Z2-9]/g, '').slice(0, CODE_LENGTH);

const GHOST_BTN = `${BTN_NAVY} bg-white/15 text-white shadow-none hover:bg-white/25 ${FOCUS_LIGHT}`;

/**
 * Thách đấu một bạn bằng mã (Figma V2-18, nửa trái). Em tạo thách đấu rồi gửi mã cho một bạn cùng trung tâm, hoặc nhập mã của bạn; cả hai bấm sẵn
 * sàng thì sang màn trận (trận giao hữu: không điểm hạng, không năng lượng). Trạng thái do api giữ, màn hỏi mỗi giây khi còn chờ (`useArenaChallenge`).
 */
export function ArenaChallenge() {
  const t = useTranslations('student.arena');
  const me = useStudentMe();
  const lobby = useArenaLobby();
  const current = useArenaChallenge();
  const router = useRouter();
  const challenge = current.data?.challenge ?? undefined;
  const matchId = challenge?.matchId;

  // Trận đã dựng: sang màn trận (replace: Quay lại không đưa em về màn thách đấu đã xong).
  useEffect(() => {
    if (matchId) router.replace(`/arena/match/${matchId}`);
  }, [matchId, router]);

  const hud = <ArenaHud backHref="/arena" title={t('challenge.title')} />;

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <ArenaShell>
        {hud}
        <main className="mx-auto w-full max-w-md px-4 py-10 text-center">
          <ArenaPanel>
            <p className="text-base text-white">{t('signedOut')}</p>
            <a href="/" className={`${BTN_ORANGE} mt-4`}>
              {t('signIn')}
            </a>
          </ArenaPanel>
        </main>
      </ArenaShell>
    );
  }
  if (current.isPending || lobby.isPending) {
    return (
      <ArenaShell>
        {hud}
        <main aria-busy="true" className="mx-auto w-full max-w-[1200px] px-4 py-6 sm:px-7">
          <div className="h-72 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-white/10 motion-reduce:animate-none" />
        </main>
      </ArenaShell>
    );
  }
  if (current.isError || lobby.isError || !lobby.data) {
    return (
      <ArenaShell>
        {hud}
        <main className="mx-auto w-full max-w-xl px-4 py-8">
          <div className="rounded-2xl bg-white p-3 text-site-ink">
            <StudentError
              error={current.error ?? lobby.error}
              onResolved={() => void current.refetch()}
              onRetry={() => {
                void current.refetch();
                void lobby.refetch();
              }}
            />
          </div>
        </main>
      </ArenaShell>
    );
  }

  return (
    <ArenaShell>
      {hud}
      <main className="mx-auto grid w-full max-w-[1200px] flex-1 content-start gap-4 px-4 py-5 sm:px-7 lg:grid-cols-2 lg:py-8">
        {challenge ? (
          <ActiveChallenge challenge={challenge} />
        ) : lobby.data.me ? (
          <>
            <CreatePanel topics={lobby.data.topics ?? []} hasSeason={!!lobby.data.season} />
            <JoinPanel />
          </>
        ) : (
          <ArenaPanel className="lg:col-span-2">
            <p className="text-base">{t('challenge.needNickname')}</p>
            <Link href="/arena" className={`${BTN_ORANGE} mt-4 w-full max-w-xs`}>
              {t('challenge.toLobby')}
            </Link>
          </ArenaPanel>
        )}
      </main>
    </ArenaShell>
  );
}

function ErrorCard({ error }: { error: unknown }) {
  // Lỗi thiết bị và quyền học có màn xử lý riêng; lỗi khác là câu báo theo mã. Thẻ trắng: các màn đó vẽ cho nền sáng.
  return (
    <div className="rounded-2xl bg-white p-3 text-site-ink">
      <StudentError error={error} />
    </div>
  );
}

function CreatePanel({ topics, hasSeason }: { topics: { key?: string; name?: string }[]; hasSeason: boolean }) {
  const t = useTranslations('student.arena.challenge');
  const { create } = useChallengeActions();
  const [picked, setPicked] = useState<string | null>(null);
  const topic = topics.find((item) => item.key === picked)?.key ?? topics[0]?.key;

  return (
    <ArenaPanel className="flex flex-col gap-4">
      <div>
        <h2 className="font-display text-xl font-bold">{t('createTitle')}</h2>
        <p className="mt-1 text-[15px] text-white/85">{t('createText')}</p>
      </div>
      <div role="group" aria-label={t('topic')} className="flex flex-wrap items-center gap-2">
        <span className="mr-1 font-display text-sm font-semibold text-site-night-text">{t('topic')}</span>
        {topics.map((item) => (
          <button
            key={item.key}
            type="button"
            aria-pressed={item.key === topic}
            disabled={create.isPending}
            onClick={() => item.key && setPicked(item.key)}
            className={`h-11 touch-manipulation rounded-full px-4 font-display text-[15px] font-bold transition-colors duration-150 disabled:opacity-60 ${FOCUS_LIGHT} ${
              item.key === topic ? 'bg-white text-site-ink' : 'bg-white/15 text-white hover:bg-white/25'
            }`}
          >
            {item.name}
          </button>
        ))}
      </div>
      {create.isError ? <ErrorCard error={create.error} /> : null}
      <button
        type="button"
        disabled={create.isPending || !hasSeason || !topic}
        aria-busy={create.isPending}
        onClick={() => topic && create.mutate(topic)}
        className={`${BTN_ORANGE} w-full disabled:opacity-60`}
      >
        {t('create')}
      </button>
    </ArenaPanel>
  );
}

function JoinPanel() {
  const t = useTranslations('student.arena.challenge');
  const { join } = useChallengeActions();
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

function ActiveChallenge({ challenge }: { challenge: Challenge }) {
  const t = useTranslations('student.arena.challenge');
  const tierName = useTierName();
  const { ready, leave } = useChallengeActions();
  const now = useNow();
  const creator = challenge.role === 'CREATOR';
  const code = challenge.code ?? '';
  const other = challenge.other;
  const starting = !!challenge.matchId || challenge.status === 'STARTED';
  const minutes = challenge.expiresAt && now !== null ? Math.max(0, Math.ceil((new Date(challenge.expiresAt).getTime() - now) / 60_000)) : null;

  return (
    <>
      <ArenaPanel className="flex flex-col gap-4">
        <div className="flex items-center gap-3">
          <img src="/site/badge-trophy.webp" alt="" width={64} height={64} className="size-14 shrink-0" />
          <div className="min-w-0">
            <h2 className="font-display text-xl font-bold">{t('createTitle')}</h2>
            {challenge.topicName ? <p className="text-[15px] text-site-night-text">{challenge.topicName}</p> : null}
          </div>
        </div>
        {creator ? (
          <>
            <div>
              <p className="font-display text-sm font-semibold text-site-night-text">{t('codeLabel')}</p>
              <p aria-label={code.split('').join(' ')} className="num mt-2 flex gap-2">
                {code.split('').map((char, index) => (
                  <span key={`${index}-${char}`} aria-hidden="true" className="grid h-14 flex-1 place-items-center rounded-xl bg-white font-display text-2xl font-bold text-site-ink">
                    {char}
                  </span>
                ))}
              </p>
              {minutes !== null ? <p className="mt-2 text-sm text-site-night-text">{minutes === 0 ? t('expired') : t('expires', { count: minutes })}</p> : null}
            </div>
            {!other ? <CopyShare copyText={code} shareText={t('shareText', { code })} copyLabel={t('copy')} copiedLabel={t('copied')} shareLabel={t('share')} /> : null}
          </>
        ) : null}
        <p className="rounded-xl bg-white/10 px-3 py-2 text-sm text-white/85">{t('friendlyNote')}</p>
      </ArenaPanel>

      <ArenaPanel className="flex flex-col gap-4 self-start">
        {!other ? (
          <p role="status" className="font-display text-lg font-bold motion-safe:animate-pulse">
            {t('waiting')}
          </p>
        ) : (
          <>
            <div className="flex items-center gap-3 rounded-2xl bg-white/10 p-3">
              <AvatarFace size={48} initial={Array.from(other.nickname ?? '?')[0]?.toUpperCase()} {...lookProps(other.look)} borderClass="border-site-green" />
              <div className="min-w-0 flex-1">
                <p className="truncate font-display text-lg font-bold">{creator ? t('opponentJoined', { name: other.nickname ?? '' }) : t('joinedMine', { name: other.nickname ?? '' })}</p>
                <p className="text-sm text-site-night-text">
                  {t('level', { level: other.level ?? 1 })} · {tierName(other.tier)}
                </p>
              </div>
            </div>
            <p role="status" className="text-[15px] text-white/90">
              {starting ? t('starting') : challenge.meReady ? t('youReady', { name: other.nickname ?? '' }) : challenge.otherReady ? t('otherReady', { name: other.nickname ?? '' }) : t('readyText')}
            </p>
            {ready.isError ? <ErrorCard error={ready.error} /> : null}
            {!challenge.meReady && !starting ? (
              <button type="button" disabled={ready.isPending} aria-busy={ready.isPending} onClick={() => ready.mutate()} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
                {t('ready')}
              </button>
            ) : null}
          </>
        )}
        {leave.isError ? <ErrorCard error={leave.error} /> : null}
        {!starting ? (
          <button type="button" disabled={leave.isPending} onClick={() => leave.mutate()} className={GHOST_BTN}>
            {creator ? t('leaveCreator') : t('leaveOpponent')}
          </button>
        ) : null}
      </ArenaPanel>
    </>
  );
}
