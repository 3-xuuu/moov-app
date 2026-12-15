'use client';

import dynamic from 'next/dynamic';
import { useTranslations } from 'next-intl';
import { useMemo, useState } from 'react';
import type { ProgramExport } from '../blocks/robotBlocks';
import { BlocksEditor, Checkbox, ExplanationField, TextInput } from '../editor/fields';
import { GuideEditor } from '../editor/GuideEditor';
import { GRID_MAX_BLOCKS, GRID_MAX_HEIGHT, GRID_MAX_WIDTH, validGrid, type EditorProps } from '../editor/model';
import { GridBoard } from './GridBoard';
import { ResultLine, boardAt, useBlockLabels } from './Player';
import { ALL_BLOCKS, countCoins, runGrid, type ProgramNode } from './gridRunner';

const BlocklyEditor = dynamic(() => import('./BlocklyEditor'), { ssr: false, loading: () => <div className="h-[360px] animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none sm:h-[420px]" /> });

/** Cọ vẽ lưới: ký tự ô của `GridRunner`. Ô xuất phát có bốn hướng. */
const BRUSHES = ['.', '=', '~', 'B', 'T', 'o', '*', '^', '>', 'v', '<'] as const;
type Brush = (typeof BRUSHES)[number];
const BRUSH_KEY: Record<Brush, string> = { '.': 'grass', '=': 'metal', '~': 'water', B: 'crate', T: 'tree', o: 'coin', '*': 'goal', '^': 'startN', '>': 'startE', v: 'startS', '<': 'startW' };

/** Hình cây khối không kể id: id do Blockly đánh số lại (b1, b2...) nên so theo hình để mở bài không bị tính là đã sửa. */
function shapeOf(program: readonly ProgramNode[]): string {
  const strip = (nodes: readonly ProgramNode[] | undefined): unknown =>
    nodes?.map((node) => ({ type: node.type, times: node.times, body: strip(node.body), then: strip(node.then), else: strip(node.else) }));
  return JSON.stringify(strip(program));
}

function resize(rows: readonly string[], width: number, height: number): string[] {
  return Array.from({ length: height }, (_, y) => (rows[y] ?? '').padEnd(width, '.').slice(0, width));
}

/**
 * CODE_GRID (A11, Figma V6-07): giáo viên đặt ô lên lưới (cọ vẽ + bấm ô), chọn khối được dùng, số khối tối đa và mốc 3 sao, rồi soạn lời giải mẫu bằng chính
 * Blockly; nút "Chạy thử" chạy lời giải đó trên lưới. Api kiểm tra lại và CHẠY lời giải mẫu lúc lưu: bài không giải được bị từ chối (`ActivityCodec.checkCodeGrid`).
 * Lời giải mẫu là đáp án: chỉ Studio thấy, học sinh không bao giờ nhận.
 */
