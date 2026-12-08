'use client';

import dynamic from 'next/dynamic';
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { sfx } from '@/features/student/ui/fx/sfx';
import { CodeViewDialog } from '@/shared/codeView/CodeViewDialog';
import { BlockView } from '../BlockView';
import { markErrorBlock, type BlockLabels, type ProgramExport } from '../blocks/robotBlocks';
import type { PlayerProps } from '../player';
import type { EditorApi } from './BlocklyEditor';
import { robotToJavaScript, robotToPython } from './codeView';
import { GridBoard, type BoardState } from './GridBoard';
import { findStart, runGrid, type RunResult, type TraceStep } from './gridRunner';

// Blockly nặng và chỉ bài này cần: nạp khi bài mở, không đưa vào gói chung của app học sinh.
const BlocklyEditor = dynamic(() => import('./BlocklyEditor'), { ssr: false, loading: () => <div className="h-[360px] animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none sm:h-[420px]" /> });

const FRAME_MS = 380;

/** Hết lượt chạy: lỗi thì tiếng "bụp", về đích thì một nốt sáng (tiếng chấm điểm đầy đủ chỉ có sau khi nộp). */
function endSound(result: RunResult) {
  if (result.error) sfx.bump();
  else if (result.reached) sfx.done();
}

/** Tiếng của một khung hoạt hình: nhặt xu thì tiếng xu, còn lại là tiếng bước. Khung đầu (chưa đi) im. */
function stepSound(trace: readonly TraceStep[], index: number) {
  const step = trace[index];
  if (!step || index < 0) return;
  if (step.picked) sfx.coin();
  else sfx.step();
}
const REDUCED = '(prefers-reduced-motion: reduce)';

/** Chữ trên các khối (i18n `student.learn.codeGrid.block`), cho cả player và trình soạn. */
export function useBlockLabels(): BlockLabels {
  const t = useTranslations('student.learn.codeGrid.block');
  return useMemo(
    () => ({ START: t('START'), FORWARD: t('FORWARD'), TURN_LEFT: t('TURN_LEFT'), TURN_RIGHT: t('TURN_RIGHT'), JUMP: t('JUMP'), WAIT: t('WAIT'), PICK: t('PICK'), REPEAT: t('REPEAT'), TIMES: t('TIMES'), IF_OBSTACLE: t('IF_OBSTACLE'), IF_THEN: t('IF_THEN'), IF_ELSE: t('IF_ELSE') }),
    [t],
  );
}

/** Trạng thái lưới sau `frame` khung của lưu vết (-1: chưa chạy, robot ở ô xuất phát). Xu đã nhặt suy từ các khung PICK có nhặt được. */
export function boardAt(rows: readonly string[], trace: readonly TraceStep[], frame: number): BoardState {
  const start = findStart(rows);
  if (frame < 0 || trace.length === 0) return { ...start, taken: new Set() };
  const taken = new Set<string>();
  for (let i = 0; i <= Math.min(frame, trace.length - 1); i++) if (trace[i].picked) taken.add(`${trace[i].x},${trace[i].y}`);
  const step = trace[Math.min(frame, trace.length - 1)];
  return { x: step.x, y: step.y, dir: step.dir, taken };
}

/**
 * CODE_GRID (B24, U15): kéo khối Blockly để lập trình Robot đi tới đích và nhặt xu. Nút Chạy, Từng bước, Làm lại chạy chương trình bằng bộ chạy TypeScript chỉ để
 * vẽ hoạt hình (khối gây lỗi tô đỏ, có gợi ý theo lý do); điểm do server chấm lúc nộp (`GridRunner.java`, không tin client). Phản hồi sau khi nộp có số sao và kỷ lục của
 * trung tâm. Điện thoại: lưới ở trên, khối ở dưới. Lời giải mẫu không bao giờ tới client.
 */
