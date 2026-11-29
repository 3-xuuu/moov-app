'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { BlocksEditor, Checkbox, ExplanationField, ItemCard, RowControls, TextArea, TextInput, moved } from '../editor/fields';
import { newId, newKey, newPassageQuestion, PASSAGE_MAX_OPTIONS, PASSAGE_MAX_QUESTIONS, type EPassageQuestion, type EditorProps, type PassageKind, type PassageTfng } from '../editor/model';

const KINDS: PassageKind[] = ['MCQ', 'TFNG', 'FILL'];
const TFNG: PassageTfng[] = ['TRUE', 'FALSE', 'NOT_GIVEN'];

/**
 * PASSAGE (B25, A12): bài đọc hay bài nghe (khối chữ, ảnh, audio) kèm tối đa 15 câu con: trắc nghiệm (một hay nhiều đáp án), True/False/Not Given, điền từ. Điểm
 * của bài là điểm bài tập chia theo tỉ lệ câu con đúng: để mỗi câu con 1 điểm (đề IELTS, TOEIC quy đổi theo điểm thô), đặt điểm của bài bằng số câu con.
 */
export function PassageEditor({ content, onChange }: EditorProps<'PASSAGE'>) {
  const t = useTranslations('centerAdmin.activityEditor.passage');
  const { questions } = content;
  const patch = (key: string, change: Partial<EPassageQuestion>) => onChange({ ...content, questions: questions.map((q) => (q._k === key ? { ...q, ...change } : q)) });

  return (
    <div className="flex flex-col gap-5">
      <BlocksEditor label={t('blocks')} blocks={content.blocks} onChange={(blocks) => onChange({ ...content, blocks })} />
      <p className="rounded-[var(--radius-card)] bg-accent-soft px-3 py-2 text-xs text-accent-ink">{t('pointsHint', { n: questions.length })}</p>
      <fieldset className="flex flex-col gap-3">
        <legend className="mb-1 text-sm font-medium">{t('questions', { n: questions.length, max: PASSAGE_MAX_QUESTIONS })}</legend>
        <ul className="flex flex-col gap-3">
          {questions.map((q, index) => (
            <ItemCard
              key={q._k}
              title={t('question', { n: index + 1 })}
              controls={<RowControls index={index} length={questions.length} label={t('question', { n: index + 1 })} onMove={(from, to) => onChange({ ...content, questions: moved(questions, from, to) })} onRemove={() => onChange({ ...content, questions: questions.filter((entry) => entry._k !== q._k) })} />}
            >
              <div role="radiogroup" aria-label={t('kind')} className="flex flex-wrap gap-2">
                {KINDS.map((kind) => (
                  <button
                    key={kind}
                    type="button"
                    role="radio"
                    aria-checked={q.kind === kind}
                    onClick={() => (q.kind === kind ? undefined : patch(q._k, { kind, options: kind === 'MCQ' && q.options.length === 0 ? newPassageQuestion('MCQ').options : q.options }))}
                    className={`h-9 rounded-[var(--radius-control)] border px-3 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${q.kind === kind ? 'border-primary bg-primary text-white' : 'border-control bg-surface hover:bg-raised'}`}
                  >
                    {t(`kinds.${kind}`)}
                  </button>
                ))}
              </div>
              <TextInput label={t('prompt')} value={q.prompt} maxLength={500} onChange={(prompt) => patch(q._k, { prompt })} />
              {q.kind === 'MCQ' ? <McqFields q={q} patch={(change) => patch(q._k, change)} /> : null}
              {q.kind === 'TFNG' ? (
                <div role="radiogroup" aria-label={t('tfngAnswer')} className="flex flex-wrap gap-2">
                  {TFNG.map((value) => (
                    <button
                      key={value}
                      type="button"
                      role="radio"
                      aria-checked={q.tfng === value}
                      onClick={() => patch(q._k, { tfng: value })}
                      className={`h-9 rounded-[var(--radius-control)] border px-3 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${q.tfng === value ? 'border-positive bg-pill-positive-bg text-pill-positive-ink' : 'border-control bg-surface hover:bg-raised'}`}
                    >
                      {t(`tfng.${value}`)}
                    </button>
                  ))}
                </div>
              ) : null}
              {q.kind === 'FILL' ? (
                <>
                  <TextArea label={t('fillAnswers')} hint={t('fillAnswersHint')} value={q.fillAnswers} rows={3} onChange={(fillAnswers) => patch(q._k, { fillAnswers })} />
                  <Checkbox label={t('caseSensitive')} checked={q.caseSensitive} onChange={(caseSensitive) => patch(q._k, { caseSensitive })} />
                </>
              ) : null}
            </ItemCard>
          ))}
        </ul>
        <div>
          <Button disabled={questions.length >= PASSAGE_MAX_QUESTIONS} onClick={() => onChange({ ...content, questions: [...questions, newPassageQuestion('MCQ')] })}>
            {t('addQuestion')}
          </Button>
        </div>
      </fieldset>
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}

function McqFields({ q, patch }: { q: EPassageQuestion; patch: (change: Partial<EPassageQuestion>) => void }) {
  const t = useTranslations('centerAdmin.activityEditor.passage');
  const setOption = (key: string, change: Partial<EPassageQuestion['options'][number]>) => patch({ options: q.options.map((o) => (o._k === key ? { ...o, ...change } : o)) });
  // Chọn một đáp án đúng: tick đáp án này thì bỏ tick các đáp án khác (như MCQ).
  const setCorrect = (key: string, correct: boolean) => patch({ options: q.options.map((o) => (o._k === key ? { ...o, correct } : q.multiple ? o : { ...o, correct: false })) });
  return (
    <div className="flex flex-col gap-2">
      <Checkbox
        label={t('multiple')}
        checked={q.multiple}
        onChange={(multiple) => patch({ multiple, options: multiple ? q.options : q.options.map((o, i) => ({ ...o, correct: o.correct && q.options.findIndex((x) => x.correct) === i })) })}
      />
      {q.options.map((option, index) => (
        <div key={option._k} className="flex items-end gap-3">
          <div className="min-w-0 flex-1">
            <TextInput label={t('option', { letter: String.fromCharCode(65 + index) })} value={option.text} maxLength={300} onChange={(text) => setOption(option._k, { text })} />
          </div>
          <Checkbox label={t('correct')} checked={option.correct} onChange={(correct) => setCorrect(option._k, correct)} />
          <button
            type="button"
            aria-label={t('removeOption', { letter: String.fromCharCode(65 + index) })}
            disabled={q.options.length <= 2}
            onClick={() => patch({ options: q.options.filter((o) => o._k !== option._k) })}
            className="mb-1 h-10 rounded-[var(--radius-control)] px-2 text-sm text-negative hover:bg-raised disabled:opacity-30"
          >
            ×
          </button>
        </div>
      ))}
      <div>
        <Button disabled={q.options.length >= PASSAGE_MAX_OPTIONS} onClick={() => patch({ options: [...q.options, { _k: newKey(), id: newId(), text: '', correct: false }] })}>
          {t('addOption')}
        </Button>
      </div>
    </div>
  );
}
