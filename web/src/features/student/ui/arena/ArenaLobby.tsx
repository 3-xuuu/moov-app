'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useNow } from '@/shared/useNow';
import { AvatarFace } from '../hub/AvatarFace';
import { lookProps } from '../hub/avatars';
import { NicknameForm } from '../hub/NicknameForm';
import { useStudentQuests } from '../hub/quests';
import { BTN_NAVY, BTN_ORANGE, FOCUS_LIGHT } from '../hub/styles';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { SwordsIcon } from '../hub/icons';
import { ArenaHud, ArenaPanel, ArenaShell, useTierName } from './ArenaShell';
import { initialOf } from './MatchParts';
import {
  readLastChoice,
  tierProgress,
  useArenaBoard,
  type BoardScope,
  useArenaLobby,
  useArenaQueue,
  useJoinQueue,
  useLeaveQueue,
  type ArenaLobby as LobbyData,
  type ArenaMode,
  type ArenaRecent,
} from './arena';

const MODES: ArenaMode[] = ['DUEL', 'GROUP'];

/**
 * Sảnh Đấu trường (Figma V2-10): mùa và bậc của em, chủ đề, hai kiểu chơi (1 vs 1, Nhóm 4), nút Tìm trận và các trận gần đây. Xếp hàng rồi hỏi
 * trạng thái hàng chờ mỗi giây (api không đẩy trạng thái hàng chờ); có trận thì chuyển sang màn trận. Thách đấu bằng mã ở `/arena/challenge` (V2-18).
 */
