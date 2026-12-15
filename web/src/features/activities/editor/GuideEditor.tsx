'use client';

import { useTranslations } from 'next-intl';
import { COMPONENT_TYPES } from '@/features/workshop/model';
import { Button } from '@/shared/ui/Button';
import { ALL_BLOCKS } from '../code-grid/gridRunner';
import { JR_OPCODES } from '../jr/opcodes';
import { STAGE_BLOCK_OPCODES, STAGE_EVENT_OPCODES } from '../stage/opcodes';
import { useBlockLabel } from '../story/GuideCard';
import { GUIDE_LIMITS, guideProblem, type GuideKind } from '../story/guide';
import { Checkbox, ItemCard, MediaPicker, RowControls, TextArea, moved } from './fields';
import type { EGuide } from './model';

/** Khối giáo viên chọn được cho Bí kíp, theo loại bài (cùng danh sách với ô "khối bắt buộc" của từng trình soạn; api kiểm lại: Jr theo `JrInspector.OPCODES`, Robot theo `GridRunner.ALL_BLOCKS`). */
function optionsOf(kind: GuideKind): readonly string[] {
  switch (kind) {
    case 'BLOCK_JR':
      return JR_OPCODES;
    case 'BLOCK_STAGE':
      return [...STAGE_EVENT_OPCODES, ...STAGE_BLOCK_OPCODES];
    case 'APP_BUILDER':
      return COMPONENT_TYPES;
    case 'CODE_GRID':
      return ALL_BLOCKS;
  }
}

/**
 * Phần "Bí kíp" của trình soạn bài thực hành (Nhóm 13): lời robot (tối đa 160 ký tự, có đếm), tối đa 6 khối cần dùng chọn từ danh sách có sẵn của loại bài, ảnh ví dụ tuỳ chọn và tối đa 3 gợi ý
 * (mỗi cái tối đa 160). Để trống cả phần thì bài không có Bí kíp (học sinh vào bài như cũ). Bí kíp CÔNG KHAI với học sinh và server không kiểm được gợi ý có lộ lời giải không, nên có cảnh báo tĩnh.
 * Kiểm cục bộ ở `guideProblem` (cùng luật api); lỗi hiện ngay dưới phần và chặn lưu (`incompleteProblem`).
 */
export function GuideEditor({ kind, guide, onChange }: { kind: GuideKind; guide: EGuide; onChange: (guide: EGuide) => void }) {
  const t = useTranslations('centerAdmin.studio.guide');
  const tProblem = useTranslations('centerAdmin.activityEditor.guideProblem');
  const label = useBlockLabel(kind);
  const options = optionsOf(kind);
  // Khối đã lưu mà không còn trong danh sách chọn: vẫn hiện (đang chọn) để không mất khi lưu lại.
  const choices = [...options, ...guide.blocks.filter((block) => !options.includes(block))];
  const problem = guideProblem(guide);
  const full = guide.blocks.length >= GUIDE_LIMITS.blocks;

  const toggle = (block: string, on: boolean) => onChange({ ...guide, blocks: on ? [...guide.blocks, block] : guide.blocks.filter((entry) => entry !== block) });
  const setHint = (index: number, value: string) => onChange({ ...guide, hints: guide.hints.map((hint, i) => (i === index ? value : hint)) });

  return (
    <section aria-labelledby={`guide-editor-${kind}`} className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <div>
        <h3 id={`guide-editor-${kind}`} className="text-sm font-semibold">
          {t('title')}
        </h3>
        <p className="mt-0.5 text-xs text-muted">{t('intro')}</p>
      </div>
      {/* Cảnh báo tĩnh: server không biết lời giải của bài dự án nên không kiểm được. */}
      <p role="note" className="rounded-[var(--radius-control)] bg-pill-warning-bg px-3 py-2 text-sm font-medium text-pill-warning-ink">
        {t('warning')}
      </p>

      <TextArea
        label={t('sayLabel')}
        hint={
          <>
            {t('sayHint')} <span className="num">{t('count', { n: guide.say.length, max: GUIDE_LIMITS.say })}</span>
          </>
        }
        value={guide.say}
        maxLength={GUIDE_LIMITS.say}
        rows={2}
        onChange={(say) => onChange({ ...guide, say })}
      />

      <fieldset className="min-w-0">
        <legend className="mb-1 text-sm font-medium">{t('blocks', { n: guide.blocks.length, max: GUIDE_LIMITS.blocks })}</legend>
        <p className="mb-2 text-xs text-muted">{t('blocksHint')}</p>
        <div className="grid gap-x-3 sm:grid-cols-2 lg:grid-cols-3">
          {choices.map((block) => {
            const on = guide.blocks.includes(block);
            return (
              <div key={block} className={!on && full ? 'opacity-50' : undefined}>
                <Checkbox label={label(block)} checked={on} onChange={(checked) => (checked && full ? undefined : toggle(block, checked))} />
              </div>
            );
          })}
        </div>
      </fieldset>

      <MediaPicker kind="IMAGE" label={t('demo')} value={guide.demoMediaId} onChange={(demoMediaId) => onChange({ ...guide, demoMediaId })} />
      <p className="-mt-2 text-xs text-muted">{t('demoHint')}</p>

      <fieldset className="min-w-0">
        <legend className="mb-1 text-sm font-medium">{t('hints', { n: guide.hints.length, max: GUIDE_LIMITS.hints })}</legend>
        <p className="mb-2 text-xs text-muted">{t('hintsHint')}</p>
        {guide.hints.length > 0 ? (
          <ul className="mb-2 flex flex-col gap-2">
            {guide.hints.map((hint, index) => (
              // Gợi ý không có id riêng: số thứ tự là danh tính (xoá hay đổi chỗ thì danh sách dựng lại, ô nhập giữ chữ ở state cha).
              <ItemCard
                key={index}
                title={t('hint', { n: index + 1 })}
                controls={<RowControls index={index} length={guide.hints.length} label={t('hint', { n: index + 1 })} minLength={0} onMove={(from, to) => onChange({ ...guide, hints: moved(guide.hints, from, to) })} onRemove={() => onChange({ ...guide, hints: guide.hints.filter((_, i) => i !== index) })} />}
              >
                <TextArea
                  label={t('hintText', { n: index + 1 })}
                  hint={<span className="num">{t('count', { n: hint.length, max: GUIDE_LIMITS.hint })}</span>}
                  value={hint}
                  maxLength={GUIDE_LIMITS.hint}
                  rows={2}
                  onChange={(value) => setHint(index, value)}
                />
              </ItemCard>
            ))}
          </ul>
        ) : null}
        {guide.hints.length < GUIDE_LIMITS.hints ? <Button onClick={() => onChange({ ...guide, hints: [...guide.hints, ''] })}>{t('addHint')}</Button> : null}
      </fieldset>

      {problem ? (
        <p role="alert" className="text-sm text-negative">
          {tProblem(`guide${problem[0]!.toUpperCase()}${problem.slice(1)}`)}
        </p>
      ) : null}
    </section>
  );
}