export function CodeGridPlayer({ activity, feedback, onChange }: PlayerProps<'CODE_GRID'>) {
  const t = useTranslations('student.learn.codeGrid');
  const tCode = useTranslations('student.learn.codeView');
  const [codeOpen, setCodeOpen] = useState(false);
  const labels = useBlockLabels();
  const done = feedback !== null;
  const [exported, setExported] = useState<ProgramExport>({ program: [], blockIds: {}, orphans: 0, empty: 0 });
  const [run, setRun] = useState<{ result: RunResult; trace: TraceStep[]; blockIds: Record<string, string> } | null>(null);
  const [frame, setFrame] = useState(-1);
  const [playing, setPlaying] = useState(false);
  const editor = useRef<EditorApi | null>(null);
  const timer = useRef<number | null>(null);
  // Sau khi nộp, vùng khối dựng lại ở chế độ chỉ đọc với đúng chương trình đã nộp; sự kiện của lần dựng lại không được xoá kết quả đang hiện.
  const doneRef = useRef(false);
  // Layout effect (chạy trước effect của vùng khối con): `done` phải tới được `onProgram` TRƯỚC sự kiện đầu tiên của lần dựng lại.
  useLayoutEffect(() => {
    doneRef.current = done;
  });

  const stop = useCallback(() => {
    if (timer.current !== null) window.clearInterval(timer.current);
    timer.current = null;
    setPlaying(false);
  }, []);
  useEffect(() => stop, [stop]);

  const onProgram = useCallback(
    (next: ProgramExport) => {
      if (doneRef.current) return;
      setExported(next);
      onChange(next.program.length > 0 && next.empty === 0 ? { program: next.program } : null);
      // Sửa chương trình thì kết quả chạy cũ không còn đúng: quay về đầu.
      stop();
      setRun(null);
      setFrame(-1);
      if (editor.current) markErrorBlock(editor.current.workspace, null);
    },
    [onChange, stop],
  );

  const finish = useCallback(
    (result: RunResult, blockIds: Record<string, string>) => {
      if (editor.current && result.error?.blockId) markErrorBlock(editor.current.workspace, blockIds[result.error.blockId] ?? null);
    },
    [],
  );

  function startRun(animate: boolean) {
    if (exported.program.length === 0 || exported.empty > 0) return;
    const current = runGrid(activity.rows, activity.starBlocks, exported.program);
    const snapshot = { ...current, blockIds: exported.blockIds };
    setRun(snapshot);
    stop();
    if (!animate || window.matchMedia(REDUCED).matches || current.trace.length === 0) {
      setFrame(current.trace.length - 1);
      finish(current.result, snapshot.blockIds);
      endSound(current.result);
      return;
    }
    setFrame(-1);
    setPlaying(true);
    let index = -1;
    timer.current = window.setInterval(() => {
      index++;
      setFrame(index);
      stepSound(current.trace, index);
      if (index >= current.trace.length - 1) {
        stop();
        finish(current.result, snapshot.blockIds);
        endSound(current.result);
      }
    }, FRAME_MS);
  }

  function step() {
    const current = run ?? { ...runGrid(activity.rows, activity.starBlocks, exported.program), blockIds: exported.blockIds };
    if (!run) setRun(current);
    stop();
    const next = Math.min(current.trace.length - 1, frame + 1);
    setFrame(next);
    // Đã ở khung cuối mà bấm tiếp: không phát lại tiếng bước hay tiếng kết thúc (vết rỗng: chỉ tiếng kết thúc, ở lần bấm đầu).
    const moved = next !== frame;
    if (moved) stepSound(current.trace, next);
    if (next >= current.trace.length - 1) {
      finish(current.result, current.blockIds);
      if (moved || !run) endSound(current.result);
    }
  }

  function reset() {
    stop();
    setRun(null);
    setFrame(-1);
    if (editor.current) markErrorBlock(editor.current.workspace, null);
  }

  const board = useMemo(() => boardAt(activity.rows, run?.trace ?? [], frame), [activity.rows, run, frame]);
  const atEnd = run !== null && frame >= run.trace.length - 1;
  const failure = atEnd ? (run?.result.error ?? null) : null;
  const server = feedback?.codeGrid ?? null;
  const shown = server?.result ?? (atEnd ? run?.result : null) ?? null;
  const used = exported.program.length === 0 ? 0 : (run?.result.blocks ?? countOf(exported));

  return (
    <div className="flex flex-col gap-4">
      <BlockView blocks={activity.prompt} />
      <div className="grid gap-4 lg:grid-cols-2">
        <div className="flex flex-col gap-3">
          <GridBoard rows={activity.rows} state={board} failure={failure ? { x: failure.x, y: failure.y } : null} label={t('boardLabel', { x: board.x + 1, y: board.y + 1, coins: board.taken.size })} />
          <p className="num text-sm text-muted">{t('blockCount', { used, max: activity.maxBlocks, star: activity.starBlocks })}</p>
          <div className="flex flex-wrap gap-2">
            <button type="button" disabled={exported.program.length === 0 || exported.empty > 0 || playing} onClick={() => startRun(true)} className={BTN_PRIMARY}>
              {t('run')}
            </button>
            <button type="button" disabled={exported.program.length === 0 || exported.empty > 0 || playing || atEnd} onClick={step} className={BTN}>
              {t('step')}
            </button>
            <button type="button" disabled={run === null && frame < 0} onClick={reset} className={BTN}>
              {t('reset')}
            </button>
            <button type="button" onClick={() => setCodeOpen(true)} className={BTN}>
              {tCode('open')}
            </button>
            {codeOpen ? <CodeViewDialog title={tCode('titleRobot')} sources={{ javascript: robotToJavaScript(exported.program), python: robotToPython(exported.program) }} onClose={() => setCodeOpen(false)} /> : null}
          </div>
          <div role="status" aria-live="polite" className="min-h-6 text-[15px]">
            {exported.empty > 0 && !done ? <p className="text-warning-ink">{t('emptyBlocks', { count: exported.empty })}</p> : null}
            {exported.orphans > 0 && !done ? <p className="text-warning-ink">{t('orphans', { count: exported.orphans })}</p> : null}
            <ResultLine result={shown} />
          </div>
          {server?.record !== undefined && server?.record !== null ? <p className="num text-sm font-medium">{t('record', { blocks: server.record })}</p> : null}
        </div>
        <BlocklyEditor
          key={`${activity.rows.join('|')}:${done ? 'done' : 'open'}`}
          allowed={activity.allowedBlocks}
          initialProgram={done ? exported.program : undefined}
          maxBlocks={activity.maxBlocks}
          labels={labels}
          readOnly={done}
          onProgram={onProgram}
          onReady={(api) => {
            editor.current = api;
          }}
          ariaLabel={t('workspace')}
        />
      </div>
    </div>
  );
}