export function ArenaLobby() {
  const t = useTranslations('student.arena');
  const me = useStudentMe();
  const lobby = useArenaLobby();
  const queue = useArenaQueue();
  const router = useRouter();
  const params = useSearchParams();
  const join = useJoinQueue();
  const leave = useLeaveQueue();
  const quests = useStudentQuests();
  const format = useFormatter();

  const last = useMemo(() => (typeof window === 'undefined' ? null : readLastChoice()), []);
  const [pickedTopic, setPickedTopic] = useState<string | null>(null);
  const [pickedMode, setPickedMode] = useState<ArenaMode | null>(null);
  const autoStarted = useRef(false);

  const data = lobby.data;
  const topics = data?.topics ?? [];
  const topic = topics.find((item) => item.key === (pickedTopic ?? last?.topic))?.key ?? topics[0]?.key;
  const mode = pickedMode ?? last?.mode ?? 'DUEL';
  const state = queue.data?.state ?? data?.queue?.state;
  // Chỉ chuyển sang trận theo câu trả lời của `GET /queue` (luôn hỏi lại khi mở sảnh), không theo `queue` trong dữ liệu sảnh có thể là bản cũ.
  const matchId = queue.data?.state === 'MATCHED' ? queue.data.matchId : undefined;

  // Có trận rồi: sang màn trận (replace: nút Quay lại không đưa em về sảnh đang chờ một trận đã bắt đầu).
  useEffect(() => {
    if (matchId) router.replace(`/arena/match/${matchId}`);
  }, [matchId, router]);

  // "Đấu lại" từ màn kết quả (?again=1): xếp hàng ngay với lựa chọn lần trước, đúng một lần.
  const again = params.get('again') === '1';
  const startAgain = join.mutate;
  useEffect(() => {
    if (!again || autoStarted.current || !data || state !== 'IDLE' || !last || !data.me || !data.season) return;
    if (!data.topics?.some((item) => item.key === last.topic)) return;
    autoStarted.current = true;
    startAgain(last);
    router.replace('/arena');
  }, [again, data, state, last, startAgain, router]);

  // Rời sảnh khi còn đang chờ ghép: rời hàng chờ (nếu không em bị ghép vào một trận mà không ai ngồi trước màn hình, đối thủ chờ một người vắng mặt).
  const waitingRef = useRef(false);
  useEffect(() => {
    waitingRef.current = state === 'WAITING';
  }, [state]);
  const leaveQuietly = leave.mutate;
  useEffect(
    () => () => {
      if (waitingRef.current) leaveQuietly();
    },
    [leaveQuietly],
  );

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <ArenaShell>
        <ArenaHud backHref="/" title={t('title')} />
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

  const energy = quests.data?.energyBalance;
  const hud = (
    <ArenaHud
      backHref="/map"
      backLabel={t('backToMap')}
      title={t('title')}
      right={
        energy === undefined ? null : (
          <p className="num flex shrink-0 items-center gap-1.5 rounded-full bg-white/15 py-1.5 pr-4 pl-2 font-display text-base font-bold text-white">
            <img src="/site/icon-energy.webp" alt="" width={28} height={28} className="size-7" />
            {format.number(energy)}
            <span className="sr-only">{t('energy')}</span>
          </p>
        )
      }
    />
  );

  if (lobby.isPending) {
    return (
      <ArenaShell>
        {hud}
        <main aria-busy="true" className="mx-auto grid w-full max-w-[1200px] gap-4 px-4 py-6 sm:px-7 lg:grid-cols-[minmax(0,1fr)_340px]">
          <div className="h-60 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-white/10 motion-reduce:animate-none" />
          <div className="h-60 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-white/10 motion-reduce:animate-none" />
        </main>
      </ArenaShell>
    );
  }
  if (lobby.isError || !data) {
    return (
      <ArenaShell>
        {hud}
        <main className="mx-auto w-full max-w-xl px-4 py-8">
          <StudentError error={lobby.error} />
        </main>
      </ArenaShell>
    );
  }

  const waiting = state === 'WAITING' || state === 'MATCHED';

  return (
    <ArenaShell>
      {hud}
      <main className="mx-auto grid w-full max-w-[1200px] flex-1 content-start gap-4 px-4 py-5 sm:px-7 lg:grid-cols-[minmax(0,1fr)_340px] lg:py-8">
        <div className="flex min-w-0 flex-col gap-4">
          <SeasonCard data={data} topic={topic} onTopic={setPickedTopic} locked={waiting} />
          {!data.me ? (
            <ArenaPanel>
              <h2 className="font-display text-lg font-bold">{t('nicknameTitle')}</h2>
              <p className="mt-1 mb-3 text-[15px] text-white/85">{t('nicknameText')}</p>
              <div className="rounded-2xl bg-white p-4 text-site-ink">
                <NicknameForm current={null} />
              </div>
            </ArenaPanel>
          ) : waiting ? (
            <Searching waitedSeconds={queue.data?.waitedSeconds ?? data.queue?.waitedSeconds ?? 0} onCancel={() => leave.mutate()} cancelling={leave.isPending} />
          ) : (
            <>
              <fieldset className="min-w-0">
                <legend className="mb-2 font-display text-base font-bold text-white">{t('modeTitle')}</legend>
                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  {MODES.map((item) => (
                    <ModeCard key={item} mode={item} selected={item === mode} onPick={() => setPickedMode(item)} questions={data.questionsPerMatch ?? 0} />
                  ))}
                </div>
              </fieldset>
              {join.isError ? <JoinError error={join.error} /> : null}
              <button
                type="button"
                disabled={join.isPending || !data.season || !topic}
                aria-busy={join.isPending}
                onClick={() => topic && join.mutate({ topic, mode })}
                className={`${BTN_ORANGE} mx-auto w-full max-w-[420px] gap-3 disabled:opacity-60`}
              >
                <SwordsIcon size={26} stroke={2.5} />
                {t(mode === 'DUEL' ? 'findDuel' : 'findGroup')}
              </button>
              <Link href="/arena/challenge" className={`mx-auto flex w-full max-w-[420px] touch-manipulation flex-col items-center rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-white/10 px-4 py-3 text-center transition-colors hover:bg-white/20 ${FOCUS_LIGHT}`}>
                <span className="font-display text-base font-bold">{t('challengeLink')}</span>
                <span className="text-sm text-site-night-text">{t('challengeLinkHint')}</span>
              </Link>
            </>
          )}
        </div>
        <div className="flex min-w-0 flex-col gap-4">
          <RecentCard recent={data.recent ?? []} />
          <BoardCard />
        </div>
      </main>
    </ArenaShell>
  );
}

/** Bảng xếp hạng tuần của Đấu trường ở sảnh: avatar, biệt danh và điểm hạng kiếm được trong tuần (cùng dữ liệu với bảng ở màn kết quả trận). Trung tâm tắt bảng xếp hạng thì không hiện. */
const BOARD_SCOPES: BoardScope[] = ['season', 'month', 'week'];

