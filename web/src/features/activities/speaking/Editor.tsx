'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useDebounced } from '@/shared/useDebounced';
import { Button } from '@/shared/ui/Button';
import { BlocksEditor, ItemCard, MediaPicker, RowControls, TextArea, moved } from '../editor/fields';
import { newSentence, SPEAKING_MAX_SENTENCES, type EditorProps } from '../editor/model';
import { isLongReading, READING_MAX_CHARS, READING_MAX_WORDS, readingWords } from './reading';
import { SampleRecorder } from './SampleRecorder';

/** Giọng mẫu của đoạn dài: giáo viên đọc thong thả hơn trần 60 giây của em một chút. */
const LONG_SAMPLE_SECONDS = 90;

/**
 * SPEAKING: danh sách câu em đọc thành tiếng, mỗi câu chấm qua Moov AI (V6-06). Câu là công khai với học sinh (em phải đọc nó), nên không có đáp án nào
 * để giấu. Đề bài là tuỳ chọn; giọng mẫu của giáo viên là tuỳ chọn, tải ở thư viện hay thu ngay tại câu (không có thì app phát giọng AI trung tâm
 * đã tạo, chưa có nữa thì giọng đọc của trình duyệt). Em chỉ có điểm khi AI bật, phụ huynh cho dùng và còn AI Credit; không thì em chỉ luyện, 0 điểm.
 */
export function SpeakingEditor({ content, onChange }: EditorProps<'SPEAKING'>) {
  const t = useTranslations('centerAdmin.activityEditor');
  const { sentences } = content;
  const patch = (key: string, change: Partial<(typeof sentences)[number]>) => onChange({ ...content, sentences: sentences.map((entry) => (entry._k === key ? { ...entry, ...change } : entry)) });
  // Câu đang dùng micro. Câu đó bị xoá thì coi như đã nhả (micro tắt theo lúc gỡ ô thu).
  const [micKey, setMicKey] = useState<string | null>(null);
  const micBusy = sentences.some((entry) => entry._k === micKey);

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
            {/* Dán một đoạn từ sách thường có xuống dòng: đổi thành dấu cách, vì em đọc liền một mạch và app dựng lại câu từ danh sách từ. */}
            <TextArea
              label={t('speaking.text')}
              hint={t('speaking.textHint', { max: READING_MAX_CHARS, words: READING_MAX_WORDS })}
              value={sentence.text}
              maxLength={READING_MAX_CHARS}
              rows={isLongReading(sentence.text) ? 6 : 2}
              onChange={(text) => patch(sentence._k, { text: text.replace(/\s*\n\s*/g, ' ') })}
            />
            {isLongReading(sentence.text) ? <LongNote words={readingWords(sentence.text)} /> : null}
            <SentenceCheck text={sentence.text} />
            <MediaPicker kind="AUDIO" label={t('speaking.audio')} value={sentence.audioMediaId} onChange={(audioMediaId) => patch(sentence._k, { audioMediaId })} />
            <SampleRecorder
              number={index + 1}
              text={sentence.text}
              maxSeconds={isLongReading(sentence.text) ? LONG_SAMPLE_SECONDS : undefined}
              locked={micBusy && micKey !== sentence._k}
              onMic={(on) => setMicKey(on ? sentence._k : null)}
              onSaved={(audioMediaId) => patch(sentence._k, { audioMediaId })}
            />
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

/** Đoạn dài: báo số từ (quá trần thì không lưu được) và việc em được ghi âm lâu hơn. */
function LongNote({ words }: { words: number }) {
  const t = useTranslations('centerAdmin.activityEditor.speaking');
  const over = words > READING_MAX_WORDS;
  return <p className={`num text-sm ${over ? 'font-medium text-negative' : 'text-muted'}`}>{over ? t('tooManyWords', { words, max: READING_MAX_WORDS }) : t('long', { words, max: READING_MAX_WORDS })}</p>;
}

/**
 * Máy chấm phát âm từ chối câu có chữ số hay từ nó chưa biết đọc (moov-ai-be#7): báo giáo viên ngay lúc soạn. Chữ số báo tại chỗ; từ lạ thì hỏi api
 * sau khi gõ xong. Hỏi không được (AI tắt, máy chấm chưa nối) thì không báo gì thêm, giáo viên vẫn lưu được.
 */
function SentenceCheck({ text }: { text: string }) {
  const t = useTranslations('centerAdmin.activityEditor');
  const trimmed = text.trim();
  const settled = useDebounced(trimmed, 800);
  const { data } = useQuery({
    queryKey: ['admin', 'speech-check', settled],
    queryFn: () => api.post<components['schemas']['SpeechCheckView']>('/api/admin/ai/pronunciation/check', { text: settled }),
    enabled: settled !== '',
    // checked = false là chưa hỏi được (quá hạn mức, máy chấm đang lỗi): đừng nhớ, lần mở sau hỏi lại.
    staleTime: (query) => (query.state.data?.checked ? 5 * 60_000 : 0),
    retry: false,
  });
  const rejected = settled === trimmed && data?.checked && !data.supported ? (data.unsupportedWords ?? []) : null;
  const message = rejected ? (rejected.length ? t('speaking.unsupported', { words: rejected.join(', ') }) : t('speaking.unsupportedSentence')) : /\d/.test(text) ? t('speaking.digits') : null;
  return message ? (
    <p role="status" className="text-sm font-medium">
      {message}
    </p>
  ) : null;
}
