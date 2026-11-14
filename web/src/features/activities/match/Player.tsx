'use client';

import { useState } from 'react';
import { useTranslations } from 'next-intl';
import { Choice, type Verdict } from '../Choice';
import type { PlayerProps } from '../player';
import { boolMap, isRecord } from '../types';

/**
 * MATCH: nối cặp bằng CHẠM, không cần kéo (AGENTS.md, mục PWA: kéo thả luôn có cách thay thế bằng chạm). Chạm một mục
 * bên trái, rồi chạm mục bên phải để nối; chạm lại mục đã nối để gỡ. Id là token mờ của api, không phải id giáo viên đặt.
 */
export function MatchPlayer({ activity, feedback, onChange, initial }: PlayerProps<'MATCH'>) {
  const t = useTranslations('student.learn.match');
  // Đề thi mở lại: token của api tính lại giống hệt cho cùng bản đề, nên cặp đã lưu khớp với mục đang hiện. Bỏ cặp lạ cho chắc.
  const [pairs, setPairs] = useState<Record<string, string>>(() =>
    initial && 'pairs' in initial
      ? Object.fromEntries(
          Object.entries(initial.pairs).filter(([left, right]) => activity.lefts.some((item) => item.id === left) && activity.rights.some((item) => item.id === right)),
        )
      : {},
  );
  const [selected, setSelected] = useState<string | null>(null);
  const done = feedback !== null;
  const results = boolMap(feedback?.results);
  const correctPairs = isRecord(feedback?.correct?.pairs) ? feedback.correct.pairs : {};

  const rightText = (id: string | undefined) => activity.rights.find((right) => right.id === id)?.text ?? '';
  const usedRights = new Set(Object.values(pairs));

  const update = (next: Record<string, string>) => {
    setPairs(next);
    onChange(Object.keys(next).length === activity.lefts.length ? { pairs: next } : null);
  };
  const without = (leftId: string) => Object.fromEntries(Object.entries(pairs).filter(([key]) => key !== leftId));

  const tapLeft = (leftId: string) => {
    if (leftId in pairs) {
      update(without(leftId));
      setSelected(leftId);
    } else {
      setSelected(selected === leftId ? null : leftId);
    }
  };
  const tapRight = (rightId: string) => {
    if (usedRights.has(rightId)) {
      const owner = Object.keys(pairs).find((key) => pairs[key] === rightId);
      if (owner) update(without(owner));
      return;
    }
    if (selected === null) return;
    update({ ...pairs, [selected]: rightId });
    setSelected(null);
  };

  return (
    <div className="flex flex-col gap-3">
      <p className="text-sm text-muted">{t('hint')}</p>
      <div className="grid grid-cols-2 gap-3">
        <div className="flex flex-col gap-2" role="group" aria-label={t('lefts')}>
          {activity.lefts.map((left) => {
            const verdict: Verdict = done ? (results[left.id] ? 'right' : 'wrong') : null;
            const paired = pairs[left.id];
            const correctRight = correctPairs[left.id];
            return (
              <div key={left.id} className="flex flex-col gap-1">
                <Choice compact selected={selected === left.id || (paired !== undefined && !done)} verdict={verdict} verdictLabel={verdict === 'right' ? t('right') : t('wrong')} disabled={done} onClick={() => tapLeft(left.id)}>
                  {left.imageUrl ? (
                    // eslint-disable-next-line @next/next/no-img-element -- URL ký đổi mỗi giờ (AGENTS.md, mục Giao diện)
                    <img src={left.imageUrl} alt="" width={96} height={96} className="mb-1 h-auto max-h-16 w-auto rounded-[var(--radius-control)]" />
                  ) : null}
                  {left.text}
                  {paired ? <span className="mt-0.5 block text-sm font-medium">{t('matched', { text: rightText(paired) })}</span> : null}
                </Choice>
                {done && verdict === 'wrong' ? <p className="px-1 text-sm text-negative">{t('correctIs', { text: rightText(typeof correctRight === 'string' ? correctRight : undefined) })}</p> : null}
              </div>
            );
          })}
        </div>
        <div className="flex flex-col gap-2" role="group" aria-label={t('rights')}>
          {activity.rights.map((right) => (
            <Choice compact key={right.id} selected={usedRights.has(right.id)} disabled={done} onClick={() => tapRight(right.id)}>
              {right.text}
            </Choice>
          ))}
        </div>
      </div>
    </div>
  );
}
