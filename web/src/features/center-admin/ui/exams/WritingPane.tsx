'use client';

import { useTranslations } from 'next-intl';
import type { ReactNode } from 'react';
import { BlockView } from '@/features/activities/BlockView';
import { isRecord, parseActivity, type Block } from '@/features/activities/types';
import type { components } from '@/shared/api/schema';
import { StatusPill } from '@/shared/ui/StatusPill';
import type { WritingItem } from './grading';

type Grade = components['schemas']['AiWritingGrade'];

/** Đề bài của bài viết (khối chữ, ảnh, audio, đã bỏ đáp án): đọc bằng type guard của `parseActivity`; sai hình dạng thì không hiện đề (vẫn chấm được). */
function promptBlocks(prompt: unknown): Block[] {
  if (!isRecord(prompt)) return [];
  const parsed = parseActivity('WRITING', prompt);
  return parsed && parsed.type === 'WRITING' ? parsed.prompt : [];
}

/** Đánh số trong bài làm các đoạn AI dẫn làm bằng chứng (số trùng thứ tự tiêu chí ở bản chấm nháp). Đoạn không tìm thấy nguyên văn hay chồng lên đoạn trước thì bỏ qua. */
function marked(text: string, grade: Grade | undefined): ReactNode[] {
  const found = (grade?.criteria ?? [])
    .flatMap((criterion, index) => {
      const quote = criterion.evidence?.find(Boolean);
      const start = quote ? text.indexOf(quote) : -1;
      return quote && start >= 0 ? [{ start, end: start + quote.length, n: index + 1 }] : [];
    })
    .sort((a, b) => a.start - b.start);
  const out: ReactNode[] = [];
  let at = 0;
  for (const span of found) {
    if (span.start < at) continue;
    out.push(text.slice(at, span.start));
    out.push(
      <mark key={span.n} className="rounded-sm bg-pill-warning-bg text-ink">
        <span className="num mr-1 inline-grid size-5 place-items-center rounded-full bg-accent-ink align-text-bottom text-[11px] font-bold text-white">{span.n}</span>
        {text.slice(span.start, span.end)}
      </mark>,
    );
    at = span.end;
  }
  out.push(text.slice(at));
  return out;
}

/** Cột trái của màn chấm: đề bài và bài em viết. */
export function WritingPane({ item, label, grade }: { item: WritingItem; label: string; grade: Grade | undefined }) {
  const t = useTranslations('centerAdmin.writingDesk');
  const tWritings = useTranslations('centerAdmin.writings');
  const words = item.wordCount ?? 0;
  const enough = item.minWords == null || words >= item.minWords;
  const offTopic = grade?.flags?.find((flag) => flag === 'OFF_TOPIC' || flag === 'OFF_TOPIC_PARTIAL');

  return (
    <div className="min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-4 sm:p-5">
      <section aria-label={tWritings('prompt')}>
        <h2 className="text-xs font-semibold text-muted">
          {tWritings('prompt')} · {label}
        </h2>
        <div className="mt-2 rounded-[var(--radius-control)] bg-raised/70 p-3">
          <BlockView blocks={promptBlocks(item.prompt)} />
        </div>
      </section>
      <section aria-label={tWritings('answer')} className="mt-4">
        <div className="flex flex-wrap items-center gap-2">
          <h2 className="text-xs font-semibold text-muted">{tWritings('answer')}</h2>
          <StatusPill tone={item.minWords == null ? 'neutral' : enough ? 'positive' : 'warning'}>
            {item.minWords == null ? tWritings('words', { n: words }) : t(enough ? 'wordsEnough' : 'wordsShort', { n: words, min: item.minWords })}
          </StatusPill>
          {offTopic ? (
            <span className="ml-auto">
              <StatusPill tone="negative">{t('aiWarning', { flag: tWritings(`ai.flag.${offTopic as 'OFF_TOPIC' | 'OFF_TOPIC_PARTIAL'}`) })}</StatusPill>
            </span>
          ) : null}
        </div>
        <p lang="en" className="mt-2 text-[15px] leading-7 whitespace-pre-wrap">
          {marked(item.text ?? '', grade)}
        </p>
      </section>
    </div>
  );
}