function BoardCard() {
  const t = useTranslations('student.arena');
  const format = useFormatter();
  const [scope, setScope] = useState<BoardScope>('season');
  const board = useArenaBoard(true, scope);
  if (board.data?.enabled === false) return null;
  const entries = (board.data?.entries ?? []).slice(0, 10);
  return (
    <ArenaPanel>
      <h2 className="font-display text-lg font-bold">{t('boardTitle')}</h2>
      <div role="tablist" aria-label={t('boardTitle')} className="mt-2 flex gap-1.5">
        {BOARD_SCOPES.map((s) => (
          <button
            key={s}
            type="button"
            role="tab"
            aria-selected={scope === s}
            onClick={() => setScope(s)}
            className={`min-h-9 rounded-full px-3.5 font-display text-sm font-semibold ${scope === s ? 'bg-white text-site-navy' : 'bg-white/10 text-white'}`}
          >
            {t(`boardScope.${s}`)}
          </button>
        ))}
      </div>
      <p className="mt-2 mb-3 text-sm text-white/75">{t(`boardSub.${scope}`)}</p>
      {board.isPending ? (
        <div aria-busy="true" className="h-48 animate-pulse rounded-2xl bg-white/10 motion-reduce:animate-none" />
      ) : entries.length === 0 ? (
        <p className="text-[15px] text-white/85">{t(`boardEmpty.${scope}`)}</p>
      ) : (
        <ol className="flex flex-col gap-1.5">
          {entries.map((entry) => (
            <li key={`${entry.rank}-${entry.nickname}`} className={`flex items-center gap-3 rounded-xl px-2.5 py-1.5 ${entry.me ? 'bg-white/20' : 'bg-white/5'}`}>
              <span className="num w-6 shrink-0 text-center font-display text-base font-bold">{entry.rank}</span>
              <AvatarFace size={32} initial={initialOf(entry.nickname)} {...lookProps(entry.look)} borderClass="border-site-orange" />
              <span className="min-w-0 flex-1 truncate font-display text-[15px] font-semibold">
                {entry.nickname}
                {entry.me ? ` (${t('you')})` : ''}
              </span>
              <span className="num shrink-0 font-display text-[15px] font-bold">{format.number(entry.gained ?? 0)}</span>
            </li>
          ))}
        </ol>
      )}
    </ArenaPanel>
  );
}

function SeasonCard({ data, topic, onTopic, locked }: { data: LobbyData; topic: string | undefined; onTopic: (key: string) => void; locked: boolean }) {
  const t = useTranslations('student.arena');
  const format = useFormatter();
  const tierName = useTierName();
  const now = useNow();
  const topics = data.topics ?? [];

  if (!data.season) {
    return (
      <ArenaPanel>
        <h2 className="font-display text-xl font-bold">{t('noSeasonTitle')}</h2>
        <p className="mt-1 text-[15px] text-white/85">{t('noSeasonText')}</p>
      </ArenaPanel>
    );
  }
  const endsAt = data.season.endsAt ? new Date(data.season.endsAt).getTime() : null;
  const daysLeft = endsAt !== null && now !== null ? Math.max(0, Math.ceil((endsAt - now) / 86_400_000)) : null;
  const rating = data.me?.rating ?? 0;
  const progress = tierProgress(rating, data.tierPoints ?? 1);

  return (
    <ArenaPanel>
      <div className="flex items-center gap-4">
        <img src="/site/badge-trophy.webp" alt="" width={78} height={78} className="size-16 shrink-0 sm:size-[78px]" />
        {data.me ? <AvatarFace size={64} initial={Array.from(data.me.nickname ?? '?')[0]?.toLocaleUpperCase()} {...lookProps(data.me.look)} borderClass="border-site-orange" /> : null}
        <div className="min-w-0 flex-1">
          <p className="font-display text-sm font-semibold text-site-night-text">
            {data.season.name}
            {daysLeft !== null ? ` · ${t('seasonEnds', { count: daysLeft })}` : ''}
          </p>
          {data.me ? (
            <>
              <p className="mt-1 font-display text-xl font-bold sm:text-2xl">
                {tierName(progress.tier)} · <span className="num text-site-reward-light">{format.number(rating)}</span> {t('points')}
              </p>
              <div className="mt-2.5 flex items-center gap-3">
                <div
                  role="progressbar"
                  aria-label={t('tierProgress')}
                  aria-valuemin={0}
                  aria-valuemax={progress.width}
                  aria-valuenow={progress.into}
                  className="h-4 flex-1 overflow-hidden rounded-full bg-white/20"
                >
                  <div className="h-full rounded-full bg-site-orange transition-[width] duration-300 motion-reduce:transition-none" style={{ width: `${Math.min(100, Math.round((progress.into / progress.width) * 100))}%` }} />
                </div>
                <span className="shrink-0 text-sm font-semibold text-site-night-text">
                  {progress.next ? t('toNextTier', { points: Math.max(0, progress.width - progress.into), tier: tierName(progress.next) }) : t('topTier')}
                </span>
              </div>
            </>
          ) : (
            <p className="mt-1 font-display text-lg font-bold">{t('noRankYet')}</p>
          )}
        </div>
      </div>
      {topics.length > 0 ? (
        <div role="group" aria-label={t('topicTitle')} className="mt-4 flex flex-wrap items-center gap-2">
          <span className="mr-1 font-display text-sm font-semibold text-site-night-text">{t('topicTitle')}</span>
          {topics.map((item) => (
            <button
              key={item.key}
              type="button"
              aria-pressed={item.key === topic}
              disabled={locked}
              onClick={() => item.key && onTopic(item.key)}
              className={`h-11 touch-manipulation rounded-full px-4 font-display text-[15px] font-bold transition-colors duration-150 disabled:opacity-60 ${FOCUS_LIGHT} ${
                item.key === topic ? 'bg-white text-site-ink' : 'bg-white/15 text-white hover:bg-white/25'
              }`}
            >
              {item.name}
            </button>
          ))}
        </div>
      ) : (
        <p className="mt-3 text-[15px] text-white/85">{t('noTopics')}</p>
      )}
    </ArenaPanel>
  );
}

