'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { Checkbox, ExplanationField, ItemCard, TextArea } from '../editor/fields';
import { newKey, type EditorProps } from '../editor/model';

const MAX_BLANKS = 20;

/**
 * FILL_BLANK: câu có các chỗ trống `{{1}}`, `{{2}}`... và đáp án chấp nhận được của từng chỗ (mỗi dòng một đáp án). Thêm hoặc bỏ
 * chỗ trống cuối sẽ tự thêm hoặc bỏ dấu `{{n}}` trong câu, để số chỗ trống luôn khớp số đáp án (api kiểm tra khi lưu).
 */
export function FillBlankEditor({ content, onChange }: EditorProps<'FILL_BLANK'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const { blanks } = content;
  const patch = (key: string, change: Partial<(typeof blanks)[number]>) => onChange({ ...content, blanks: blanks.map((blank) => (blank._k === key ? { ...blank, ...change } : blank)) });

  const addBlank = () => {
    const n = blanks.length + 1;
    onChange({ ...content, text: `${content.text.trimEnd()} {{${n}}}`.trimStart(), blanks: [...blanks, { _k: newKey(), answers: [''], caseSensitive: false }] });
  };
  const removeLast = () => onChange({ ...content, text: content.text.replace(`{{${blanks.length}}}`, '').replace(/ {2,}/g, ' ').trim(), blanks: blanks.slice(0, -1) });

  return (
    <div className="flex flex-col gap-4">
      <TextArea label={t('fillText')} hint={t('fillTextHint')} value={content.text} maxLength={1000} rows={3} onChange={(text) => onChange({ ...content, text })} />
      <ul className="flex flex-col gap-2">
        {blanks.map((blank, index) => (
          <ItemCard key={blank._k} title={t('blank', { n: index + 1 })} controls={null}>
            {/* Giữ dòng trống đang gõ: lọc dòng trống chỉ làm lúc lưu (`serialize`), nếu lọc ở đây thì không gõ được dòng mới. */}
            <TextArea label={t('blankAnswers')} hint={t('blankAnswersHint')} value={blank.answers.join('\n')} rows={2} onChange={(value) => patch(blank._k, { answers: value.split('\n') })} />
            <Checkbox label={t('caseSensitive')} checked={blank.caseSensitive} onChange={(caseSensitive) => patch(blank._k, { caseSensitive })} />
          </ItemCard>
        ))}
      </ul>
      <div className="flex flex-wrap gap-2">
        <Button disabled={blanks.length >= MAX_BLANKS} onClick={addBlank}>{t('addBlank')}</Button>
        <Button disabled={blanks.length <= 1} onClick={removeLast}>{t('removeBlank')}</Button>
      </div>
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