function countOf(exported: ProgramExport): number {
  return Object.keys(exported.blockIds).length;
}

const BTN = 'inline-flex h-12 min-w-24 items-center justify-center rounded-[var(--radius-control)] border-2 border-control bg-surface px-4 text-base font-semibold transition-colors hover:bg-raised disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent';
const BTN_PRIMARY = 'inline-flex h-12 min-w-24 items-center justify-center rounded-[var(--radius-control)] bg-primary px-5 text-base font-semibold text-white transition-colors hover:bg-black disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent';

/** Kết quả chạy: sao, số xu, hoặc gợi ý theo lý do lỗi (viết sẵn, không AI). */
export function ResultLine({ result }: { result: RunResult | null }) {
  const t = useTranslations('student.learn.codeGrid');
  if (!result) return null;
  if (result.error) {
    return (
      <p className="font-medium text-negative">
        {t(`reason.${result.error.reason}`)} <span className="font-normal text-muted">{t('hintAfter')}</span>
      </p>
    );
  }
  return (
    <p className="font-medium text-positive">
      <span aria-label={t('stars', { count: result.stars })}>{'★'.repeat(result.stars)}{'☆'.repeat(3 - result.stars)}</span>{' '}
      {result.coinsTotal > 0 ? t('coins', { coins: result.coins, total: result.coinsTotal }) : t('reached')}
      {result.coins < result.coinsTotal ? ` ${t('missingCoins')}` : ''}
    </p>
  );
}
