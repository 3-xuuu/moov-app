'use client';

import { useId, useState } from 'react';
import { useTranslations } from 'next-intl';
import { BlockView } from '../BlockView';
import { Choice, type Verdict } from '../Choice';
import type { PlayerProps } from '../player';
import { stringList } from '../types';

/** MCQ: một đáp án (radio) hoặc nhiều đáp án (checkbox, đúng và đủ mới được điểm). Đáp án đúng chỉ hiện sau khi nộp. */
export function McqPlayer({ activity, feedback, onChange, initial }: PlayerProps<'MCQ'>) {
  const t = useTranslations('student.learn.mcq');
  const name = useId();
  const [chosen, setChosen] = useState<string[]>(() => (initial && 'optionIds' in initial ? initial.optionIds : []));
  const correct = stringList(feedback?.correct?.optionIds);

  const toggle = (id: string) => {
    const next = activity.multiple ? (chosen.includes(id) ? chosen.filter((entry) => entry !== id) : [...chosen, id]) : [id];
    setChosen(next);
    onChange(next.length > 0 ? { optionIds: next } : null);
  };

  const verdictOf = (id: string): Verdict => {
    if (!feedback) return null;
    const isCorrect = correct.includes(id);
    if (chosen.includes(id)) return isCorrect ? 'right' : 'wrong';
    return isCorrect ? 'missed' : null;
  };
  const labelOf = (verdict: Verdict) => (verdict === 'right' ? t('right') : verdict === 'wrong' ? t('wrong') : verdict === 'missed' ? t('missed') : undefined);

  return (
    <div className="flex flex-col gap-4">
      <BlockView blocks={activity.prompt} />
      <div role={activity.multiple ? 'group' : 'radiogroup'} aria-label={t('options')} className="flex flex-col gap-2">
        {activity.multiple ? <p className="text-sm text-muted">{t('multipleHint')}</p> : null}
        {activity.options.map((option, index) => {
          const verdict = verdictOf(option.id);
          return (
            <Choice
              key={option.id}
              kind={activity.multiple ? 'checkbox' : 'radio'}
              name={name}
              selected={chosen.includes(option.id)}
              verdict={verdict}
              verdictLabel={labelOf(verdict)}
              badge={String.fromCharCode(65 + index)}
              disabled={feedback !== null}
              onClick={() => toggle(option.id)}
            >
              {option.text}
            </Choice>
          );
        })}
      </div>
    </div>
  );
}
