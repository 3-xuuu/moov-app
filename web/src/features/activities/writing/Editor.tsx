'use client';

import { useTranslations } from 'next-intl';
import { useId } from 'react';
import { BlocksEditor, TextArea, TextInput } from '../editor/fields';
import type { EditorProps } from '../editor/model';
import { AI_POINTS_INPUT_MAX, AI_WRITING_TASKS, aiPointsValid } from './aiTasks';

/**
 * WRITING (plan mục 4.8): đề bài và số từ gợi ý. Không có đáp án, không chấm tự động (0 điểm). Trong đề thi giáo viên đọc và chấm; trong bài học là luyện tập, chọn
 * dạng đề Cambridge thì em tự bấm "AI chấm bài". Số từ chỉ nhắc học sinh, không chặn (api chỉ giới hạn số ký tự của bài nộp).
 */
export function WritingEditor({ content, onChange }: EditorProps<'WRITING'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const tAi = useTranslations('centerAdmin.writings.ai');
  const id = useId();
  const task = AI_WRITING_TASKS.find((item) => `${item.rubric}/${item.taskType}` === content.aiTask);
  return (
    <div className="flex flex-col gap-4">
      <p className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-3 text-sm text-accent-ink">{t('writing.notGraded')}</p>
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />
      <div className="grid max-w-md gap-3 sm:grid-cols-2">
        <TextInput label={t('writing.minWords')} hint={t('writing.minWordsHint')} inputMode="numeric" value={content.minWords} maxLength={4} onChange={(minWords) => onChange({ ...content, minWords })} />
        <TextInput label={t('writing.maxWords')} hint={t('writing.maxWordsHint')} inputMode="numeric" value={content.maxWords} maxLength={4} onChange={(maxWords) => onChange({ ...content, maxWords })} />
      </div>
      <div>
        <label htmlFor={id} className="mb-1.5 block text-sm font-medium">{t('writing.aiTask')}</label>
        <select id={id} value={content.aiTask} onChange={(event) => onChange({ ...content, aiTask: event.target.value })} className="block h-11 w-full max-w-md rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base">
          <option value="">{t('writing.aiNone')}</option>
          {AI_WRITING_TASKS.map((item) => (
            <option key={`${item.rubric}/${item.taskType}`} value={`${item.rubric}/${item.taskType}`}>
              {tAi(`rubric.${item.rubric}`)} · {tAi(`taskType.${item.taskType}`)}
            </option>
          ))}
        </select>
        <p className="mt-1 text-xs text-muted">{t('writing.aiHint')}</p>
      </div>
      {task ? (
        <>
          <TextArea label={tAi('points')} value={content.aiPoints} maxLength={AI_POINTS_INPUT_MAX} hint={aiPointsValid(content.aiPoints) ? undefined : tAi('pointsInvalid')} onChange={(aiPoints) => onChange({ ...content, aiPoints })} />
          {task.picture ? <TextArea label={tAi('facts')} value={content.aiFacts} maxLength={2000} onChange={(aiFacts) => onChange({ ...content, aiFacts })} /> : null}
        </>
      ) : null}
    </div>
  );
}
