'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { CloseIcon } from '@/shared/ui/icons';
import { ChoiceMedia, BlocksEditor, ExplanationField, MediaPicker, RowControls, TextArea, TextInput, moved } from '../editor/fields';
import { DIALOGUE_MAX_OPTIONS, DIALOGUE_MAX_TURNS, newOption, newTurn, type ETurn, type EditorProps } from '../editor/model';

/**
 * DIALOGUE (plan mục 4.8): hội thoại một đường thẳng giữa học sinh và một nhân vật. Lượt nhân vật là lời (kèm audio tuỳ chọn), lượt
 * học sinh là 2 tới 4 câu để chọn, đúng một câu đúng. Lời nhân vật KHÔNG đổi theo câu em chọn, nên mọi lời đều công khai với học
 * sinh: chỉ cờ "câu đúng" là đáp án (AGENTS.md, mục Bài tập).
 */
export function DialogueEditor({ content, onChange }: EditorProps<'DIALOGUE'>) {
  const t = useTranslations('centerAdmin.activityEditor.dialogue');
  const tEditor = useTranslations('centerAdmin.activityEditor');
  const { turns } = content;
  const partner = content.partnerName.trim() || t('partnerFallback');
  const setTurns = (next: ETurn[]) => onChange({ ...content, turns: next });
  const patch = (key: string, change: (turn: ETurn) => ETurn) => setTurns(turns.map((turn) => (turn._k === key ? change(turn) : turn)));
  const last = turns.at(-1);
  const full = turns.length >= DIALOGUE_MAX_TURNS;

  return (
    <div className="flex flex-col gap-4">
      <p className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-3 text-sm text-accent-ink">{t('linearHint')}</p>
      <BlocksEditor optional label={tEditor('promptOptional')} blocks={content.prompt ?? []} onChange={(prompt) => onChange({ ...content, prompt })} />
      <TextInput label={t('partnerName')} hint={t('partnerNameHint')} value={content.partnerName} maxLength={100} onChange={(partnerName) => onChange({ ...content, partnerName })} />

      <fieldset className="flex flex-col gap-2">
        <legend className="mb-1 text-sm font-medium">{t('turns')}</legend>
        <ol className="flex flex-col gap-2">
          {turns.map((turn, index) => {
            const label = turn.speaker === 'PARTNER' ? t('partnerTurn', { n: index + 1, name: partner }) : t('studentTurn', { n: index + 1 });
            return (
              <li
                key={turn._k}
                className={`rounded-[var(--radius-card)] border p-3 ${turn.speaker === 'STUDENT' ? 'border-accent-track bg-accent-soft/40 sm:ml-10' : 'border-border bg-surface sm:mr-10'}`}
              >
                <div className="mb-2 flex items-center justify-between gap-2">
                  <span className="text-sm font-semibold">{label}</span>
                  <RowControls index={index} length={turns.length} minLength={2} label={label} onMove={(from, to) => setTurns(moved(turns, from, to))} onRemove={() => setTurns(turns.filter((entry) => entry._k !== turn._k))} />
                </div>
                {turn.speaker === 'PARTNER' ? (
                  <div className="flex flex-col gap-3">
                    <TextArea label={t('partnerText')} value={turn.text} maxLength={300} rows={2} onChange={(text) => patch(turn._k, (entry) => ({ ...entry, text }))} />
                    <MediaPicker kind="AUDIO" label={t('partnerAudio')} value={turn.audioMediaId} onChange={(audioMediaId) => patch(turn._k, (entry) => ({ ...entry, audioMediaId }))} />
                  </div>
                ) : (
                  <StudentOptions turn={turn} n={index + 1} onChange={(options) => patch(turn._k, (entry) => ({ ...entry, options }))} />
                )}
              </li>
            );
          })}
        </ol>
        <div className="flex flex-wrap items-center gap-2">
          <Button disabled={full} onClick={() => setTurns([...turns, newTurn('PARTNER')])}>
            {t('addPartnerTurn', { name: partner })}
          </Button>
          {/* Hai lượt học sinh liền nhau là hai câu hỏi không có hội thoại ở giữa: api từ chối, nên chỉ cho thêm sau lời nhân vật. */}
          <Button disabled={full || last?.speaker === 'STUDENT'} onClick={() => setTurns([...turns, newTurn('STUDENT')])}>
            {t('addStudentTurn')}
          </Button>
          {last?.speaker === 'STUDENT' && !full ? <span className="text-xs text-muted">{t('studentAfterPartner')}</span> : null}
          {full ? <span className="text-xs text-muted">{t('maxTurns', { n: DIALOGUE_MAX_TURNS })}</span> : null}
        </div>
      </fieldset>
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}

/** Các câu học sinh chọn ở một lượt: đúng một câu đúng (nút radio), 2 tới 4 câu. Thứ tự soạn không quan trọng: app xáo mỗi lần phát. */
function StudentOptions({ turn, n, onChange }: { turn: ETurn; n: number; onChange: (options: ETurn['options']) => void }) {
  const t = useTranslations('centerAdmin.activityEditor.dialogue');
  const { options } = turn;
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="sr-only">{t('optionsLegend', { n })}</legend>
      <p className="text-xs text-muted">{t('optionsHint')}</p>
      <ul className="flex flex-col gap-2">
        {options.map((option, index) => (
          // Điện thoại: ô câu chiếm cả dòng, nút "Câu đúng" và nút bỏ xuống dòng dưới (ô hẹp quá không đọc hết câu).
          <li key={option._k} className="flex flex-wrap items-end gap-x-2 gap-y-1">
            <div className="min-w-0 basis-full sm:basis-0 sm:flex-1">
              <TextInput label={t('option', { n: index + 1 })} value={option.text} maxLength={300} onChange={(text) => onChange(options.map((entry) => (entry._k === option._k ? { ...entry, text } : entry)))} />
            </div>
            <label className="flex h-11 shrink-0 cursor-pointer items-center gap-2 rounded-[var(--radius-control)] px-2 text-sm hover:bg-raised">
              <input
                type="radio"
                name={`correct-${turn._k}`}
                checked={option.correct}
                aria-label={t('markCorrect', { n: index + 1 })}
                onChange={() => onChange(options.map((entry) => ({ ...entry, correct: entry._k === option._k })))}
                className="size-4 accent-[var(--accent)]"
              />
              {t('correct')}
            </label>
            <button
              type="button"
              aria-label={t('removeOption', { n: index + 1 })}
              disabled={options.length <= 2}
              // Bỏ câu đúng thì câu đầu còn lại thành câu đúng: lượt nào cũng giữ đúng một câu đúng.
              onClick={() => {
                const rest = options.filter((entry) => entry._k !== option._k);
                onChange(option.correct ? rest.map((entry, i) => ({ ...entry, correct: i === 0 })) : rest);
              }}
              className="flex size-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] text-negative hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-30"
            >
              <CloseIcon />
            </button>
            <div className="basis-full">
              <ChoiceMedia
                image={option.imageMediaId}
                audio={option.audioMediaId}
                onImage={(imageMediaId) => onChange(options.map((entry) => (entry._k === option._k ? { ...entry, imageMediaId } : entry)))}
                onAudio={(audioMediaId) => onChange(options.map((entry) => (entry._k === option._k ? { ...entry, audioMediaId } : entry)))}
              />
            </div>
          </li>
        ))}
      </ul>
      <div>
        <Button disabled={options.length >= DIALOGUE_MAX_OPTIONS} onClick={() => onChange([...options, newOption(false)])}>
          {t('addOption')}
        </Button>
      </div>
    </fieldset>
  );
}
