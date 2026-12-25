'use client';

import type { ReactNode } from 'react';
import { CriterionName } from './CriterionName';

/** Thanh điểm của một tiêu chí; con số luôn đứng cạnh bằng chữ nên thanh chỉ để nhìn. */
export function ScoreBar({ score, max, className = '' }: { score: number; max: number; className?: string }) {
  return (
    <span aria-hidden="true" className={`block h-2.5 overflow-hidden rounded-full bg-site-lift ${className}`}>
      <span className="block h-full rounded-full bg-site-navy" style={{ width: `${max > 0 ? Math.min(100, (score / max) * 100) : 0}%` }} />
    </span>
  );
}

/** Điểm từng tiêu chí (mockup 80, khung 09): tên, thanh, điểm trên tối đa, và lời giải thích nếu có. */
export function CriteriaList({ criteria }: { criteria: { code: string; max: number; score: number | null; reason?: ReactNode }[] }) {
  return (
    <ul className="flex flex-col divide-y divide-site-line">
      {criteria.map((criterion) => (
        <li key={criterion.code} className="grid grid-cols-[minmax(0,1fr)_6rem_3rem] items-center gap-x-3 py-2.5 sm:grid-cols-[minmax(0,1fr)_9rem_3rem]">
          <CriterionName codes={[criterion.code]} />
          <ScoreBar score={criterion.score ?? 0} max={criterion.max} />
          <span className="num text-right font-display font-bold text-site-ink">
            {criterion.score ?? '–'}/{criterion.max}
          </span>
          {criterion.reason ? <span className="col-span-3 mt-1 text-sm text-site-text-2">{criterion.reason}</span> : null}
        </li>
      ))}
    </ul>
  );
}
