'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { ChoiceMedia, BlocksEditor, Checkbox, ExplanationField, ItemCard, RowControls, TextInput, moved } from '../editor/fields';
import { newId, newKey, type EditorProps } from '../editor/model';

const MAX_OPTIONS = 8;

/**
 * MCQ: đề bài, các đáp án, tick đáp án đúng. Chọn một: đúng một đáp án; chọn nhiều: đúng và đủ mới được điểm (api kiểm tra số
 * đáp án đúng khi lưu).
 */
export function McqEditor({ content, onChange }: EditorProps<'MCQ'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const { options } = content;
  const patch = (key: string, change: Partial<(typeof options)[number]>) => onChange({ ...content, options: options.map((option) => (option._k === key ? { ...option, ...change } : option)) });
  // Chọn một đáp án đúng: tick đáp án này thì bỏ tick các đáp án khác, để không tạo ra dữ liệu mà api sẽ từ chối.
  const setCorrect = (key: string, correct: boolean) =>
    onChange({ ...content, options: options.map((option) => (option._k === key ? { ...option, correct } : content.multiple ? option : { ...option, correct: false })) });

  return (
    <div className="flex flex-col gap-4">
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />
      <Checkbox
        label={t('multiple')}
        checked={content.multiple}
        onChange={(multiple) => onChange({ ...content, multiple, options: multiple ? options : options.map((option, i) => ({ ...option, correct: option.correct && options.findIndex((o) => o.correct) === i })) })}
      />
      <fieldset className="flex flex-col gap-2">
        <legend className="mb-1 text-sm font-medium">{t('options')}</legend>
        <ul className="flex flex-col gap-2">
          {options.map((option, index) => (
            <ItemCard
              key={option._k}
              title={t('option', { n: index + 1 })}
              controls={<RowControls index={index} length={options.length} minLength={2} label={t('option', { n: index + 1 })} onMove={(from, to) => onChange({ ...content, options: moved(options, from, to) })} onRemove={() => onChange({ ...content, options: options.filter((entry) => entry._k !== option._k) })} />}
            >
              <TextInput label={t('optionText')} value={option.text} maxLength={300} onChange={(text) => patch(option._k, { text })} />
              <ChoiceMedia image={option.imageMediaId} audio={option.audioMediaId} onImage={(imageMediaId) => patch(option._k, { imageMediaId })} onAudio={(audioMediaId) => patch(option._k, { audioMediaId })} />
              <Checkbox label={t('optionCorrect')} checked={option.correct} onChange={(correct) => setCorrect(option._k, correct)} />
            </ItemCard>
          ))}
        </ul>
        <div>
          <Button disabled={options.length >= MAX_OPTIONS} onClick={() => onChange({ ...content, options: [...options, { _k: newKey(), id: newId(), text: '', correct: false }] })}>
            {t('addOption')}
          </Button>
        </div>
      </fieldset>
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
