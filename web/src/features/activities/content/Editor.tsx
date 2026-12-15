'use client';

import { useId } from 'react';
import { useTranslations } from 'next-intl';
import { BlocksEditor } from '../editor/fields';
import type { EditorProps } from '../editor/model';
import { PHASES } from '../types';

/**
 * CONTENT: trang lý thuyết, gồm các khối nội dung. Có thêm khối dẫn chuyện SAY (lời robot, mở một cảnh) và STEP (bước thử tay), và `phase` (chặng của bài học: Mở chuyện, Khám phá, Thử tay, Kết chuyện;
 * trống là trang thường). Luật SAY, STEP ở `editor/storyRules.ts`, kiểm khi lưu.
 */
export function ContentEditor({ content, onChange }: EditorProps<'CONTENT'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const tg = useTranslations('centerAdmin.studio.guide');
  const id = useId();
  return (
    <div className="flex flex-col gap-4">
      <div>
        <label htmlFor={id} className="mb-1.5 block text-sm font-medium">{tg('phase.label')}</label>
        <select
          id={id}
          value={content.phase ?? ''}
          onChange={(event) => onChange({ ...content, phase: PHASES.find((phase) => phase === event.target.value) ?? '' })}
          className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track sm:max-w-xs"
        >
          <option value="">{tg('phase.none')}</option>
          {PHASES.map((phase) => (
            <option key={phase} value={phase}>{tg(`phase.${phase}`)}</option>
          ))}
        </select>
        <p className="mt-1 text-xs text-muted">{tg('phase.hint')}</p>
      </div>
      <BlocksEditor label={t('contentBlocks')} blocks={content.blocks} onChange={(blocks) => onChange({ ...content, blocks })} story />
    </div>
  );
}
