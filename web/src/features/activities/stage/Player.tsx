'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useCallback, useEffect, useRef, useState, type MutableRefObject } from 'react';
import { ApiError, apiBytes, apiRequest } from '@/shared/api/http';
import { useFitScale } from '@/features/student/ui/map/rooms/useFitScale';
import { useJrDevice } from '../jr/Player';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { useOnline } from '@/features/student/ui/pwa/pwa';
import { useOfflineStudentId } from '@/features/student/offline/useOfflineStudent';
import { BlockView } from '../BlockView';
import { ProjectWorkspace } from '../ProjectWorkspace';
import { SavedChecksNote, useSavedChecks, type ProjectCheck } from '../projectChecks';
import type { PlayerProps } from '../player';
import type { StageRubric } from '../types';
import { StageLicense } from './StageLicense';
import { proxyCalls } from '@/features/workshop/aiProxy';
import { connectStage, stageUrl, type StageHost, type StageMode } from './stageHost';
import { loadDraft, removeDraft, storeDraft } from './localDraft';

/** Tự lưu khi có thay đổi: mỗi 60 giây (plan Nhóm 9, S2). Lưu tay và lưu trước khi nộp thì lưu ngay. */
/** Bề ngang nhỏ nhất để thấy trọn sân khấu (480px kèm viền) khi chỉ chạy xem. */
const RUN_WIDTH = 500;
const AUTOSAVE_MS = 60_000;

type SaveState = 'idle' | 'dirty' | 'saving' | 'saved' | 'conflict' | 'error' | 'offline';

/** Các tiêu chí của bài (công khai) kèm kết quả sau khi nộp. */
export function StageRubricList({ rubric, checks, saved = false }: { rubric: StageRubric; checks: ProjectCheck[] | null; saved?: boolean }) {
  const t = useTranslations('student.learn.stage');
  const items: { kind: string; name: string }[] = [
    ...rubric.requiredSprites.map((name) => ({ kind: 'SPRITE', name })),
    ...(rubric.minSprites > 0 ? [{ kind: 'SPRITES', name: String(rubric.minSprites) }] : []),
    ...rubric.requiredOpcodes.map((name) => ({ kind: 'BLOCK', name })),
    ...rubric.requiredEvents.map((name) => ({ kind: 'EVENT', name })),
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
    const { data, headers } = await apiBytes(`${base}/project.sb3`);
    return { buffer: data, version: Number(headers.get('X-Project-Version') ?? '0') || 0, saved: headers.get('X-Project-Saved') === 'true' };
  } catch (error) {
    // Chưa có dự án và bài không có dự án mẫu: mở sân khấu trống.
    if (error instanceof ApiError && error.code === 'STAGE_PROJECT_EMPTY') return { buffer: null, version: 0, saved: false };
    throw error;
  }
}

/**
 * Bài Sân khấu Khối (loại `BLOCK_STAGE`, S2). Trình soạn khối chạy trong iframe cách ly (`stageHost`); app nạp dự án .sb3 của em (đã lưu, hay dự án mẫu của bài), tự lưu
 * và lưu lại khi em bấm Lưu. Nộp bài do `ActivityRunner` làm: nó gọi `flushRef` (lưu nốt) rồi `POST .../stage/submit`; server chấm trên chính file đã lưu, không tin gì từ trình duyệt.
 * Điện thoại chỉ chạy xem dự án, không sửa; tablet từ 600 px và laptop nhỏ sửa được (khung rộng 1024 px cuộn ngang trong hộp nếu thiếu chỗ). Không có `context` (xem trước ở Studio) thì chỉ hiện đề và tiêu chí.
 */
export function BlockStagePlayer({ activity, feedback, onChange, context, flushRef, fill }: PlayerProps<'BLOCK_STAGE'> & { flushRef?: MutableRefObject<(() => Promise<void>) | null> }) {
  const t = useTranslations('student.learn.stage');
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
          <StageRubricList rubric={activity.rubric} checks={checks} saved={!feedback?.appChecks} />
        </>
      }
    >
      {context ? <Stage courseId={context.courseId} activityId={context.activityId} done={feedback !== null} onChange={onChange} flushRef={flushRef} onChecks={saved.report} onLoaded={saved.refresh} fill={fill} /> : <p className="text-sm text-muted">{t('previewOnly')}</p>}
    </ProjectWorkspace>
  );
}

