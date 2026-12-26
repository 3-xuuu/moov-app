'use client';

import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useEffect, useId, useRef, useState } from 'react';
import type { ListeningAudio, ListeningAudioRequest, ListeningQuote } from '@/features/activities/listening/api';
import { audioState, canCreate, creditsFor, type AudioState } from '@/features/activities/listening/bulk';
import { guessLanguage, normalizeLine, scriptHash } from '@/features/activities/listening/script';
import { isRecord } from '@/features/activities/types';
import { api, ApiError } from '@/shared/api/http';
import { BUTTON_BASE, Button, CREDIT_BUTTON } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ISSUE_OPTIONS_KEY } from '../issueOptions';
import { WALLET_KEY } from '../wallet/queries';
import { courseKey, type CourseTree } from './courseTree';

/** Tham số URL mở hộp: `all` là cả khoá, hay id một bài học để chọn sẵn riêng bài đó. */
const PARAM = 'listening-audio';
export const listeningAudioHref = (courseId: string, lessonId?: string) => `/admin/courses/${courseId}?${PARAM}=${lessonId ?? 'all'}`;

type Line = { voice: 'female' | 'male'; text: string };
type Item = { id: string; title: string; lessonId: string; lessonTitle: string; lines: Line[]; chars: number; state: AudioState };
/** Bài tập ở Studio (`ActivityService.ActivityView`); `schema.d.ts` có một `ActivityView` khác của học sinh trùng tên nên khai tay. */
type Activity = { title: string; points: number; section: string | null; content: unknown };
type Progress = 'waiting' | 'running' | 'done' | 'failed' | 'changed';

/** Lỗi của cả trung tâm chứ không của riêng một bài: dừng hẳn, làm tiếp cũng hỏng. */
const FATAL = new Set(['READ_ALOUD_OFF', 'READ_ALOUD_NOT_APPLICABLE', 'READ_ALOUD_NEEDS_PAYMENT', 'OWNER_REQUIRED', 'INSUFFICIENT_CREDIT', 'RATE_LIMITED', 'QUOTA_EXCEEDED', 'CENTER_NOT_ACTIVE']);
const READ_AT_ONCE = 6;

const activityPath = (courseId: string, activityId: string) => `/api/admin/courses/${courseId}/activities/${activityId}`;
const listeningOf = (tree: CourseTree) =>
  (tree.modules ?? []).flatMap((module) => (module.lessons ?? []).flatMap((lesson) => (lesson.activities ?? []).filter((activity) => activity.type === 'LISTENING').map((activity) => ({ lesson, activity }))));

function linesOf(content: unknown): Line[] {
  const script: unknown = isRecord(content) ? content.script : null;
  return Array.isArray(script) ? script.filter(isRecord).map((line) => ({ voice: line.voice === 'male' ? 'male' : 'female', text: typeof line.text === 'string' ? line.text : '' })) : [];
}

async function readItem(courseId: string, { lesson, activity }: ReturnType<typeof listeningOf>[number]): Promise<Item> {
  const { content } = await api.get<Activity>(activityPath(courseId, activity.id ?? ''));
  const lines = linesOf(content);
  const saved: Record<string, unknown> = isRecord(content) ? content : {};
  const text = (value: unknown) => (typeof value === 'string' && value !== '' ? value : null);
  return {
    id: activity.id ?? '',
    title: activity.title ?? '',
    lessonId: lesson.id ?? '',
    lessonTitle: lesson.title ?? '',
    lines,
    chars: lines.reduce((sum, line) => sum + normalizeLine(line.text).length, 0),
    state: audioState({ lines, mediaId: text(saved.audioMediaId), savedHash: text(saved.audioScriptHash), hash: await scriptHash(lines) }),
  };
}

