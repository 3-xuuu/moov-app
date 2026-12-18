'use client';

import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useRef, useState, useSyncExternalStore, type MutableRefObject } from 'react';
import { ApiError, apiBytes, apiRequest } from '@/shared/api/http';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { useOnline } from '@/features/student/ui/pwa/pwa';
import { useOfflineStudentId } from '@/features/student/offline/useOfflineStudent';
import { BlockView } from '../BlockView';
import { ProjectWorkspace } from '../ProjectWorkspace';
import { SavedChecksNote, useSavedChecks, type ProjectCheck } from '../projectChecks';
import type { PlayerProps } from '../player';
import type { JrRubric } from '../types';
import { loadDraft, removeDraft, storeDraft } from '../stage/localDraft';
import { JrLicense } from './JrLicense';
import { JrFrame, type JrPhase } from './JrFrame';
import type { JrHost, JrMode } from './jrHost';
import { jrDeviceFor, jrFrameMode, type JrDevice } from './jrDevice';
import { exportBytes, importProject, type JrState } from './jrProject';

/** Tự lưu khi có thay đổi: mỗi 60 giây (như Sân khấu Khối). Lưu tay và lưu trước khi nộp thì lưu ngay. */
const AUTOSAVE_MS = 60_000;

type SaveState = 'idle' | 'dirty' | 'saving' | 'saved' | 'conflict' | 'error' | 'offline';

const subscribeDevice = (onChange: () => void) => {
  window.addEventListener('resize', onChange);
  window.addEventListener('orientationchange', onChange);
  return () => {
    window.removeEventListener('resize', onChange);
    window.removeEventListener('orientationchange', onChange);
  };
};
// Chuỗi nguyên thuỷ cho useSyncExternalStore (object mới mỗi lần đọc sẽ lặp vô hạn).
const readDevice = (): JrDevice => jrDeviceFor({ width: window.innerWidth, screenShortSide: Math.min(window.screen.width, window.screen.height) || 0, touch: navigator.maxTouchPoints > 0 });

/** Thiết bị của em theo cỡ cửa sổ VÀ cỡ màn hình (không theo user-agent: iPadOS Safari báo là Mac). Xem `jrDevice.ts`. */
export function useJrDevice(): JrDevice {
  return useSyncExternalStore(subscribeDevice, readDevice, () => 'edit');
}

/** Các tiêu chí của bài (công khai) kèm kết quả sau khi nộp. */
export function JrRubricList({ rubric, checks, saved = false }: { rubric: JrRubric; checks: ProjectCheck[] | null; saved?: boolean }) {
  const t = useTranslations('student.learn.jr');
  const items: { kind: string; name: string }[] = [
    ...(rubric.minSprites > 0 ? [{ kind: 'SPRITES', name: String(rubric.minSprites) }] : []),
    ...(rubric.minPages > 0 ? [{ kind: 'PAGES', name: String(rubric.minPages) }] : []),
    ...rubric.requiredOpcodes.map((name) => ({ kind: 'BLOCK', name })),
    ...(rubric.minBlocks > 0 ? [{ kind: 'MIN_BLOCKS', name: String(rubric.minBlocks) }] : []),
  ];
  if (items.length === 0) return null;
  return (
    <section aria-label={t('rubric')} className="rounded-lg border border-control bg-surface p-3">
      <h3 className="mb-1.5 text-sm font-semibold">{t('rubric')}</h3>
      <ul className="flex flex-col gap-1 text-sm">
        {items.map((item) => {
          const result = checks?.find((c) => c.kind === item.kind && c.name === item.name);
          return (
            <li key={`${item.kind}:${item.name}`} className="flex items-start gap-2">
              <span aria-hidden="true" className={result?.ok ? 'text-positive' : 'text-muted'}>{result ? (result.ok ? '✓' : '✗') : '○'}</span>
              <span>{t(`need.${item.kind}`, { name: t.has(`opcode.${item.name}`) ? t(`opcode.${item.name}`) : item.name })}</span>
              {result ? <span className="sr-only">{result.ok ? t('ok') : t('notOk')}</span> : null}
            </li>
          );
        })}
      </ul>
      {saved && checks ? <SavedChecksNote checks={checks} /> : null}
    </section>
  );
}

