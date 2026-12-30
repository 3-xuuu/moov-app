'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { ChoiceMedia, Checkbox, ItemCard, RowControls, TextArea, TextInput, moved } from '../editor/fields';
import { newId, newKey, newPassageQuestion, PASSAGE_MAX_OPTIONS, type EPassageQuestion, type PassageKind, type PassageTfng } from '../editor/model';

const KINDS: PassageKind[] = ['MCQ', 'TFNG', 'FILL'];
const TFNG: PassageTfng[] = ['TRUE', 'FALSE', 'NOT_GIVEN'];

/**
 * Soạn câu con của bài đọc (PASSAGE) và bài nghe (LISTENING): trắc nghiệm (một hay nhiều đáp án), Đúng/Sai/Không nói tới, điền từ. `max` là trần số câu của loại
 * bài; `labels` thay chữ của dạng và của ba lựa chọn (mỗi loại bài một bộ), `fillHint` thêm lời dặn dưới ô đáp án điền từ.
 */
export function QuestionsEditor({ questions, onChange, max, labels, fillHint }: {
  questions: EPassageQuestion[];
  onChange: (questions: EPassageQuestion[]) => void;
  max: number;
  labels?: { kind: (kind: PassageKind) => string; tfng: (value: PassageTfng) => string };
  fillHint?: string;
}) {
  const t = useTranslations('centerAdmin.activityEditor.passage');
  const patch = (key: string, change: Partial<EPassageQuestion>) => onChange(questions.map((q) => (q._k === key ? { ...q, ...change } : q)));
  const kindLabel = labels?.kind ?? ((kind: PassageKind) => t(`kinds.${kind}`));
  const tfngLabel = labels?.tfng ?? ((value: PassageTfng) => t(`tfng.${value}`));

  return (
    <fieldset className="flex flex-col gap-3">
      <legend className="mb-1 text-sm font-medium">{t('questions', { n: questions.length, max })}</legend>
      <ul className="flex flex-col gap-3">
        {questions.map((q, index) => (
          <ItemCard
            key={q._k}
            title={t('question', { n: index + 1 })}
            controls={<RowControls index={index} length={questions.length} label={t('question', { n: index + 1 })} onMove={(from, to) => onChange(moved(questions, from, to))} onRemove={() => onChange(questions.filter((entry) => entry._k !== q._k))} />}
          >
            <div role="radiogroup" aria-label={t('kind')} className="flex flex-wrap gap-2">
              {KINDS.map((kind) => (
                <button
                  key={kind}
                  type="button"
                  role="radio"
                  aria-checked={q.kind === kind}
                  onClick={() => (q.kind === kind ? undefined : patch(q._k, { kind, options: kind === 'MCQ' && q.options.length === 0 ? newPassageQuestion('MCQ').options : q.options }))}
                  className={`min-h-11 rounded-[var(--radius-control)] border px-3 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${q.kind === kind ? 'border-primary bg-primary text-white' : 'border-control bg-surface hover:bg-raised'}`}
                >
                  {kindLabel(kind)}
                </button>
              ))}
            </div>
            <TextInput label={t('prompt')} value={q.prompt} maxLength={500} onChange={(prompt) => patch(q._k, { prompt })} />
            <ChoiceMedia image={q.imageMediaId} audio={q.audioMediaId} onImage={(imageMediaId) => patch(q._k, { imageMediaId })} onAudio={(audioMediaId) => patch(q._k, { audioMediaId })} />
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
                    className={`min-h-11 rounded-[var(--radius-control)] border px-3 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${q.tfng === value ? 'border-positive bg-pill-positive-bg text-pill-positive-ink' : 'border-control bg-surface hover:bg-raised'}`}
                  >
                    {tfngLabel(value)}
                  </button>
                ))}
              </div>
            ) : null}
            {q.kind === 'FILL' ? (
              <>
                <TextArea label={t('fillAnswers')} hint={fillHint ? `${t('fillAnswersHint')} ${fillHint}` : t('fillAnswersHint')} value={q.fillAnswers} rows={3} onChange={(fillAnswers) => patch(q._k, { fillAnswers })} />
                <Checkbox label={t('caseSensitive')} checked={q.caseSensitive} onChange={(caseSensitive) => patch(q._k, { caseSensitive })} />
              </>
            ) : null}
          </ItemCard>
        ))}
      </ul>
      <div>
        <Button className="h-11" disabled={questions.length >= max} onClick={() => onChange([...questions, newPassageQuestion('MCQ')])}>
          {t('addQuestion')}
        </Button>
      </div>
    </fieldset>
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
        <div key={option._k} className="flex flex-col gap-2">
        <div className="flex items-end gap-3">
          <div className="min-w-0 flex-1">
            <TextInput label={t('option', { letter: String.fromCharCode(65 + index) })} value={option.text} maxLength={300} onChange={(text) => setOption(option._k, { text })} />
          </div>
          <Checkbox label={t('correct')} checked={option.correct} onChange={(correct) => setCorrect(option._k, correct)} />
          <button
            type="button"
            aria-label={t('removeOption', { letter: String.fromCharCode(65 + index) })}
            disabled={q.options.length <= 2}
            onClick={() => patch({ options: q.options.filter((o) => o._k !== option._k) })}
            className="h-11 min-w-11 rounded-[var(--radius-control)] px-2 text-sm text-negative hover:bg-raised disabled:opacity-30"
          >
            ×
          </button>
        </div>
          <ChoiceMedia image={option.imageMediaId} audio={option.audioMediaId} onImage={(imageMediaId) => setOption(option._k, { imageMediaId })} onAudio={(audioMediaId) => setOption(option._k, { audioMediaId })} />
        </div>
      ))}
      <div>
        <Button className="h-11" disabled={q.options.length >= PASSAGE_MAX_OPTIONS} onClick={() => patch({ options: [...q.options, { _k: newKey(), id: newId(), text: '', correct: false }] })}>
          {t('addOption')}
        </Button>
      </div>
    </div>
  );
}
