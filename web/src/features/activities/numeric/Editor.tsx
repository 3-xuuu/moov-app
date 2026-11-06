'use client';

import { useTranslations } from 'next-intl';
import { BlocksEditor, ExplanationField, TextInput } from '../editor/fields';
import { parseDecimal, type EditorProps } from '../editor/model';

/** NUMERIC: đề bài, đáp số, sai số cho phép (đúng khi |trả lời - đáp số| ≤ sai số), đơn vị tuỳ chọn. */
export function NumericEditor({ content, onChange }: EditorProps<'NUMERIC'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const answerBad = content.answer.trim() !== '' && parseDecimal(content.answer) === null;
  const toleranceBad = content.tolerance.trim() !== '' && (parseDecimal(content.tolerance) ?? -1) < 0;

  return (
    <div className="flex flex-col gap-4">
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />
      <div className="grid gap-3 sm:grid-cols-3">
        <TextInput label={t('numericAnswer')} inputMode="decimal" value={content.answer} maxLength={40} hint={answerBad ? t('notNumber') : undefined} onChange={(answer) => onChange({ ...content, answer })} />
        <TextInput label={t('numericTolerance')} inputMode="decimal" value={content.tolerance} maxLength={40} hint={toleranceBad ? t('notNumber') : t('numericToleranceHint')} onChange={(tolerance) => onChange({ ...content, tolerance })} />
        <TextInput label={t('numericUnit')} value={content.unit} maxLength={20} onChange={(unit) => onChange({ ...content, unit })} />
      </div>
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
