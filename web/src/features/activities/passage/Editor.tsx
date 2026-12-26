'use client';

import { useTranslations } from 'next-intl';
import { BlocksEditor, ExplanationField } from '../editor/fields';
import { PASSAGE_MAX_QUESTIONS, type EditorProps } from '../editor/model';
import { QuestionsEditor } from './QuestionsEditor';

/**
 * PASSAGE (B25, A12): bài đọc hay bài nghe (khối chữ, ảnh, audio) kèm tối đa 15 câu con (`QuestionsEditor`). Điểm của bài là điểm bài tập chia theo tỉ lệ câu con
 * đúng: để mỗi câu con 1 điểm (đề IELTS, TOEIC quy đổi theo điểm thô), đặt điểm của bài bằng số câu con.
 */
export function PassageEditor({ content, onChange }: EditorProps<'PASSAGE'>) {
  const t = useTranslations('centerAdmin.activityEditor.passage');
  return (
    <div className="flex flex-col gap-5">
      <BlocksEditor label={t('blocks')} blocks={content.blocks} onChange={(blocks) => onChange({ ...content, blocks })} />
      <p className="rounded-[var(--radius-card)] bg-accent-soft px-3 py-2 text-xs text-accent-ink">{t('pointsHint', { n: content.questions.length })}</p>
      <QuestionsEditor questions={content.questions} max={PASSAGE_MAX_QUESTIONS} onChange={(questions) => onChange({ ...content, questions })} />
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