function Stage({ courseId, activityId, done, onChange, flushRef, onChecks, onLoaded, fill }: {
  courseId: string;
  activityId: string;
  done: boolean;
  onChange: PlayerProps<'BLOCK_STAGE'>['onChange'];
  flushRef?: MutableRefObject<(() => Promise<void>) | null>;
  onChecks: (checks: ProjectCheck[] | undefined) => void;
  /** Đã nạp dự án từ máy chủ (mở bài, thử lại, lấy bản mới): đọc lại tiêu chí theo bản đã lưu. */
  onLoaded: (base: string) => void;
  fill?: boolean;
}) {
  const t = useTranslations('student.learn.stage');
  const locale = useLocale();
  const online = useOnline();
  const wide = useJrDevice() === 'edit';
  // Đổi chế độ (xoay iPad / đổi cỡ cửa sổ) dựng lại khung: lưu nốt phần em vừa sửa TRƯỚC khi đổi, không để mất tới 60 giây làm việc.
  const [mode, setMode] = useState<StageMode>(wide ? 'edit' : 'run');
  const studentId = useOfflineStudentId();
  const studentRef = useRef(studentId);
  useEffect(() => {
    studentRef.current = studentId;
  });
  const base = `/api/student/courses/${courseId}/activities/${activityId}/stage`;

  const frame = useRef<HTMLIFrameElement>(null);
  // Sân khấu của TurboWarp rộng cố định 480px và không tự co: khung hẹp hơn (điện thoại) thì cho iframe đủ rộng rồi thu nhỏ cả khung, không thì mất phần bên phải.
  const [box, scale] = useFitScale<HTMLDivElement>(RUN_WIDTH, 1);
  const shrink = mode === 'run' && scale < 1;
  const host = useRef<StageHost | null>(null);
  const version = useRef(0);
  const dirty = useRef(false);
  const inflight = useRef<Promise<void> | null>(null);
  const timer = useRef<number | null>(null);
  const [phase, setPhase] = useState<'loading' | 'ready' | 'failed'>('loading');
  const [save, setSave] = useState<SaveState>('idle');
  const [saveError, setSaveError] = useState<string | null>(null);
  const [reloads, setReloads] = useState(0);
  const [hasDraft, setHasDraft] = useState(false);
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
      data = await current.save();
      const result = await apiRequest<{ version: number; checks?: ProjectCheck[] }>(`${base}/project`, { method: 'PUT', bytes: data, headers: { 'X-Project-Version': String(version.current) } });
      version.current = result.version;
      onChecksRef.current(result.checks);
      if (studentRef.current) await removeDraft(studentRef.current, courseId, activityId);
      setHasDraft(false);
      setMine(null);
      setSave(dirty.current ? 'dirty' : 'saved');
      onChangeRef.current({});
    } catch (error) {
      dirty.current = true;
      if (error instanceof ApiError && error.code === 'PROJECT_VERSION_CONFLICT') {
        setSave('conflict');
        setMine(data);
      } else if (error instanceof ApiError && (error.code === 'STAGE_PROJECT_INVALID' || error.code === 'STAGE_PROJECT_TOO_LARGE')) {
        setSave('error');
        setSaveError(error.message);
      } else {
        setSave(error instanceof ApiError && error.code === 'NETWORK' ? 'offline' : 'error');
        // Không lưu được lên máy chủ: giữ bản nháp trên máy để em không mất bài (S4), tự thử lại ở lần lưu kế tiếp.
        if (data && studentRef.current) setHasDraft(await storeDraft(studentRef.current, courseId, activityId, version.current, data));
      }
      throw error;
    }
  }, [base, mode, courseId, activityId]);

  /** Lưu NGAY (nếu có gì chưa lưu): đợi lần lưu đang bay rồi lưu tiếp phần sửa thêm trong lúc đó; ném lỗi khi không lưu được (nộp bài dừng lại). */
  const flush = useCallback(async () => {
    clearTimer();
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
  }, [performSave]);

  useEffect(() => {
    if (flushRef) flushRef.current = mode === 'edit' ? flush : null;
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
          const final = error instanceof ApiError && (error.code === 'PROJECT_VERSION_CONFLICT' || error.code === 'STAGE_PROJECT_INVALID' || error.code === 'STAGE_PROJECT_TOO_LARGE');
          if (!final) arm();
        });
      }, AUTOSAVE_MS);
    };
    arm();
  }, [flush]);

  // Nạp dự án và nối với trình soạn. Dựng lại khi đổi chế độ (xoay iPad / đổi cỡ cửa sổ) hay bấm "Tải bản mới".
  useEffect(() => {
    const element = frame.current;
    if (!element) return;
    let cancelled = false;
    setPhase('loading');
    const connection = connectStage(element, {
      onChanged: () => {
        if (mode !== 'edit') return;
        dirty.current = true;
        setSave('dirty');
        // Có dự án rồi thì nộp được: nộp bài lưu nốt phần vừa sửa (`flushRef`) trước khi chấm.
        onChangeRef.current({});
        scheduleAutosave();
      },
      // Phiên của chính em: khung (extension text2speech, translate) được hỏi api qua cửa sổ này (K9).
      ai: proxyCalls,
    });
    (async () => {
      try {
        const [stage, loaded] = await Promise.all([connection.ready, fetchProject(base)]);
        if (cancelled) return;
        onLoadedRef.current(base);
        host.current = stage;
        version.current = loaded.version;
        // Bản nháp trên máy mới hơn bản máy chủ (lần trước lưu lỗi): đề nghị khôi phục thay vì lặng lẽ ghi đè.
        const draft = studentRef.current ? await loadDraft(studentRef.current, courseId, activityId) : null;
        if (cancelled) return;
        const useDraft = draft !== null && draft.version === loaded.version && mode === 'edit';
        await stage.load(useDraft ? draft.data : loaded.buffer);
        if (cancelled) return;
        dirty.current = useDraft;
        setHasDraft(useDraft);
        setSave(useDraft ? 'dirty' : loaded.saved ? 'saved' : 'idle');
        if (useDraft) scheduleAutosave();
        if (loaded.saved || useDraft) onChangeRef.current({});
        setPhase('ready');
      } catch {
        if (!cancelled) setPhase('failed');
      }
    })();
    return () => {
      cancelled = true;
      host.current = null;
      clearTimer();
      connection.destroy();
    };
  }, [base, mode, courseId, activityId, reloads, scheduleAutosave]);

  // Chuyển tab hay khoá màn hình trên iPad: lưu ngay trong khi trang còn sống (rời hẳn thì có hộp xác nhận bên dưới).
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
    const target: StageMode = wide ? 'edit' : 'run';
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
  }, [wide, mode, flush]);

  // Bật suốt phiên soạn (một mục lịch sử cho cả phiên) và chỉ hỏi khi còn phần chưa lưu: bật tắt theo từng lần sửa sẽ thêm một mục lịch sử mỗi lần.
  useLeaveGuard(mode === 'edit' && !done && phase === 'ready', t('leaveConfirm'), () => undefined, () => dirty.current || inflight.current !== null);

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
    link.download = 'du-an-cua-em.sb3';
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 10_000);
  };

  return (
    <section
      aria-label={t('stage')}
      className={fill ? 'flex min-h-full flex-col gap-2' : 'flex flex-col gap-2'}
    >
      {mode === 'run' ? <p className="shrink-0 rounded-lg bg-accent-soft px-3 py-2 text-sm text-accent-ink">{t('runOnly')}</p> : null}
      <div role="status" aria-live="polite" className="flex shrink-0 flex-wrap items-center gap-x-3 gap-y-1 text-sm">
        {mode === 'edit' ? <span className="text-muted">{t(`saveState.${save}`)}</span> : null}
        {saveError ? <span className="text-negative">{saveError}</span> : null}
        {hasDraft && save !== 'saving' ? <span className="text-muted">{t('draftKept')}</span> : null}
        {save === 'conflict' ? (
          <>
            {mine ? (
              <button type="button" onClick={downloadMine} className="font-semibold text-accent-ink underline">
                {t('downloadMine')}
              </button>
            ) : null}
            <button type="button" onClick={discard} className="font-semibold text-accent-ink underline">
              {t('reload')}
            </button>
          </>
        ) : null}
        {phase === 'failed' ? (
          <button type="button" onClick={retry} className="font-semibold text-accent-ink underline">
            {t('loadFailed')}
          </button>
        ) : null}
        {mode === 'edit' && phase === 'ready' ? (
          <div className="ml-auto flex shrink-0 items-center gap-2">
            {!done ? (
              <button
                type="button"
                disabled={save === 'saving' || !online}
                onClick={() => void flush().catch(() => undefined)}
                className="min-h-11 rounded-lg border border-control px-4 font-medium hover:bg-raised disabled:opacity-50"
              >
                {t('saveNow')}
              </button>
            ) : null}
            <button type="button" onClick={() => host.current?.flag()} className="min-h-11 rounded-lg border border-control px-4 font-medium hover:bg-raised">
              {t('runFlag')}
            </button>
          </div>
        ) : null}
      </div>
      <div ref={box} className={`relative rounded-[var(--radius-card)] border border-control bg-surface ${fill ? `flex-1 ${mode === 'edit' ? 'min-h-[640px]' : 'min-h-0'}` : mode === 'run' ? 'h-[min(70vh,520px)] min-h-[320px]' : ''} ${mode === 'edit' ? 'overflow-x-auto overflow-y-hidden' : 'overflow-hidden'}`}>
        {phase === 'loading' ? <div className="absolute inset-0 z-10 flex items-center justify-center bg-surface text-sm text-muted motion-safe:animate-pulse">{t('loading')}</div> : null}
        {/* sandbox="allow-scripts" KHÔNG kèm allow-same-origin: origin mờ, không cookie, không chạm được trang này (CSP của /stage/ cũng đặt `sandbox`). Không cấp camera hay micro. */}
        <iframe
          key={`${mode}:${reloads}`}
          ref={frame}
          title={t('frameTitle')}
          src={stageUrl(mode, locale)}
          sandbox="allow-scripts"
          allow=""
          referrerPolicy="no-referrer"
          className={`block w-full ${
            fill
              ? `h-full min-h-0 ${mode === 'edit' ? 'min-w-[1024px]' : ''}`
              : mode === 'edit'
                ? 'h-[calc(100dvh-15rem)] max-h-[900px] min-h-[520px] min-w-[1024px]'
                : 'h-full'
          }`}
          style={shrink ? { width: `${100 / scale}%`, height: `${100 / scale}%`, transform: `scale(${scale})`, transformOrigin: '0 0' } : undefined}
        />
      </div>
      <div className="shrink-0">
        <StageLicense compact={fill} />
      </div>
    </section>
  );
}