/** Nút ở trang khoá, chỉ hiện khi khoá có bài nghe; hộp mở theo tham số URL nên trình soạn bài và lỗi xuất bản dẫn thẳng vào được. */
export function ListeningAudioButton({ courseId, tree }: { courseId: string; tree: CourseTree }) {
  const t = useTranslations('centerAdmin.studio.listeningAudio');
  const router = useRouter();
  const pathname = usePathname();
  const scope = useSearchParams().get(PARAM);
  const count = listeningOf(tree).length;
  if (count === 0) return null;
  return (
    <>
      <Button onClick={() => router.replace(listeningAudioHref(courseId), { scroll: false })}>{t('open', { count })}</Button>
      {scope !== null ? <ListeningAudioDialog courseId={courseId} tree={tree} scope={scope} onClose={() => router.replace(pathname, { scroll: false })} /> : null}
    </>
  );
}

/**
 * Tạo âm thanh cho nhiều bài nghe một lần: chọn bài, xem tổng ký tự và tổng code, rồi tạo LẦN LƯỢT bằng đúng đường của từng bài (`POST /api/admin/ai/listening-audio`). Lần lượt để phần
 * ký tự dư của bài trước dùng cho bài sau, nên tổng code bằng giá đã báo. Đóng trang giữa chừng không mất tiền: bài đã xong đã gắn, bài đã tạo mà chưa kịp gắn thì lần sau dùng lại miễn phí.
 */