type Loaded = { buffer: ArrayBuffer | null; version: number; saved: boolean };

async function fetchProject(base: string): Promise<Loaded> {
  try {
    const { data, headers } = await apiBytes(`${base}/project.json`);
    return { buffer: data, version: Number(headers.get('X-Project-Version') ?? '0') || 0, saved: headers.get('X-Project-Saved') === 'true' };
  } catch (error) {
    // Chưa có dự án và bài không có dự án mẫu: mở trang trống.
    if (error instanceof ApiError && error.code === 'JR_PROJECT_EMPTY') return { buffer: null, version: 0, saved: false };
    throw error;
  }
}

/** Lỗi lưu mà thử lại y nguyên không đổi được kết quả: dừng tự lưu, báo em. */
const FINAL_SAVE_ERRORS = new Set(['PROJECT_VERSION_CONFLICT', 'JR_PROJECT_INVALID', 'JR_PROJECT_TOO_LARGE', 'JR_PROJECT_UNREADABLE']);
/** Lỗi lưu kèm lý do của máy chủ (hiện cho em). */
const REJECTED = new Set(['JR_PROJECT_INVALID', 'JR_PROJECT_TOO_LARGE', 'JR_PROJECT_UNREADABLE']);

/**
 * Bài Sân khấu Bé (loại `BLOCK_JR`, Nhóm 10 J2). Trình soạn chạy trong iframe cách ly (`JrFrame`, `jrHost`); app nạp dự án của em (đã lưu, hay dự án mẫu của bài) dạng "moov-jr v1" (`jrProject`),
 * tự lưu và lưu lại khi em bấm Lưu. Nộp bài do `ActivityRunner` làm: nó gọi `flushRef` (lưu nốt) rồi `POST .../jr/submit`; server chấm trên chính file đã lưu, không tin gì từ trình duyệt.
 * Trình soạn sửa được từ 600 px (tablet dọc/ngang, laptop nhỏ); điện thoại chỉ chơi (mode `look`). Không có `context` (xem trước ở Studio) thì chỉ hiện đề và tiêu chí.
 */
export function BlockJrPlayer({ activity, feedback, onChange, context, flushRef, fill }: PlayerProps<'BLOCK_JR'> & { flushRef?: MutableRefObject<(() => Promise<void>) | null> }) {
  const t = useTranslations('student.learn.jr');
  const saved = useSavedChecks();
  // Sau khi nộp: kết quả chấm; trước đó: tiêu chí theo bản đã lưu gần nhất (gợi ý tất định, H1).
  const checks = feedback?.appChecks ?? saved.checks;
  return (
    <ProjectWorkspace
      live={Boolean(context)}
      fill={fill}
      aside={
        <>
          <BlockView blocks={activity.prompt} />
          <JrRubricList rubric={activity.rubric} checks={checks} saved={!feedback?.appChecks} />
        </>
      }
    >
      {context ? <Jr courseId={context.courseId} activityId={context.activityId} done={feedback !== null} onChange={onChange} flushRef={flushRef} onChecks={saved.report} onLoaded={saved.refresh} fill={fill} /> : <p className="text-sm text-muted">{t('previewOnly')}</p>}
    </ProjectWorkspace>
  );
}

/** Thẻ báo vì sao chưa sửa được, chữ riêng cho điện thoại, tablet dọc, cửa sổ hẹp (không còn "điện thoại" trên tablet). Icon + chữ, nền tương phản AA. */
function DeviceNotice({ device, hasDraft }: { device: JrDevice; hasDraft: boolean }) {
  const t = useTranslations('student.learn.jr');
  const key = hasDraft ? 'lookDraft' : device === 'rotate' ? 'rotateOnly' : device === 'narrow' ? 'narrowOnly' : 'lookOnly';
  return (
    <p role="note" className="flex items-start gap-3 rounded-lg bg-accent-soft px-4 py-3 text-base text-accent-ink">
      <svg aria-hidden="true" viewBox="0 0 24 24" className="mt-0.5 size-6 shrink-0 motion-safe:animate-pulse" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        {device === 'narrow' ? <path d="M4 4h6v16H4zM14 8h6M14 12h6M14 16h6" /> : <path d="M3 9a4 4 0 0 1 4-4h10a4 4 0 0 1 4 4v6a4 4 0 0 1-4 4H7a4 4 0 0 1-4-4zM12 5v14" />}
      </svg>
      <span>{t(key)}</span>
    </p>
  );
}