export function CodeGridEditor({ content, onChange }: EditorProps<'CODE_GRID'>) {
  const t = useTranslations('centerAdmin.activityEditor.codeGrid');
  const labels = useBlockLabels();
  const [brush, setBrush] = useState<Brush>('o');
  const [tested, setTested] = useState<ReturnType<typeof runGrid> | null>(null);
  const width = content.rows[0]?.length ?? 0;
  const height = content.rows.length;
  const maxBlocks = /^\d+$/.test(content.maxBlocks.trim()) ? Math.min(GRID_MAX_BLOCKS, Math.max(1, Number(content.maxBlocks.trim()))) : GRID_MAX_BLOCKS;
  const starBlocks = /^\d+$/.test(content.starBlocks.trim()) ? Number(content.starBlocks.trim()) : 1;
  const gridOk = validGrid(content.rows);

  function paint(x: number, y: number) {
    const rows = content.rows.map((row) => [...row]);
    // Ô xuất phát và đích là duy nhất: đặt cái mới thì cái cũ về cỏ.
    if ('^>v<*'.includes(brush)) {
      for (const row of rows) for (let i = 0; i < row.length; i++) if (brush === '*' ? row[i] === '*' : '^>v<'.includes(row[i])) row[i] = '.';
    }
    rows[y][x] = brush;
    setTested(null);
    onChange({ ...content, rows: rows.map((row) => row.join('')) });
  }

  function setSize(nextWidth: number, nextHeight: number) {
    const w = Math.min(GRID_MAX_WIDTH, Math.max(1, nextWidth || 1));
    const h = Math.min(GRID_MAX_HEIGHT, Math.max(1, nextHeight || 1));
    setTested(null);
    onChange({ ...content, rows: resize(content.rows, w, h) });
  }

  const solutionKey = useMemo(() => `${content.allowedBlocks.join(',')}|${maxBlocks}|${content.rows.join('/')}`, [content.allowedBlocks, maxBlocks, content.rows]);

  function onProgram(exported: ProgramExport) {
    if (shapeOf(exported.program) === shapeOf(content.sampleSolution)) return;
    setTested(null);
    onChange({ ...content, sampleSolution: exported.program });
  }

  function test() {
    setTested(runGrid(content.rows, starBlocks, content.sampleSolution));
  }

  return (
    <div className="flex flex-col gap-5">
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('gridTitle')}</h3>
        <div className="grid grid-cols-2 gap-3 sm:max-w-sm">
          <TextInput label={t('columns', { max: GRID_MAX_WIDTH })} inputMode="numeric" value={String(width)} maxLength={2} onChange={(value) => setSize(Number(value), height)} />
          <TextInput label={t('rows', { max: GRID_MAX_HEIGHT })} inputMode="numeric" value={String(height)} maxLength={1} onChange={(value) => setSize(width, Number(value))} />
        </div>
        <div role="radiogroup" aria-label={t('brush')} className="flex flex-wrap gap-2">
          {BRUSHES.map((item) => (
            <button
              key={item}
              type="button"
              role="radio"
              aria-checked={brush === item}
              onClick={() => setBrush(item)}
              className={`h-9 rounded-[var(--radius-control)] border px-3 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                brush === item ? 'border-primary bg-primary text-white' : 'border-control bg-surface hover:bg-raised'
              }`}
            >
              {t(`cell.${BRUSH_KEY[item]}`)}
            </button>
          ))}
        </div>
        <p className="text-xs text-muted">{t('gridHint')}</p>
        <GridBoard rows={content.rows} state={null} label={t('gridLabel', { cols: width, rows: height })} onCell={paint} />
        {gridOk ? <p className="num text-xs text-muted">{t('coinCount', { count: countCoins(content.rows) })}</p> : <p role="alert" className="text-sm text-negative">{t('gridInvalid')}</p>}
      </section>

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('blocksTitle')}</h3>
        <p className="text-xs text-muted">{t('blocksHint')}</p>
        <div className="grid gap-2 sm:grid-cols-2">
          {ALL_BLOCKS.map((type) => (
            <Checkbox
              key={type}
              label={labels[type]}
              checked={content.allowedBlocks.includes(type)}
              onChange={(checked) => onChange({ ...content, allowedBlocks: ALL_BLOCKS.filter((block) => (block === type ? checked : content.allowedBlocks.includes(block))) })}
            />
          ))}
        </div>
        <div className="grid gap-3 sm:grid-cols-2">
          <TextInput label={t('maxBlocks', { max: GRID_MAX_BLOCKS })} inputMode="numeric" value={content.maxBlocks} maxLength={2} onChange={(maxBlocksValue) => onChange({ ...content, maxBlocks: maxBlocksValue })} />
          <TextInput label={t('starBlocks')} hint={t('starBlocksHint')} inputMode="numeric" value={content.starBlocks} maxLength={2} onChange={(value) => onChange({ ...content, starBlocks: value })} />
        </div>
      </section>

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('solutionTitle')}</h3>
        <p className="text-xs text-muted">{t('solutionHint')}</p>
        {content.allowedBlocks.length > 0 ? (
          <BlocklyEditor key={solutionKey} allowed={content.allowedBlocks} maxBlocks={maxBlocks} labels={labels} initialProgram={content.sampleSolution} onProgram={onProgram} ariaLabel={t('solutionWorkspace')} />
        ) : (
          <p className="text-sm text-muted">{t('pickBlocksFirst')}</p>
        )}
        <div className="flex flex-wrap items-center gap-3">
          <button
            type="button"
            disabled={!gridOk || content.sampleSolution.length === 0}
            onClick={test}
            className="inline-flex h-10 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium transition-colors hover:bg-raised disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            {t('test')}
          </button>
          <div role="status" aria-live="polite" className="text-sm">
            <ResultLine result={tested?.result ?? null} />
          </div>
        </div>
        {tested ? <GridBoard rows={content.rows} state={boardAt(content.rows, tested.trace, tested.trace.length - 1)} failure={tested.result.error ? { x: tested.result.error.x, y: tested.result.error.y } : null} label={t('testBoardLabel')} /> : null}
      </section>

      <GuideEditor kind="CODE_GRID" guide={content.guide} onChange={(guide) => onChange({ ...content, guide })} />
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
