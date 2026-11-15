'use client';

import { useTranslations } from 'next-intl';
import { BlocksEditor, TextInput } from '../editor/fields';
import type { EditorProps } from '../editor/model';

/**
 * WRITING (plan mục 4.8, chỉ trong đề thi): đề bài và số từ gợi ý. Không có đáp án, không chấm tự động (0 điểm): bài của học sinh
 * được lưu để giáo viên đọc ở màn Học sinh. Số từ chỉ nhắc học sinh, không chặn (api chỉ giới hạn số ký tự của bài nộp).
 */
export function WritingEditor({ content, onChange }: EditorProps<'WRITING'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  return (
    <div className="flex flex-col gap-4">
      <p className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-3 text-sm text-accent-ink">{t('writing.notGraded')}</p>
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />
      <div className="max-w-xs">
        <TextInput label={t('writing.maxWords')} hint={t('writing.maxWordsHint')} inputMode="numeric" value={content.maxWords} maxLength={4} onChange={(maxWords) => onChange({ ...content, maxWords })} />
      </div>
    </div>
  );
}
