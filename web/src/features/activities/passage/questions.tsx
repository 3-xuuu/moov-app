'use client';

import { useId, useState } from 'react';
import { useTranslations } from 'next-intl';
import { Choice, type Verdict } from '../Choice';
import { ChoiceAudio, ChoiceImage, PICTURE_GRID, pictureGrid, WithAudio } from '../ChoiceMedia';
import { MathText } from '../MathText';
import { boolMap, isRecord, stringList, type Answer, type Feedback, type PassagePick, type PassageQuestion } from '../types';

const TFNG = ['TRUE', 'FALSE', 'NOT_GIVEN'] as const;
export type Tfng = (typeof TFNG)[number];

/** Câu con đã trả lời đủ định dạng thì mới có trong câu trả lời gửi lên; chưa trả lời câu nào thì chưa nộp được. */
function toAnswer(picks: Record<string, PassagePick>) {
  const answers = Object.fromEntries(Object.entries(picks).filter(([, pick]) => ('optionIds' in pick ? pick.optionIds.length > 0 : 'value' in pick ? pick.value !== '' : pick.text.trim() !== '')));
  return Object.keys(answers).length > 0 ? { answers } : null;
}

/**
 * Câu con của bài đọc (PASSAGE) và bài nghe (LISTENING): trắc nghiệm một hay nhiều đáp án, Đúng/Sai/Không nói tới, điền từ. Trả lời từng câu con; câu bỏ trống tính
 * là chưa làm. Đáp án đúng và đúng sai từng câu chỉ hiện sau khi nộp (`feedback.results`, `feedback.correct`). `tfngLabel` là chữ của ba lựa chọn: mỗi loại bài một bộ.
 */
export function QuestionList({ questions, feedback, onChange, initial, tfngLabel }: { questions: PassageQuestion[]; feedback: Feedback | null; onChange: (answer: Answer | null) => void; initial?: Answer | null; tfngLabel: (value: Tfng) => string }) {
  const t = useTranslations('student.learn.passage');
  const [picks, setPicks] = useState<Record<string, PassagePick>>(() => (initial && 'answers' in initial && !Array.isArray(initial.answers) ? initial.answers : {}));
  const results = boolMap(feedback?.results);
  const correct = feedback?.correct ?? null;
  const done = feedback !== null;

  const set = (id: string, pick: PassagePick) => {
    const next = { ...picks, [id]: pick };
    setPicks(next);
    onChange(toAnswer(next));
  };

  return (
    <>
      <ol className="flex flex-col gap-8">
        {questions.map((question, index) => (
          <li key={question.id} data-question={question.id} tabIndex={-1} className="flex scroll-mt-40 flex-col gap-3 outline-none">
            <p className="font-display text-lg leading-snug font-bold">
              <span className="num mr-2 font-semibold text-muted">{index + 1}.</span>
              {question.prompt}
            </p>
            <ChoiceImage url={question.imageUrl} large />
            <ChoiceAudio url={question.audioUrl} />
            <QuestionInput question={question} pick={picks[question.id]} disabled={done} onPick={(pick) => set(question.id, pick)} expected={expectedOf(correct, question.id)} verdict={done ? results[question.id] === true : null} tfngLabel={tfngLabel} />
          </li>
        ))}
      </ol>
      {done ? <p className="num text-sm text-muted">{t('score', { right: Object.values(results).filter(Boolean).length, total: questions.length })}</p> : null}
    </>
  );
}

/** Đáp án đúng của một câu con trong `feedback.correct` (bản đồ id câu con sang đáp án). */
function expectedOf(correct: Record<string, unknown> | null, id: string): Record<string, unknown> | null {
  const entry = correct?.[id];
  return isRecord(entry) ? entry : null;
}

function QuestionInput({ question, pick, disabled, onPick, expected, verdict, tfngLabel }: { question: PassageQuestion; pick: PassagePick | undefined; disabled: boolean; onPick: (pick: PassagePick) => void; expected: Record<string, unknown> | null; verdict: boolean | null; tfngLabel: (value: Tfng) => string }) {
  const t = useTranslations('student.learn.passage');
  const name = useId();
  if (question.kind === 'MCQ') {
    const chosen = pick && 'optionIds' in pick ? pick.optionIds : [];
    const right = stringList(expected?.optionIds);
    return (
      <div role={question.multiple ? 'group' : 'radiogroup'} aria-label={question.prompt} className={pictureGrid(question.options) ? PICTURE_GRID : 'flex flex-col gap-2'}>
        {question.multiple ? <p className="col-span-full text-sm text-muted">{t('multipleHint')}</p> : null}
        {question.options.map((option, index) => {
          const verdictOf: Verdict = !disabled ? null : chosen.includes(option.id) ? (right.includes(option.id) ? 'right' : 'wrong') : right.includes(option.id) ? 'missed' : null;
          return (
            <WithAudio key={option.id} url={option.audioUrl}>
            <Choice kind={question.multiple ? 'checkbox' : 'radio'} name={name} selected={chosen.includes(option.id)} verdict={verdictOf} verdictLabel={verdictOf === 'right' ? t('right') : verdictOf === 'wrong' ? t('wrong') : verdictOf === 'missed' ? t('missed') : undefined}
              badge={String.fromCharCode(65 + index)} image={option.imageUrl} disabled={disabled}
              onClick={() => onPick({ optionIds: question.multiple ? (chosen.includes(option.id) ? chosen.filter((id) => id !== option.id) : [...chosen, option.id]) : [option.id] })}>
              <MathText text={option.text} />
            </Choice>
            </WithAudio>
          );
        })}
      </div>
    );
  }
  if (question.kind === 'TFNG') {
    const value = pick && 'value' in pick ? pick.value : '';
    const right = typeof expected?.value === 'string' ? expected.value : '';
    return (
      <div role="radiogroup" aria-label={question.prompt} className={disabled ? 'flex flex-col gap-2' : 'grid grid-cols-3 gap-2'}>
        {TFNG.map((option) => {
          const verdictOf: Verdict = !disabled ? null : value === option ? (right === option ? 'right' : 'wrong') : right === option ? 'missed' : null;
          return (
            <Choice key={option} center={!disabled} kind="radio" name={name} selected={value === option} verdict={verdictOf} verdictLabel={verdictOf === 'right' ? t('right') : verdictOf === 'wrong' ? t('wrong') : verdictOf === 'missed' ? t('missed') : undefined} disabled={disabled} onClick={() => onPick({ value: option })}>
              {tfngLabel(option)}
            </Choice>
          );
        })}
      </div>
    );
  }
  const text = pick && 'text' in pick ? pick.text : '';
  const accepted = stringList(expected?.answers);
  return (
    <div className="flex flex-col gap-1">
      <input
        type="text"
        value={text}
        disabled={disabled}
        maxLength={200}
        autoComplete="off"
        autoCapitalize="none"
        autoCorrect="off"
        spellCheck={false}
        aria-label={t('fillLabel', { prompt: question.prompt })}
        onChange={(event) => onPick({ text: event.target.value })}
        className={`h-12 w-full max-w-sm rounded-[var(--radius-control)] border-2 bg-surface px-3 text-lg outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track disabled:opacity-80 ${
          verdict === null ? 'border-control' : verdict ? 'border-positive' : 'border-negative'
        }`}
      />
      {disabled && verdict === false && accepted.length > 0 ? <p className="text-sm font-medium">{t('acceptedAnswers', { answers: accepted.join(' / ') })}</p> : null}
    </div>
  );
}
