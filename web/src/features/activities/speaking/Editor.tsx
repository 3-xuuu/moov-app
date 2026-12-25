'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { BlocksEditor, ItemCard, MediaPicker, RowControls, TextInput, moved } from '../editor/fields';
import { newSentence, SPEAKING_MAX_CHARS, SPEAKING_MAX_SENTENCES, type EditorProps } from '../editor/model';

/**
 * SPEAKING: danh sách câu em đọc thành tiếng, mỗi câu chấm qua Moov AI (V6-06). Câu là công khai với học sinh (em phải đọc nó), nên không có đáp án nào
 * để giấu. Đề bài là tuỳ chọn; giọng mẫu của giáo viên là tuỳ chọn (không có thì app dùng giọng đọc của trình duyệt). Em chỉ có điểm khi AI bật, phụ
 * huynh cho dùng và còn AI Credit; không thì em chỉ luyện, 0 điểm.
 */
export function SpeakingEditor({ content, onChange }: EditorProps<'SPEAKING'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const { sentences } = content;
  const patch = (key: string, change: Partial<(typeof sentences)[number]>) => onChange({ ...content, sentences: sentences.map((entry) => (entry._k === key ? { ...entry, ...change } : entry)) });

  return (
    <div className="flex flex-col gap-4">
      <p className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-3 text-sm text-accent-ink">{t('speaking.note')}</p>
      <BlocksEditor label={t('speaking.prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />
      <ul className="flex flex-col gap-2">
        {sentences.map((sentence, index) => (
          <ItemCard
            key={sentence._k}
            title={t('speaking.sentence', { n: index + 1 })}
            controls={
              <RowControls
                index={index}
                length={sentences.length}
                label={t('speaking.sentence', { n: index + 1 })}
                onMove={(from, to) => onChange({ ...content, sentences: moved(sentences, from, to) })}
                onRemove={() => onChange({ ...content, sentences: sentences.filter((entry) => entry._k !== sentence._k) })}
              />
            }
          >
            <TextInput label={t('speaking.text')} hint={t('speaking.textHint', { max: SPEAKING_MAX_CHARS })} value={sentence.text} maxLength={SPEAKING_MAX_CHARS} onChange={(text) => patch(sentence._k, { text })} />
            {/\d/.test(sentence.text) ? <p role="status" className="text-sm font-medium">{t('speaking.digits')}</p> : null}
            <MediaPicker kind="AUDIO" label={t('speaking.audio')} value={sentence.audioMediaId} onChange={(audioMediaId) => patch(sentence._k, { audioMediaId })} />
          </ItemCard>
        ))}
      </ul>
      <div>
        <Button disabled={sentences.length >= SPEAKING_MAX_SENTENCES} onClick={() => onChange({ ...content, sentences: [...sentences, newSentence()] })}>
          {t('speaking.add')}
        </Button>
      </div>
    </div>
  );
}
