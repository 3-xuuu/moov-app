'use client';

import { useTranslations } from 'next-intl';
import { useId, useState } from 'react';
import { BlockView } from '../BlockView';
import type { PlayerProps } from '../player';

/**
 * WRITING: đề và ô viết, đếm số từ theo gợi ý `maxWords` (không chặn). Api giữ tối đa 6.000 ký tự. Bài viết không chấm tự động: ở đề thi kết quả ghi "chờ giáo viên
 * chấm"; ở bài học là luyện tập, em bấm "AI chấm bài" để xem nhận xét tham khảo.
 */
export function WritingPlayer({ activity, feedback, onChange, initial }: PlayerProps<'WRITING'>) {
  const t = useTranslations('student.learn.writing');
  const id = useId();
  const [text, setText] = useState(() => (initial && 'text' in initial ? initial.text : ''));
  const words = text.trim() ? text.trim().split(/\s+/).length : 0;
  const over = activity.maxWords !== null && words > activity.maxWords;
  return (
    <div className="flex flex-col gap-3">
      <BlockView blocks={activity.prompt} />
      <label htmlFor={id} className="font-display text-[15px] font-semibold text-muted">
        {t('label')}
      </label>
      <textarea
        id={id}
        value={text}
        disabled={feedback !== null}
        maxLength={6000}
        rows={8}
        aria-describedby={`${id}-count`}
        onChange={(event) => {
          setText(event.target.value);
          onChange(event.target.value.trim() ? { text: event.target.value } : null);
        }}
        className="w-full rounded-[var(--radius-card)] border-2 border-control bg-surface px-4 py-3 text-lg leading-relaxed outline-none focus:border-accent disabled:cursor-default"
      />
      <p id={`${id}-count`} className={`num text-sm ${over ? 'font-semibold text-negative' : 'text-muted'}`}>
        {activity.maxWords !== null ? t('countMax', { n: words, max: activity.maxWords }) : t('count', { n: words })}
      </p>
    </div>
  );
}
