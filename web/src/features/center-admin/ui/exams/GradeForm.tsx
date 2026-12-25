'use client';

import { useMutation } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import { useId, useRef, useState, type KeyboardEvent } from 'react';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { AiDraftPanel, aiMarks, type useWritingDraft } from './AiDraftPanel';
import { CRITERION_NAMES } from './criteria';
import { criteriaOf, parseScore, previewScore, refOf, roundBand, sum, type Marks, type WritingItem } from './grading';

/** Phím chọn tiêu chí, theo thứ tự tiêu chí (bộ nhiều nhất có bốn). */
const KEYS = ['q', 'w', 'e', 'r'] as const;
const KEY_HINT = 'num rounded border border-control bg-surface px-1 text-[11px] font-bold text-muted';

type Props = {
  item: WritingItem;
  /** Mọi bài viết của cùng lần thi, theo thứ tự trong đề (để tính band Viết và điểm thô cả đề). */
  siblings: WritingItem[];
  draft: ReturnType<typeof useWritingDraft>;
  aiOn: boolean;
  /** Nhãn của nút lưu rồi sang bài kế. */
  nextLabel: string;
  onDirty: (dirty: boolean) => void;
  onSaved: (saved: WritingItem, next: boolean) => void;
};

/**
 * Phiếu chấm (mockup 82-01, 04, 05): mỗi tiêu chí chọn một số nguyên bằng nhóm nút (radio thật nên dùng được bàn phím), điểm bài tính sẵn ngay, lưu chỉ bật khi chấm đủ. Bài không có bộ tiêu chí
 * thì nhập một điểm theo thang của đề như trước. Phím tắt chỉ chạy khi tiêu điểm đang ở trong phiếu và không gõ chữ: Q W E R chọn tiêu chí, số để cho điểm, C nhận xét, A xem bản AI, S lưu,
 * Ctrl+Enter lưu rồi sang bài kế.
 */