/** Thay sân khấu trống: nói rõ chưa có gì để chơi và em làm gì tiếp (xoay máy, đổi máy). */
function EmptyStage({ device }: { device: JrDevice }) {
  const t = useTranslations('student.learn.jr');
  return (
    <div className="grid min-h-48 place-items-center rounded-lg border-2 border-dashed border-control bg-surface px-4 py-8 text-center text-base text-ink">
      <p className="max-w-sm font-medium">{t(device === 'look' ? 'emptyPhone' : 'emptyTablet')}</p>
    </div>
  );
}

function Jr({ courseId, activityId, done, onChange, flushRef, onChecks, onLoaded, fill }: {
  courseId: string;
  activityId: string;
  done: boolean;
  onChange: PlayerProps<'BLOCK_JR'>['onChange'];
  flushRef?: MutableRefObject<(() => Promise<void>) | null>;
  onChecks: (checks: ProjectCheck[] | undefined) => void;
  /** Đã nạp dự án từ máy chủ (mở bài, thử lại, lấy bản mới): đọc lại tiêu chí theo bản đã lưu. */
  onLoaded: (base: string) => void;
  fill?: boolean;
}) {
  const t = useTranslations('student.learn.jr');
  const online = useOnline();
  const device = useJrDevice();
  const wide = device === 'edit';
  // Đổi chế độ (xoay máy tính bảng / đổi cỡ cửa sổ) dựng lại khung: lưu nốt phần em vừa sửa TRƯỚC khi đổi.
  const [mode, setMode] = useState<JrMode>(wide ? 'edit' : 'look');
  const studentId = useOfflineStudentId();
  const studentRef = useRef(studentId);
  useEffect(() => {
    studentRef.current = studentId;
  });
  const base = `/api/student/courses/${courseId}/activities/${activityId}/jr`;

  const host = useRef<JrHost | null>(null);
  const version = useRef(0);
  const dirty = useRef(false);
  const inflight = useRef<Promise<void> | null>(null);
  const timer = useRef<number | null>(null);
  const [phase, setPhase] = useState<JrPhase>('loading');
  const [save, setSave] = useState<SaveState>('idle');
  const [saveError, setSaveError] = useState<string | null>(null);
  const [reloads, setReloads] = useState(0);
  const [hasDraft, setHasDraft] = useState(false);
  // Chưa có dự án nào (em chưa lưu, bài không có dự án mẫu): chế độ chỉ chơi không có gì để chơi, báo rõ thay vì để sân khấu trống.
  const [noProject, setNoProject] = useState(false);
  const [exited, setExited] = useState(false);
  // Bản của em khi lưu bị xung đột: giữ để em tải về trước khi bỏ nó và lấy bản mới.
  const [mine, setMine] = useState<ArrayBuffer | null>(null);
  const onChangeRef = useRef(onChange);
  const onChecksRef = useRef(onChecks);
  const onLoadedRef = useRef(onLoaded);
  useEffect(() => {
    onChangeRef.current = onChange;
    onChecksRef.current = onChecks;
    onLoadedRef.current = onLoaded;
  });

  const clearTimer = () => {
    if (timer.current !== null) window.clearTimeout(timer.current);
    timer.current = null;
  };

  const performSave = useCallback(async () => {
    const current = host.current;
    if (!current || mode !== 'edit') return;
    dirty.current = false;
    setSave('saving');
    setSaveError(null);
    let data: ArrayBuffer | null = null;
    try {
      const state = await current.flush();
      data = state ? exportBytes(state) : null;
      // Trình soạn chưa ghi dự án nào (em chưa chạm gì): không có gì để lưu.
      if (!data) {
        setSave('idle');
        return;
      }
      const result = await apiRequest<{ version: number; checks?: ProjectCheck[] }>(`${base}/project`, { method: 'PUT', bytes: data, headers: { 'X-Project-Version': String(version.current) } });
      version.current = result.version;
      onChecksRef.current(result.checks);
      current.rebase(state);
      if (studentRef.current) await removeDraft(studentRef.current, courseId, activityId);
      setHasDraft(false);
      setMine(null);
      setSave(dirty.current ? 'dirty' : 'saved');
      setNoProject(false);
      onChangeRef.current({});
    } catch (error) {
      dirty.current = true;
      if (error instanceof ApiError && error.code === 'PROJECT_VERSION_CONFLICT') {
        setSave('conflict');
        setMine(data);
      } else if (error instanceof ApiError && REJECTED.has(error.code)) {
        setSave('error');
        setSaveError(error.message);
      } else {
        setSave(error instanceof ApiError && error.code === 'NETWORK' ? 'offline' : 'error');
        // Không lưu được lên máy chủ: giữ bản nháp trên máy để em không mất bài, tự thử lại ở lần lưu kế tiếp.
        if (data && studentRef.current) setHasDraft(await storeDraft(studentRef.current, courseId, activityId, version.current, data));
      }
      throw error;
    }
  }, [base, mode, courseId, activityId]);

  /** Lưu NGAY (nếu có gì chưa lưu): đợi lần lưu đang bay rồi lưu tiếp phần sửa thêm trong lúc đó; ném lỗi khi không lưu được (nộp bài dừng lại). */
  const flush = useCallback(async () => {
    clearTimer();
    // Chế độ chơi không lưu được, và khung chưa sẵn sàng (đang mở hay mở lỗi) thì không có gì để lấy dự án: báo rõ thay vì quay vòng rồi ném lỗi trống.
    // Bản nháp trên máy (nếu có) vẫn còn nguyên.
    if (dirty.current && (mode !== 'edit' || !host.current)) throw new ApiError(0, mode === 'edit' ? 'JR_NOT_READY' : 'JR_DRAFT_PENDING', '');
    for (let round = 0; round < 3; round += 1) {
      if (inflight.current) {
        try {
          await inflight.current;
        } catch {
          // Lỗi của lần lưu đó đã hiện ra; vòng sau thử lại nếu còn thay đổi.
        }
      }
      if (!dirty.current) return;
      const run = performSave().finally(() => {
        if (inflight.current === run) inflight.current = null;
      });
      inflight.current = run;
      await run;
    }
    if (dirty.current) throw new ApiError(0, 'SAVE_FAILED', '');
  }, [performSave, mode]);

  useEffect(() => {
    // Chế độ chơi: không lưu, nhưng vẫn chặn nộp khi máy còn bản nháp mới hơn bản trên máy chủ (`flush` ném JR_DRAFT_PENDING), để em không nộp bản cũ.
    if (flushRef) flushRef.current = flush;
    return () => {
      if (flushRef) flushRef.current = null;
    };
  }, [flushRef, flush, mode]);

  const scheduleAutosave = useCallback(() => {
    const arm = () => {
      if (timer.current !== null) return;
      timer.current = window.setTimeout(() => {
        timer.current = null;
        // Lỗi mạng hay máy chủ: thử lại ở nhịp sau (bản nháp trên máy đã giữ phần vừa sửa). Xung đột và dự án không hợp lệ thì dừng: tự thử lại không đổi được kết quả.
        flush().catch((error: unknown) => {
          const final = error instanceof ApiError && FINAL_SAVE_ERRORS.has(error.code);
          if (!final) arm();
        });
      }, AUTOSAVE_MS);
    };
    arm();
  }, [flush]);

  // Lấy dự án cho khung: dự án đã lưu hay dự án mẫu, hoặc bản nháp trên máy nếu mới hơn (lần trước lưu lỗi).
  const loadProject = useCallback(
    async (cancelled: () => boolean): Promise<JrState | null> => {
      const loaded = await fetchProject(base);
      if (cancelled()) return null;
      onLoadedRef.current(base);
      version.current = loaded.version;
      let state = loaded.buffer ? importProject(loaded.buffer) : null;
      if (loaded.buffer && !state) throw new Error('JR_PROJECT_UNREADABLE');
      const draft = studentRef.current ? await loadDraft(studentRef.current, courseId, activityId) : null;
      if (cancelled()) return null;
      const draftState = draft !== null && draft.version === loaded.version ? importProject(draft.data) : null;
      // Bản nháp trên máy (lần lưu trước lỗi) mới hơn bản trên máy chủ: mở nó ở cả chế độ chơi (em thấy đúng bài mới nhất của mình), giữ "chưa lưu" để nộp bị chặn
      // tới khi lưu được; chỉ chế độ soạn mới tự lưu.
      if (draftState) state = draftState;
      dirty.current = draftState !== null;
      setHasDraft(draftState !== null);
      setNoProject(state === null);
      setSave(draftState ? 'dirty' : loaded.saved ? 'saved' : 'idle');
      setExited(false);
      if (draftState && mode === 'edit') scheduleAutosave();
      if (loaded.saved || draftState) onChangeRef.current({});
      return state;
    },
    [base, courseId, activityId, mode, scheduleAutosave],
  );

  // Dựng lại khung (đổi chế độ, "Tải bản mới") thì bỏ hẹn giờ cũ.
  useEffect(() => clearTimer, [mode, reloads]);

  // Chuyển tab hay khoá màn hình trên máy tính bảng: lưu ngay trong khi trang còn sống (rời hẳn thì có hộp xác nhận bên dưới).
  useEffect(() => {
    const onHide = () => {
      if (document.visibilityState === 'hidden' && dirty.current) void flush().catch(() => undefined);
    };
    // Có mạng lại sau khi mất: lưu ngay phần còn dở thay vì đợi nhịp tự lưu kế tiếp.
    const onOnline = () => {
      if (dirty.current) void flush().catch(() => undefined);
    };
    document.addEventListener('visibilitychange', onHide);
    window.addEventListener('online', onOnline);
    return () => {
      document.removeEventListener('visibilitychange', onHide);
      window.removeEventListener('online', onOnline);
    };
  }, [flush]);

  // Chuyển chế độ: lưu nốt rồi mới dựng lại khung. Lưu lỗi thì bản nháp trên máy đã giữ phần sửa (performSave).
  useEffect(() => {
    const target: JrMode = jrFrameMode(device);
    if (target === mode) return;
    let cancelled = false;
    const switchNow = () => {
      if (!cancelled) setMode(target);
    };
    if (dirty.current) void flush().catch(() => undefined).finally(switchNow);
    else switchNow();
    return () => {
      cancelled = true;
    };
  }, [device, mode, flush]);

  // Bật suốt phiên soạn (một mục lịch sử cho cả phiên) và chỉ hỏi khi còn phần chưa lưu: bật tắt theo từng lần sửa sẽ thêm một mục lịch sử mỗi lần.
  useLeaveGuard(mode === 'edit' && !done && phase === 'ready', t('leaveConfirm'), () => undefined, () => dirty.current || inflight.current !== null);

  const handlers = {
    onChanged: () => {
      dirty.current = true;
      setSave('dirty');
      setExited(false);
      // Có dự án rồi thì nộp được: nộp bài lưu nốt phần vừa sửa (`flushRef`) trước khi chấm.
      onChangeRef.current({});
      scheduleAutosave();
    },
    // Nút nhà trong trình soạn: lưu rồi nhắc em nộp bài (trình soạn vẫn mở, trang này không đi đâu).
    onExit: () => {
      void flush().then(() => setExited(true), () => undefined);
    },
  };

  /** Thử nạp lại (lần nạp lỗi): KHÔNG đụng bản nháp trên máy, có thể đó là bản duy nhất của em. */
  const retry = () => setReloads((n) => n + 1);
  /** Bỏ bản của em, lấy bản mới trên máy chủ (sau xung đột): em đã có thể tải bản của mình về ở nút bên cạnh. */
  const discard = () => {
    dirty.current = false;
    if (studentRef.current) void removeDraft(studentRef.current, courseId, activityId);
    setMine(null);
    setReloads((n) => n + 1);
  };
  const downloadMine = () => {
    if (!mine) return;
    const url = URL.createObjectURL(new Blob([mine], { type: 'application/octet-stream' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = 'du-an-cua-em.json';
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 10_000);
  };
  // Toàn màn hình: trình soạn Sân khấu Bé co theo CHIỀU CAO khung ở lúc nạp (không đổi theo cỡ cửa sổ sau đó), nên vào hay ra toàn màn hình thì lưu nốt rồi dựng lại khung.
  // Đây là cách DUY NHẤT làm sân khấu to hơn khi màn thấp: chiều cao khung bị header, đề bài và thanh nộp bài của trang ăn mất.
  const box = useRef<HTMLDivElement>(null);
  const canFullscreen = typeof document !== 'undefined' && document.fullscreenEnabled;
  useEffect(() => {
    if (mode !== 'edit') return;
    const onChange = () => {
      void flush().catch(() => undefined).finally(() => setReloads((n) => n + 1));
    };
    document.addEventListener('fullscreenchange', onChange);
    return () => document.removeEventListener('fullscreenchange', onChange);
  }, [mode, flush]);
  const action = 'min-h-11 rounded-lg border border-control px-3 font-semibold text-accent-ink hover:bg-raised';

  const statusRow = (
      <div role="status" aria-live="polite" className="flex shrink-0 min-w-0 flex-1 flex-wrap items-center gap-x-3 gap-y-1 text-sm">
        {mode === 'edit' ? <span className="text-muted">{t(`saveState.${save}`)}</span> : null}
        {saveError ? <span className="text-negative">{saveError}</span> : null}
        {hasDraft && save !== 'saving' ? <span className="text-muted">{t('draftKept')}</span> : null}
        {exited && save === 'saved' && !done ? <span className="font-medium text-positive">{t('exitSaved')}</span> : null}
        {save === 'conflict' ? (
          <>
            {mine ? (
              <button type="button" onClick={downloadMine} className={action}>
                {t('downloadMine')}
              </button>
            ) : null}
            <button type="button" onClick={discard} className={action}>
              {t('reload')}
            </button>
          </>
        ) : null}
        {phase === 'failed' ? (
          <button type="button" onClick={retry} className={action}>
            {t('loadFailed')}
          </button>
        ) : null}
        {mode === 'edit' && !done && phase === 'ready' ? (
          <button
            type="button"
            disabled={save === 'saving' || !online}
            onClick={() => void flush().catch(() => undefined)}
            className="ml-auto min-h-11 rounded-lg border border-control px-4 font-medium hover:bg-raised disabled:opacity-50"
          >
            {t('saveNow')}
          </button>
        ) : null}
        {mode === 'edit' && phase === 'ready' && canFullscreen ? (
          <button type="button" onClick={() => void box.current?.requestFullscreen().catch(() => undefined)} className="min-h-11 rounded-lg border border-control px-4 font-medium hover:bg-raised">
            {t('fullscreen')}
          </button>
        ) : null}
      </div>
  );

  return (
    <section aria-label={t('stage')} className={fill ? 'flex h-full min-h-0 flex-col gap-2' : 'flex flex-col gap-2'}>
      {mode === 'look' ? <DeviceNotice device={device} hasDraft={hasDraft} /> : null}
      {fill ? null : statusRow}
      {mode === 'look' && noProject && phase === 'ready' ? <EmptyStage device={device} /> : null}
      <div
        ref={box}
        hidden={mode === 'look' && noProject && phase === 'ready'}
        className={fill && !(mode === 'look' && noProject && phase === 'ready') ? 'flex min-h-0 flex-1 items-center justify-center bg-surface [container-type:size]' : undefined}
      >
        <JrFrame mode={mode} load={loadProject} handlers={handlers} hostRef={host} reloadKey={reloads} onPhase={setPhase} fill={fill} />
      </div>
      {/* Toàn màn hình: trạng thái lưu, nút Lưu và Giấy phép chung MỘT dòng dưới khung, nhường chiều cao cho sân khấu. */}
      <div className={fill ? 'flex shrink-0 flex-wrap items-center gap-x-3 gap-y-1' : 'shrink-0'}>
        {fill ? statusRow : null}
        <div className={fill ? 'ml-auto' : undefined}>
          <JrLicense compact={fill} />
        </div>
      </div>
    </section>
  );
}