function ModeCard({ mode, selected, onPick, questions }: { mode: ArenaMode; selected: boolean; onPick: () => void; questions: number }) {
  const t = useTranslations('student.arena');
  return (
    <label
      className={`relative flex cursor-pointer touch-manipulation flex-col gap-1 rounded-[calc(20px*var(--tenant-radius-scale,1))] p-4 transition-colors duration-150 has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-white ${
        selected ? 'bg-white text-site-ink shadow-[0_5px_0_var(--site-lift)]' : 'bg-site-night/80 text-white hover:bg-site-night'
      }`}
    >
      <input type="radio" name="arena-mode" value={mode} checked={selected} onChange={onPick} className="sr-only" />
      <span className="font-display text-xl font-bold">{t(`mode.${mode}.name`)}</span>
      <span className={`text-[15px] ${selected ? 'text-site-text-2' : 'text-white/85'}`}>{t(`mode.${mode}.text`, { count: questions })}</span>
    </label>
  );
}

function Searching({ waitedSeconds, onCancel, cancelling }: { waitedSeconds: number; onCancel: () => void; cancelling: boolean }) {
  const t = useTranslations('student.arena');
  return (
    <ArenaPanel className="flex flex-col items-center gap-3 py-8 text-center">
      <img src="/site/mascot-rocket.webp" alt="" width={120} height={120} className="size-24 object-contain motion-safe:animate-pulse" />
      <h2 className="font-display text-xl font-bold" role="status">
        {t('searching')}
      </h2>
      <p className="num text-[15px] text-white/85">{t('searchingWaited', { count: waitedSeconds })}</p>
      <button type="button" disabled={cancelling} onClick={onCancel} className={`${BTN_NAVY} bg-white/15 text-white shadow-none ${FOCUS_LIGHT}`}>
        {t('cancel')}
      </button>
    </ArenaPanel>
  );
}

function JoinError({ error }: { error: unknown }) {
  // Lỗi thiết bị và quyền học có màn xử lý riêng (đổi máy, nhập mã gia hạn); lỗi khác là câu báo theo mã. Đặt trong thẻ trắng: các màn đó vẽ cho nền sáng.
  return (
    <div className="rounded-2xl bg-white p-3 text-site-ink">
      <StudentError error={error} />
    </div>
  );
}

function RecentCard({ recent }: { recent: ArenaRecent[] }) {
  const t = useTranslations('student.arena');
  const format = useFormatter();
  return (
    <ArenaPanel className="self-start">
      <h2 className="mb-3 font-display text-base font-bold">{t('recentTitle')}</h2>
      {recent.length === 0 ? (
        <p className="text-[15px] text-white/85">{t('recentEmpty')}</p>
      ) : (
        <ul className="flex flex-col gap-2">
          {recent.map((match) => (
            <li key={match.matchId} className="flex items-center gap-3 rounded-xl bg-white/10 px-3 py-2">
              <span
                className={`grid size-9 shrink-0 place-items-center rounded-full font-display text-sm font-bold ${
                  match.result === 'WIN' ? 'bg-site-green text-white' : match.result === 'DRAW' ? 'bg-white text-site-ink' : 'bg-site-red-soft text-site-red-ink'
                }`}
              >
                <span aria-hidden="true">{t(`resultLetter.${match.result ?? 'LOSS'}`)}</span>
                <span className="sr-only">{t(`resultName.${match.result ?? 'LOSS'}`)}</span>
              </span>
              <span className="min-w-0 flex-1">
                <span className="block truncate font-display text-[15px] font-semibold">{match.topicName}</span>
                <span className="block text-sm text-site-night-text">
                  {t(`mode.${match.mode === 'GROUP' ? 'GROUP' : 'DUEL'}.name`)}
                  {match.mode === 'GROUP' ? ` · ${t('placement', { place: match.placement ?? 0 })}` : ''}
                </span>
              </span>
              <span className="num shrink-0 text-right font-display text-[15px] font-bold">
                {match.ranked ? (
                  <span className="text-site-reward-light">{(match.ratingDelta ?? 0) === 0 ? '0' : `${(match.ratingDelta ?? 0) > 0 ? '+' : '−'}${format.number(Math.abs(match.ratingDelta ?? 0))}`}</span>
                ) : (
                  <span className="text-sm font-semibold text-site-night-text">{t('friendly')}</span>
                )}
              </span>
            </li>
          ))}
        </ul>
      )}
    </ArenaPanel>
  );
}