export function GradeForm({ item, siblings, draft, aiOn, nextLabel, onDirty, onSaved }: Props) {
  const t = useTranslations('centerAdmin.writingDesk');
  const tWritings = useTranslations('centerAdmin.writings');
  const tGloss = useTranslations('centerAdmin.writings.ai.criterion');
  const locale = useLocale();
  const format = useFormatter();
  const errorText = useErrorMessage();
  const id = useId();
  const criteria = criteriaOf(item);
  const scale = item.scoreScale ?? 'NONE';
  const [marks, setMarks] = useState<Marks>(() => Object.fromEntries((criteria ?? []).flatMap((c) => (item.grades?.[c.code] === undefined ? [] : [[c.code, item.grades[c.code]]]))));
  const [score, setScore] = useState(item.score == null ? '' : String(item.score));
  const [comment, setComment] = useState(item.comment ?? '');
  const [invalid, setInvalid] = useState(false);
  const [tab, setTab] = useState<'mine' | 'ai'>('mine');
  // Tiêu chí đang nhận phím số.
  const [active, setActive] = useState(0);
  const root = useRef<HTMLDivElement>(null);
  const commentBox = useRef<HTMLTextAreaElement>(null);

  const band = (value: number) => format.number(value, { minimumFractionDigits: 1, maximumFractionDigits: 2 });
  const preview = criteria ? previewScore(scale, criteria, marks) : parseScore(scale, score);
  const ready = criteria ? preview !== null : score.trim() !== '';
  const ai = aiOn ? aiMarks(draft.data?.draft?.grade, criteria) : {};
  const aiTotal = criteria ? previewScore(scale, criteria, ai) : null;

  const save = useMutation({
    mutationFn: ({ value }: { value: number | null; next: boolean }) => {
      const body = criteria ? { criteria: marks, comment: comment.trim() } : { score: value, comment: comment.trim() };
      const { attemptId, activityId } = refOf(item);
      return api.put<WritingItem>(`/api/admin/reports/exam-writings/${attemptId}/${activityId}`, body);
    },
    onSuccess: (saved, { next }) => {
      onDirty(false);
      onSaved(saved, next);
    },
  });

  function submit(next: boolean) {
    if (!ready || save.isPending) return;
    const value = criteria ? null : parseScore(scale, score);
    if (!criteria && value === null) {
      setInvalid(true);
      return;
    }
    save.mutate({ value, next });
  }

  function choose(code: string, value: number) {
    setMarks((current) => ({ ...current, [code]: value }));
    onDirty(true);
  }

  const radio = (criterion: number, value: number) => root.current?.querySelector<HTMLInputElement>(`input[data-criterion="${criterion}"][value="${value}"]`);

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
      event.preventDefault();
      submit(true);
      return;
    }
    const target = event.target as HTMLElement;
    const typing = target instanceof HTMLTextAreaElement || target instanceof HTMLSelectElement || (target instanceof HTMLInputElement && target.type !== 'radio');
    if (typing || event.ctrlKey || event.metaKey || event.altKey) return;
    const key = event.key.toLowerCase();
    const picked = KEYS.findIndex((item) => item === key);
    if (criteria && picked >= 0 && picked < criteria.length) {
      event.preventDefault();
      setTab('mine');
      setActive(picked);
      // Phiếu có thể đang ẩn (tab AI): đưa tiêu điểm sau khi vẽ lại.
      const code = criteria[picked]!.code;
      requestAnimationFrame(() => radio(picked, marks[code] ?? 0)?.focus());
    } else if (criteria && /^\d$/.test(key)) {
      const current = criteria[active];
      if (!current || Number(key) > current.max) return;
      event.preventDefault();
      choose(current.code, Number(key));
      radio(active, Number(key))?.focus();
    } else if (key === 's') {
      event.preventDefault();
      submit(false);
    } else if (key === 'c') {
      event.preventDefault();
      setTab('mine');
      requestAnimationFrame(() => commentBox.current?.focus());
    } else if (key === 'a' && aiOn) {
      event.preventDefault();
      setTab((value) => (value === 'ai' ? 'mine' : 'ai'));
    }
  }

  function fill(next: Marks, summary: string) {
    setMarks((current) => ({ ...current, ...next }));
    setComment((current) => current || summary);
    onDirty(true);
    setTab('mine');
  }

  // Band Viết IELTS: (Task 1 + 2 × Task 2) : 3, làm tròn tới 0,5 (`ExamScoring`); chỉ tính được khi bài kia đã có điểm.
  const pair = siblings.filter((other) => other.section === item.section);
  const index = pair.findIndex((other) => other.activityId === item.activityId);
  const other = scale === 'IELTS_BAND' && pair.length === 2 ? pair[1 - index] : undefined;
  const writingBand = () => {
    if (!other) return null;
    if (other.score == null || preview === null) return t('writingBandLater');
    const [task1, task2] = index === 0 ? [preview, other.score] : [other.score, preview];
    const raw = (task1 + 2 * task2) / 3;
    return t('writingBand', { task1: band(task1), task2: band(task2), raw: format.number(raw, { maximumFractionDigits: 2 }), band: band(roundBand(raw)) });
  };
  const given = criteria?.flatMap((c) => (marks[c.code] === undefined ? [] : [marks[c.code]!])) ?? [];
  // TOEIC Viết: điểm thô cả đề là tổng các bài em đã làm; bài đang chấm lấy số đang chọn.
  const rawDone = siblings.map((s) => (s.activityId === item.activityId ? preview : (s.score ?? null)));
  const rawScores = rawDone.filter((value): value is number => value !== null);
  const rawMax = sum(siblings.map((s) => sum((s.criteria ?? []).map((c) => c.max ?? 0))));

  return (
    <div ref={root} onKeyDown={onKeyDown} className="flex min-w-0 flex-col gap-4 rounded-[var(--radius-card)] border border-border bg-surface p-4">
      {aiOn ? (
        <div role="tablist" aria-label={t('sheet')} className="grid grid-cols-2 gap-0.5 rounded-[var(--radius-control)] border border-control p-0.5">
          {(['mine', 'ai'] as const).map((value) => (
            <button
              key={value}
              type="button"
              role="tab"
              id={`${id}-tab-${value}`}
              aria-selected={tab === value}
              onClick={() => setTab(value)}
              className={`min-h-11 rounded-[6px] px-3 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-accent ${tab === value ? 'bg-primary text-white' : 'text-ink hover:bg-raised'}`}
            >
              {t(`tab.${value}`)}
            </button>
          ))}
        </div>
      ) : null}

      {aiOn ? (
        <div role="tabpanel" aria-labelledby={`${id}-tab-ai`} hidden={tab !== 'ai'}>
          <AiDraftPanel
            attempt={refOf(item)}
            view={draft}
            criteria={criteria}
            onUse={(code, value) => choose(code, value)}
            onUseAll={fill}
            onUseScore={
              criteria === null && scale === 'NONE'
                ? (value, summary) => {
                    setScore(String(value));
                    setInvalid(false);
                    fill({}, summary);
                  }
                : null
            }
          />
        </div>
      ) : null}

      <div role={aiOn ? 'tabpanel' : undefined} aria-labelledby={aiOn ? `${id}-tab-mine` : undefined} hidden={tab !== 'mine'} className={tab === 'mine' ? 'flex flex-col gap-4' : undefined}>
        {criteria && item.status === 'GRADED' && !item.grades && item.score != null ? <Notice tone="warning">{t('oldScore', { score: format.number(item.score) })}</Notice> : null}

        {criteria ? (
          criteria.map((criterion, position) => {
            const holistic = criterion.code === 'HOLISTIC';
            const name = holistic ? t('holistic') : (CRITERION_NAMES[criterion.code] ?? criterion.code);
            const gloss = !holistic && locale === 'vi' && tGloss.has(criterion.code as 'CONTENT') ? tGloss(criterion.code as 'CONTENT') : null;
            const suggested = ai[criterion.code];
            return (
              <fieldset key={criterion.code} onFocus={() => setActive(position)} className={`min-w-0 rounded-[var(--radius-control)] p-1.5 ${active === position ? 'bg-accent-soft/60' : ''}`}>
                <legend className="sr-only">{gloss ? `${name}, ${gloss}` : name}</legend>
                <div aria-hidden="true" className="flex flex-wrap items-center gap-2 text-sm">
                  {position < KEYS.length ? <span className={`hidden lg:inline ${KEY_HINT}`}>{KEYS[position]!.toUpperCase()}</span> : null}
                  <span className="font-bold">{name}</span>
                  {gloss ? <span className="text-[13px] text-muted">{gloss}</span> : null}
                  {suggested !== undefined ? <span className="num ml-auto rounded-md bg-accent-soft px-2 py-0.5 text-[13px] font-semibold text-accent-ink">{t('aiEstimate', { score: suggested })}</span> : null}
                </div>
                <div className="mt-1.5 grid grid-cols-[repeat(auto-fill,minmax(2.75rem,1fr))] gap-1">
                  {Array.from({ length: criterion.max + 1 }, (_, value) => (
                    <label key={value} className="relative block">
                      <input
                        type="radio"
                        className="peer sr-only"
                        name={`${id}-${criterion.code}`}
                        value={value}
                        data-criterion={position}
                        checked={marks[criterion.code] === value}
                        onChange={() => choose(criterion.code, value)}
                        aria-label={suggested === value ? t('markAi', { value }) : String(value)}
                      />
                      <span
                        className={`num grid h-11 cursor-pointer place-items-center rounded-[var(--radius-control)] border text-[15px] font-semibold peer-checked:border-primary peer-checked:bg-primary peer-checked:text-white peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-accent ${suggested === value ? 'border-2 border-dashed border-accent bg-accent-soft' : 'border-control bg-surface hover:bg-raised'}`}
                      >
                        {value}
                      </span>
                    </label>
                  ))}
                </div>
              </fieldset>
            );
          })
        ) : (
          <TextField
            label={tWritings('score', { scale: tWritings(`scale.${scale as 'NONE'}`) })}
            hint={tWritings(`scaleHint.${scale as 'NONE'}`)}
            inputMode="decimal"
            value={score}
            maxLength={5}
            error={invalid ? tWritings('scoreInvalid') : undefined}
            onChange={(event) => {
              setScore(event.target.value);
              setInvalid(false);
              onDirty(true);
            }}
          />
        )}

        {criteria ? (
          <div role="status" aria-label={t('computed')} className="flex flex-wrap items-center gap-x-4 gap-y-1 rounded-[var(--radius-control)] border border-border px-4 py-3">
            <p className="max-w-40 text-center">
              <span className="block text-xs font-semibold text-muted">{t(scale === 'IELTS_BAND' ? 'total.band' : scale === 'TOEIC_RAW' ? 'total.raw' : 'total.sum')}</span>
              <span className="num text-3xl font-extrabold text-accent-ink">
                {scale === 'IELTS_BAND' ? (preview === null ? '–' : band(preview)) : scale === 'TOEIC_RAW' ? (rawScores.length ? sum(rawScores) : '–') : preview === null ? '–' : sum(given)}
              </span>
              {scale === 'IELTS_BAND' ? null : <span className="num text-lg font-bold text-muted"> / {scale === 'TOEIC_RAW' ? rawMax : sum(criteria.map((c) => c.max))}</span>}
            </p>
            <div className="min-w-0 flex-1 basis-48 text-sm">
              <p className="num font-semibold">
                {scale === 'TOEIC_RAW'
                  ? t('rawProgress', { done: rawScores.length, total: siblings.length })
                  : preview === null
                    ? t('progress', { done: given.length, total: criteria.length })
                    : scale === 'IELTS_BAND'
                      ? t('formula.band', { marks: given.join(' + '), n: given.length, average: format.number(sum(given) / given.length, { maximumFractionDigits: 2 }) })
                      : t('formula.percent', { marks: given.join(' + '), sum: sum(given), percent: preview })}
              </p>
              <p className="num text-[13px] text-muted">
                {[
                  scale === 'TOEIC_RAW' ? t('noScaled') : null,
                  aiTotal === null ? null : t('aiEstimate', { score: scale === 'IELTS_BAND' ? band(aiTotal) : aiTotal }),
                  writingBand(),
                ]
                  .filter(Boolean)
                  .join(' · ')}
              </p>
            </div>
          </div>
        ) : null}

        <div>
          <label htmlFor={`${id}-comment`} className="mb-1.5 block text-sm font-medium">
            {tWritings('comment')}
          </label>
          <textarea
            id={`${id}-comment`}
            ref={commentBox}
            rows={3}
            maxLength={2000}
            value={comment}
            onChange={(event) => {
              setComment(event.target.value);
              onDirty(true);
            }}
            className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
          />
        </div>
        <p className="text-[13px] text-muted">
          {t('onlySaved')}
          {criteria ? <span className="hidden lg:inline"> {t('keys', { letters: KEYS.slice(0, criteria.length).join(' ').toUpperCase(), max: Math.max(...criteria.map((c) => c.max)) })}</span> : null}
        </p>
      </div>

      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      <div className="flex flex-wrap justify-between gap-2 border-t border-rule pt-3">
        <Button className="h-11" disabled={!ready} pending={save.isPending && !save.variables?.next} onClick={() => submit(false)}>
          {item.status === 'GRADED' ? tWritings('regrade') : tWritings('grade')}
        </Button>
        <Button variant="primary" className="h-11" disabled={!ready} pending={save.isPending && save.variables?.next} onClick={() => submit(true)}>
          {nextLabel}
        </Button>
      </div>
    </div>
  );
}
