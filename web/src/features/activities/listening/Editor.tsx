'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef } from 'react';
import { Button } from '@/shared/ui/Button';
import { BlocksEditor, ExplanationField, RowControls, TextInput, moved } from '../editor/fields';
import { LISTENING_MAX_CHARS, LISTENING_MAX_LINES, LISTENING_MAX_QUESTIONS, newListeningLine, otherVoice, spokenLines, type EditorProps, type EListeningLine, type ListeningVoice } from '../editor/model';
import { QuestionsEditor } from '../passage/QuestionsEditor';
import { AudioPanel } from './AudioPanel';
import { normalizeLine } from './script';

const PLAYS = [1, 2, 3, 0];
const VOICES: ListeningVoice[] = ['female', 'male'];

/**
 * LISTENING: lời băng (độc thoại hay hội thoại hai người, mỗi người một giọng), âm thanh (`AudioPanel`), số lần nghe, 1 đến 10 câu hỏi như bài đọc, giải thích.
 * Lời băng và lời giải chỉ tới học sinh sau khi nộp.
 */
export function ListeningEditor({ content, onChange }: EditorProps<'LISTENING'>) {
  const t = useTranslations('centerAdmin.activityEditor.listening');
  const tPassage = useTranslations('centerAdmin.activityEditor.passage');
  const tEditor = useTranslations('centerAdmin.activityEditor');
  const { dialogue, speakers, lines } = content;
  // Âm thanh về sau vài giây: ghi lên nội dung MỚI NHẤT.
  const latest = useRef({ content, onChange });
  useEffect(() => {
    latest.current = { content, onChange };
  });
  const spoken = spokenLines(content);
  const chars = lines.reduce((sum, line) => sum + normalizeLine(line.text).length, 0);
  const people = dialogue ? new Set(lines.map((line) => line.who)).size : 1;
  const speakerName = (who: 0 | 1) => speakers[who].name.trim() || t('speaker', { n: who + 1 });
  const setLines = (next: EListeningLine[]) => onChange({ ...content, lines: next });
  const patchLine = (key: string, change: Partial<EListeningLine>) => setLines(lines.map((line) => (line._k === key ? { ...line, ...change } : line)));
  const setName = (who: 0 | 1, name: string) => {
    const next: typeof speakers = [{ ...speakers[0] }, { ...speakers[1] }];
    next[who].name = name;
    onChange({ ...content, speakers: next });
  };
  // Hai người thì khác giọng: đổi giọng người này là người kia nhận giọng còn lại.
  const setVoice = (who: 0 | 1, voice: ListeningVoice) => {
    const next: typeof speakers = [{ ...speakers[0] }, { ...speakers[1] }];
    next[who].voice = voice;
    if (dialogue) next[who === 0 ? 1 : 0].voice = otherVoice(voice);
    onChange({ ...content, speakers: next });
  };
  const voiceOptions = VOICES.map((voice) => ({ value: voice, label: t(`voice.${voice}`) }));

  return (
    <div className="flex flex-col gap-5">
      <BlocksEditor optional label={tEditor('promptOptional')} blocks={content.prompt ?? []} onChange={(prompt) => onChange({ ...content, prompt })} />
      <fieldset className="flex min-w-0 flex-col gap-3">
        <legend className="mb-1 text-sm font-medium">{t('script')}</legend>
        <Segmented
          label={t('mode')}
          value={dialogue ? 'dialogue' : 'mono'}
          options={[{ value: 'mono', label: t('mono') }, { value: 'dialogue', label: t('dialogue') }]}
          onChange={(value) => {
            const next = value === 'dialogue';
            onChange({ ...content, dialogue: next, speakers: next ? [speakers[0], { ...speakers[1], voice: otherVoice(speakers[0].voice) }] : speakers });
          }}
        />
        {dialogue ? (
          ([0, 1] as const).map((who) => (
            <div key={who} className="flex flex-wrap items-end gap-2">
              <div className="min-w-0 flex-1 basis-40">
                <TextInput label={t('speaker', { n: who + 1 })} value={speakers[who].name} maxLength={30} onChange={(name) => setName(who, name)} />
              </div>
              <Segmented label={t('voiceOf', { name: speakerName(who) })} value={speakers[who].voice} options={voiceOptions} onChange={(voice) => setVoice(who, voice)} />
            </div>
          ))
        ) : (
          <Segmented label={t('voiceLabel')} value={speakers[0].voice} options={voiceOptions} onChange={(voice) => setVoice(0, voice)} />
        )}
        <p className="num flex flex-wrap gap-2 text-[13px] font-semibold">
          <span className={`rounded-md bg-raised px-2 py-0.5 ${lines.length > LISTENING_MAX_LINES ? 'text-negative' : ''}`}>{t('countLines', { n: lines.length, max: LISTENING_MAX_LINES })}</span>
          <span className="rounded-md bg-raised px-2 py-0.5">{t('countPeople', { n: people })}</span>
          <span className={`rounded-md bg-raised px-2 py-0.5 ${chars > LISTENING_MAX_CHARS ? 'text-negative' : ''}`}>{t('countChars', { n: chars, max: LISTENING_MAX_CHARS })}</span>
        </p>
        <ol className="flex flex-col gap-2">
          {lines.map((line, index) => (
            <li key={line._k} className="flex flex-col gap-2 rounded-[var(--radius-card)] border border-border bg-surface p-2">
              <div className="flex flex-wrap items-center gap-2">
                <b className="num w-6 text-center text-sm">{index + 1}</b>
                {dialogue ? (
                  <Segmented
                    label={t('speakerOfLine', { n: index + 1 })}
                    value={String(line.who)}
                    options={[{ value: '0', label: speakerName(0) }, { value: '1', label: speakerName(1) }]}
                    onChange={(who) => patchLine(line._k, { who: who === '1' ? 1 : 0 })}
                  />
                ) : null}
                <span className="text-[13px] text-muted">{t(`voiceTag.${speakers[dialogue ? line.who : 0].voice}`)}</span>
                <span className="ml-auto">
                  <RowControls index={index} length={lines.length} minLength={0} label={t('line', { n: index + 1 })} onMove={(from, to) => setLines(moved(lines, from, to))} onRemove={() => setLines(lines.filter((entry) => entry._k !== line._k))} />
                </span>
              </div>
              <textarea
                aria-label={t('lineText', { n: index + 1 })}
                value={line.text}
                rows={2}
                maxLength={LISTENING_MAX_CHARS}
                onChange={(event) => patchLine(line._k, { text: event.target.value })}
                className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
              />
            </li>
          ))}
        </ol>
        <Button className="h-11 w-full border-dashed" disabled={lines.length >= LISTENING_MAX_LINES} onClick={() => setLines([...lines, newListeningLine(dialogue && lines.at(-1)?.who === 0 ? 1 : 0)])}>
          {t('addLine')}
        </Button>
        <p className="text-xs text-muted">{t('scriptHint')}</p>
      </fieldset>

      <AudioPanel
        lines={spoken.map(({ voice, text }) => ({ voice, text }))}
        mediaId={content.audioMediaId}
        audioHash={content.audioScriptHash}
        fileName={spoken[0]?.text ?? ''}
        onAudio={(audioMediaId, audioScriptHash) => latest.current.onChange({ ...latest.current.content, audioMediaId, audioScriptHash })}
      />

      <fieldset className="flex flex-col gap-2 border-t border-border pt-3">
        <legend className="mb-1 text-sm font-medium">{t('plays')}</legend>
        <Segmented label={t('plays')} value={String(content.maxPlays)} options={PLAYS.map((n) => ({ value: String(n), label: n === 0 ? t('unlimited') : String(n) }))} onChange={(value) => onChange({ ...content, maxPlays: Number(value) })} />
        <p className="text-xs text-muted">{t('playsHint')}</p>
      </fieldset>

      <p className="rounded-[var(--radius-card)] bg-accent-soft px-3 py-2 text-xs text-accent-ink">{tPassage('pointsHint', { n: content.questions.length })}</p>
      <QuestionsEditor
        questions={content.questions}
        max={LISTENING_MAX_QUESTIONS}
        labels={{ kind: (kind) => t(`kinds.${kind}`), tfng: (value) => t(`tfng.${value}`) }}
        fillHint={t('fillHint')}
        onChange={(questions) => onChange({ ...content, questions })}
      />
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}

/** Nhóm chọn một: nút từ 44px, mục đang chọn đọc được bằng `aria-checked`. */
function Segmented<V extends string>({ label, value, options, onChange }: { label: string; value: V; options: { value: V; label: string }[]; onChange: (value: V) => void }) {
  return (
    <div role="radiogroup" aria-label={label} className="flex flex-wrap gap-1.5">
      {options.map((option) => (
        <button
          key={option.value}
          type="button"
          role="radio"
          aria-checked={option.value === value}
          onClick={() => (option.value === value ? undefined : onChange(option.value))}
          className={`min-h-11 min-w-14 rounded-[var(--radius-control)] border px-3 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${option.value === value ? 'border-primary bg-primary text-white' : 'border-control bg-surface hover:bg-raised'}`}
        >
          {option.label}
        </button>
      ))}
    </div>
  );
}