function ListeningAudioDialog({ courseId, tree, scope, onClose }: { courseId: string; tree: CourseTree; scope: string; onClose: () => void }) {
  const t = useTranslations('centerAdmin.studio.listeningAudio');
  const tAudio = useTranslations('centerAdmin.activityEditor.listening.audio');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  /** null: theo lựa chọn sẵn (mọi bài tạo được trong phạm vi mở hộp). */
  const [picked, setPicked] = useState<ReadonlySet<string> | null>(null);
  const [progress, setProgress] = useState<Record<string, Progress> | null>(null);
  const [running, setRunning] = useState(false);
  const [stopping, setStopping] = useState(false);
  const [stopReason, setStopReason] = useState<string | null>(null);
  const stop = useRef(false);
  // Cùng `requestId` thì không tính tiền hai lần: giữ mã của một bài tới khi api trả lời dứt khoát.
  const requests = useRef(new Map<string, string>());

  useEffect(() => {
    const dialog = ref.current;
    if (dialog && !dialog.open) dialog.showModal();
    return () => {
      stop.current = true;
      dialog?.close();
    };
  }, []);
  useEffect(() => {
    if (!running) return;
    const warn = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [running]);

  const list = useQuery({
    queryKey: ['admin', 'listening-audio', courseId],
    queryFn: async () => {
      const quote = await api.get<ListeningQuote>('/api/admin/ai/listening-audio/quote', { chars: 0 });
      const nodes = listeningOf(tree);
      const items: Item[] = [];
      for (let from = 0; from < nodes.length; from += READ_AT_ONCE) items.push(...(await Promise.all(nodes.slice(from, from + READ_AT_ONCE).map((node) => readItem(courseId, node)))));
      return { quote, items };
    },
    staleTime: 0,
    gcTime: 0,
    refetchOnMount: 'always',
  });

  const items = list.data?.items ?? [];
  const quote = list.data?.quote;
  const open = items.filter((item) => canCreate(item.state));
  const inScope = open.filter((item) => scope === 'all' || item.lessonId === scope);
  const chosen = open.filter((item) => (picked ? picked.has(item.id) : inScope.includes(item)));
  const chars = chosen.reduce((sum, item) => sum + item.chars, 0);
  const credits = quote ? creditsFor(chars, quote.leftoverChars, quote.charsPerCredit) : 0;
  const owner = quote != null && quote.centerCredits !== null;
  const short = owner ? Math.max(0, credits - (quote.centerCredits ?? 0)) : 0;
  const payable = credits === 0 || (owner && short === 0);
  const number = (value: number) => format.number(value);
  const select = (ids: string[]) => setPicked(new Set(ids));
  const toggle = (ids: string[], on: boolean) => {
    const next = new Set(chosen.map((item) => item.id));
    for (const id of ids) if (on) next.add(id); else next.delete(id);
    setPicked(next);
  };

  /** Gắn file vào bài: đọc lại bài ngay trước khi ghi để không đè phần người khác vừa sửa; lời băng đã đổi thì không gắn file cũ. */
  async function attach(item: Item, audio: ListeningAudio): Promise<boolean> {
    const latest = await api.get<Activity>(activityPath(courseId, item.id));
    if (!isRecord(latest.content) || (await scriptHash(linesOf(latest.content))) !== audio.scriptHash) return false;
    const next = await api.put<CourseTree>(activityPath(courseId, item.id), {
      type: 'LISTENING',
      title: latest.title,
      points: latest.points,
      section: latest.section,
      content: { ...latest.content, audioMediaId: audio.mediaId, audioScriptHash: audio.scriptHash },
    });
    queryClient.setQueryData(courseKey(courseId), next);
    return true;
  }

  async function start() {
    if (!quote || running) return;
    const queue = chosen;
    let left = quote.leftoverChars;
    let budget = credits;
    let failures = 0;
    stop.current = false;
    setStopping(false);
    setStopReason(null);
    setRunning(true);
    setProgress(Object.fromEntries(queue.map((item) => [item.id, 'waiting'])));
    const mark = (id: string, value: Progress) => setProgress((old) => ({ ...old, [id]: value }));
    for (const item of queue) {
      if (stop.current) break;
      mark(item.id, 'running');
      const requestId = requests.current.get(item.id) ?? crypto.randomUUID();
      requests.current.set(item.id, requestId);
      try {
        const body: ListeningAudioRequest = {
          requestId,
          language: guessLanguage(item.lines.map((line) => line.text).join(' ')),
          lines: item.lines,
          // Không bao giờ vượt tổng code người bấm đã đồng ý.
          acceptedCredits: Math.min(budget, creditsFor(item.chars, left, quote.charsPerCredit)),
        };
        const audio = await api.post<ListeningAudio>('/api/admin/ai/listening-audio', body);
        requests.current.delete(item.id);
        left = audio.leftoverChars;
        budget = Math.max(0, budget - audio.creditsUsed);
        mark(item.id, (await attach(item, audio)) ? 'done' : 'changed');
        failures = 0;
      } catch (error) {
        const known = error instanceof ApiError && error.code !== 'NETWORK' && error.code !== 'LISTENING_AUDIO_IN_PROGRESS' && (error.status < 500 || error.code === 'AI_FAILED');
        if (known) requests.current.delete(item.id);
        mark(item.id, 'failed');
        failures += 1;
        if (error instanceof ApiError && (FATAL.has(error.code) || error.status === 401)) {
          setStopReason(error.code === 'READ_ALOUD_NEEDS_PAYMENT' || error.code === 'OWNER_REQUIRED' ? t('priceChanged') : error.code === 'RATE_LIMITED' ? t('hourly') : errorText(error));
          break;
        }
        // Hai bài liền nhau cùng hỏng thì máy đọc đang trục trặc: dừng để khỏi chờ vô ích.
        if (failures >= 2) {
          setStopReason(t('twoFailed'));
          break;
        }
      }
    }
    setRunning(false);
    setStopping(false);
    void queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
    void queryClient.invalidateQueries({ queryKey: ['admin', 'activity', courseId] });
    void queryClient.invalidateQueries({ queryKey: ['admin', 'media'] });
    void queryClient.invalidateQueries({ queryKey: WALLET_KEY });
    void queryClient.invalidateQueries({ queryKey: ISSUE_OPTIONS_KEY });
  }

  /** Quay lại bước chọn với giá mới, chọn sẵn các bài chưa xong. */
  async function again() {
    const rest = Object.entries(progress ?? {}).flatMap(([id, state]) => (state === 'done' ? [] : [id]));
    await list.refetch();
    select(rest);
    setProgress(null);
    setStopReason(null);
  }

  const states = Object.values(progress ?? {});
  const done = states.filter((state) => state === 'done').length;
  const unfinished = states.length - done;
  const settled = states.filter((state) => state !== 'waiting' && state !== 'running').length;
  const current = running ? items.find((item) => progress?.[item.id] === 'running') : undefined;
  const shown = progress ? items.filter((item) => progress[item.id]) : items;
  const lessons = [...new Set(shown.map((item) => item.lessonId))].map((id) => ({ id, items: shown.filter((item) => item.lessonId === id) }));

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault();
        if (!running) onClose();
      }}
      className="m-auto flex max-h-[92dvh] w-[min(94vw,640px)] flex-col rounded-[var(--radius-card)] border border-border bg-surface p-0 text-ink shadow-xl backdrop:bg-[rgba(11,22,52,0.5)]"
    >
      <div className="px-4 pt-5 pb-3 sm:px-6">
        <h2 id={titleId} className="text-xl leading-7 font-bold">
          {t('title')}
        </h2>
        <p className="mt-1 text-sm text-muted">{progress ? (running ? t('keepOpen') : t('finishedHint')) : t('intro')}</p>
      </div>

      <div className="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto border-y border-rule px-4 py-4 sm:px-6">
        {list.isPending || (list.isFetching && !progress && !list.data) ? (
          <p role="status" className="text-sm text-muted">
            {t('loading')}
          </p>
        ) : list.isError || !quote ? (
          <>
            <Notice tone="error">{errorText(list.error)}</Notice>
            <Button className="self-start" onClick={() => void list.refetch()}>
              {tAudio('retry')}
            </Button>
          </>
        ) : (
          <>
            {!quote.available ? <Notice tone="info">{tAudio('unavailable')}</Notice> : null}
            {progress ? (
              <div className="flex flex-col gap-2">
                <p role="status" className="text-sm font-semibold">
                  {current ? t('running', { n: settled + 1, total: states.length, title: current.title }) : t('result', { done, total: states.length })}
                </p>
                <ProgressBar done={settled} total={states.length} label={t('title')} />
                {stopReason ? <Notice tone="warning">{stopReason}</Notice> : null}
              </div>
            ) : open.length > 0 ? (
              <label className="flex min-h-11 items-center gap-3 text-[15px] font-semibold">
                <Check checked={chosen.length === open.length} mixed={chosen.length > 0 && chosen.length < open.length} onChange={(on) => select(on ? open.map((item) => item.id) : [])} />
                {t('all', { count: open.length })}
              </label>
            ) : (
              <Notice tone="success">{t('nothing')}</Notice>
            )}
            {lessons.map((lesson) => {
              const usable = lesson.items.filter((item) => canCreate(item.state));
              const on = usable.filter((item) => chosen.includes(item)).length;
              return (
                <fieldset key={lesson.id} className="min-w-0 rounded-[var(--radius-card)] border border-border px-3 pb-1">
                  <legend className="max-w-full px-1 text-sm font-semibold">
                    {!progress && usable.length > 1 ? (
                      <label className="flex min-h-11 items-center gap-2">
                        <Check
                          checked={on === usable.length}
                          mixed={on > 0 && on < usable.length}
                          onChange={(value) =>
                            toggle(
                              usable.map((item) => item.id),
                              value,
                            )
                          }
                        />
                        {lesson.items[0].lessonTitle}
                      </label>
                    ) : (
                      lesson.items[0].lessonTitle
                    )}
                  </legend>
                  <ul className="divide-y divide-rule">
                    {lesson.items.map((item) => {
                      const state = progress?.[item.id];
                      const usableItem = canCreate(item.state);
                      const label = (
                        <span className="min-w-0 flex-1">
                          <span className="block break-words">{item.title || t('untitled')}</span>
                          <span className={`num block text-[13px] ${!state && item.state === 'stale' ? 'text-pill-warning-ink' : 'text-muted'}`}>
                            {state ? tAudio('chars', { n: number(item.chars) }) : usableItem ? t('row', { chars: number(item.chars), state: t(`state.${item.state}`) }) : t(`state.${item.state}`)}
                          </span>
                        </span>
                      );
                      return (
                        <li key={item.id}>
                          {state ? (
                            <div className="flex min-h-12 items-center gap-3 py-1.5 text-sm">
                              {label}
                              <span className={`shrink-0 text-[13px] font-semibold ${state === 'done' ? 'text-pill-positive-ink' : state === 'failed' ? 'text-negative' : state === 'changed' ? 'text-pill-warning-ink' : 'text-muted'}`}>
                                {!running && state === 'waiting' ? t('progress.skipped') : t(`progress.${state}`)}
                              </span>
                            </div>
                          ) : (
                            <label className={`flex min-h-12 items-center gap-3 py-1.5 text-sm ${usableItem ? '' : 'text-muted'}`}>
                              <Check checked={usableItem && chosen.includes(item)} disabled={!usableItem} onChange={(value) => toggle([item.id], value)} />
                              {label}
                            </label>
                          )}
                        </li>
                      );
                    })}
                  </ul>
                </fieldset>
              );
            })}
          </>
        )}
      </div>

      <div className="flex flex-col gap-3 px-4 py-4 sm:px-6">
        {!progress && quote?.available && chosen.length > 0 ? (
          <>
            <dl className="num grid grid-cols-[1fr_auto] gap-x-4 gap-y-1 text-sm">
              {(
                [
                  [t('selected', { count: chosen.length }), tAudio('chars', { n: number(chars) })],
                  [tAudio('leftover'), tAudio('chars', { n: number(quote.leftoverChars) })],
                  ...(credits > 0 ? [[tAudio('buy'), tAudio('buyValue', { credits, chars: number(credits * quote.charsPerCredit) })]] : [[tAudio('after'), tAudio('chars', { n: number(quote.leftoverChars - chars) })]]),
                  ...(credits > 0 && owner ? [[tAudio('balance'), tAudio('credits', { credits: quote.centerCredits ?? 0 })]] : []),
                ] as [string, string][]
              ).map(([label, value]) => (
                <div key={label} className="contents">
                  <dt className="text-muted">{label}</dt>
                  <dd className="text-right font-semibold">{value}</dd>
                </div>
              ))}
            </dl>
            {credits > 0 && !owner ? <Notice tone="warning">{t('ownerOnly')}</Notice> : null}
            {short > 0 ? <Notice tone="warning">{t('short', { credits: short })}</Notice> : null}
          </>
        ) : null}
        <div className="flex flex-wrap justify-end gap-2">
          {running ? (
            <Button
              disabled={stopping}
              onClick={() => {
                stop.current = true;
                setStopping(true);
              }}
            >
              {stopping ? t('stopping') : t('stop')}
            </Button>
          ) : (
            <Button onClick={onClose}>{t('close')}</Button>
          )}
          {progress && !running && unfinished > 0 ? (
            <Button variant="primary" pending={list.isFetching} onClick={() => void again()}>
              {t('retry', { count: unfinished })}
            </Button>
          ) : null}
          {!progress && quote?.available && open.length > 0 ? (
            short > 0 ? (
              <Link href="/admin/wallet/topup" className={`${BUTTON_BASE} ${CREDIT_BUTTON}`}>
                {tAudio('topup')}
              </Link>
            ) : (
              <Button variant={credits > 0 ? 'credit' : 'primary'} className="!h-auto min-h-10" disabled={chosen.length === 0 || !payable || list.isFetching} onClick={() => void start()}>
                {credits > 0 ? t('payAndCreate', { credits, count: chosen.length }) : t('create', { count: chosen.length })}
              </Button>
            )
          ) : null}
        </div>
      </div>
    </dialog>
  );
}

function Check({ checked, mixed = false, disabled = false, onChange }: { checked: boolean; mixed?: boolean; disabled?: boolean; onChange: (on: boolean) => void }) {
  const ref = useRef<HTMLInputElement>(null);
  useEffect(() => {
    if (ref.current) ref.current.indeterminate = mixed;
  }, [mixed]);
  return <input ref={ref} type="checkbox" className="size-5 shrink-0 accent-primary" checked={checked} disabled={disabled} onChange={(event) => onChange(event.target.checked)} />;
}
