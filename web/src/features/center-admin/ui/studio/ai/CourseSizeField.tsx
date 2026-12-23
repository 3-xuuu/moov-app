'use client';

import { useTranslations } from 'next-intl';
import { useId } from 'react';
import { Button } from '@/shared/ui/Button';
import { TextField } from '@/shared/ui/TextField';
import { MAX_LESSONS, MAX_PER_LEVEL, nextKey, sizeTotals, type ModuleSize } from './aiCourse';

type SizeRow = { k: string; lessons: string; activities: string };

/** Quy mô khoá đang nhập: các ô số giữ chuỗi đang gõ. `even`: ba số chung cho mọi chương; `each`: mỗi chương một dòng. */
export type SizeDraft = { mode: 'even' | 'each'; modules: string; lessonsPer: string; activitiesPer: string; rows: SizeRow[] };

export const INITIAL_SIZE: SizeDraft = { mode: 'even', modules: '3', lessonsPer: '3', activitiesPer: '3', rows: [] };

/** Số nguyên trong khoảng 1 đến trần, hoặc null (trống, chữ, số lẻ, ngoài khoảng): ô số giữ chuỗi đang gõ nên cần phân tích. */
function whole(value: string): number | null {
  if (!/^\d{1,2}$/.test(value.trim())) return null;
  const n = Number(value);
  return n >= 1 && n <= MAX_PER_LEVEL ? n : null;
}

/** Quy mô từng chương, hoặc null nếu còn ô sai. */
export function parseSizes(draft: SizeDraft): ModuleSize[] | null {
  if (draft.mode === 'even') {
    const m = whole(draft.modules);
    const l = whole(draft.lessonsPer);
    const a = whole(draft.activitiesPer);
    return m == null || l == null || a == null ? null : Array.from({ length: m }, () => ({ lessons: l, activitiesPerLesson: a }));
  }
  const sizes: ModuleSize[] = [];
  for (const row of draft.rows) {
    const lessons = whole(row.lessons);
    const activitiesPerLesson = whole(row.activities);
    if (lessons == null || activitiesPerLesson == null) return null;
    sizes.push({ lessons, activitiesPerLesson });
  }
  return sizes.length > 0 ? sizes : null;
}

/** Quy mô khi chỉ soạn cho một chương: hai ô số của chế độ đều, số chương là 1. */
export const oneModuleSize = (draft: SizeDraft): SizeDraft => ({ ...draft, mode: 'even', modules: '1' });

const NUMBER =
  'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base tabular-nums outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative';

/**
 * "Quy mô khoá" của AI tạo cả khoá: đều cho mọi chương (ba ô như trước), hoặc tuỳ từng chương (mỗi chương một dòng: số bài học, số bài tập mỗi bài học). Chuyển sang "tuỳ từng chương"
 * lần đầu thì các dòng lấy theo ba số đều đang nhập; chuyển qua lại giữ nguyên các dòng đã sửa.
 */
export function CourseSizeField({
  value,
  onChange,
  maxActivities,
  disabled,
  oneModule = false,
  legend,
}: {
  value: SizeDraft;
  onChange: (next: SizeDraft) => void;
  maxActivities: number;
  disabled?: boolean;
  /** Thêm bài học vào MỘT chương có sẵn: chỉ còn số bài học và số bài tập (người gọi phân tích `value` với số chương là 1). */
  oneModule?: boolean;
  legend?: string;
}) {
  const t = useTranslations('centerAdmin.aiCourse.request');
  const tEditor = useTranslations('centerAdmin.aiCourse.editor');
  const id = useId();
  const sizes = parseSizes(oneModule ? oneModuleSize(value) : value);
  const totals = sizeTotals(sizes ?? []);
  const tooLarge = totals.lessons > MAX_LESSONS || totals.activities > maxActivities;

  function pickMode(mode: SizeDraft['mode']) {
    if (mode === value.mode) return;
    if (mode === 'each' && value.rows.length === 0) {
      const count = whole(value.modules) ?? 3;
      const lessons = whole(value.lessonsPer) != null ? value.lessonsPer : '3';
      const activities = whole(value.activitiesPer) != null ? value.activitiesPer : '3';
      onChange({ ...value, mode, rows: Array.from({ length: count }, () => ({ k: nextKey(), lessons, activities })) });
      return;
    }
    onChange({ ...value, mode });
  }

  const setRow = (k: string, patch: Partial<SizeRow>) => onChange({ ...value, rows: value.rows.map((row) => (row.k === k ? { ...row, ...patch } : row)) });
  const removeRow = (k: string) => onChange({ ...value, rows: value.rows.filter((row) => row.k !== k) });
  function addRow() {
    const last = value.rows[value.rows.length - 1];
    onChange({ ...value, rows: [...value.rows, { k: nextKey(), lessons: last?.lessons ?? '3', activities: last?.activities ?? '3' }] });
  }
  const badRow = value.rows.findIndex((row) => whole(row.lessons) == null || whole(row.activities) == null);

  return (
    <fieldset className="mt-4 min-w-0" disabled={disabled}>
      <legend className="mb-2 text-sm font-medium">{legend ?? t('size')}</legend>
      <div className={oneModule ? 'hidden' : 'inline-flex flex-wrap gap-0.5 rounded-[9px] bg-raised p-[3px]'}>
        {(['even', 'each'] as const).map((mode) => (
          <label
            key={mode}
            className={`inline-flex h-10 cursor-pointer items-center rounded-[7px] px-3 text-sm font-semibold has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-accent ${
              value.mode === mode ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'
            }`}
          >
            <input type="radio" name={`${id}-mode`} value={mode} checked={value.mode === mode} onChange={() => pickMode(mode)} className="sr-only" />
            {t(`sizeMode.${mode}`)}
          </label>
        ))}
      </div>

      {value.mode === 'even' || oneModule ? (
        <div className={`mt-3 grid gap-4 ${oneModule ? 'sm:grid-cols-2' : 'sm:grid-cols-3'}`}>
          <TextField className={oneModule ? 'hidden' : undefined} label={t('modules')} type="number" inputMode="numeric" min={1} max={MAX_PER_LEVEL} value={value.modules} onChange={(e) => onChange({ ...value, modules: e.target.value })} error={whole(value.modules) == null ? t('range', { max: MAX_PER_LEVEL }) : undefined} />
          <TextField label={t('lessonsPer')} type="number" inputMode="numeric" min={1} max={MAX_PER_LEVEL} value={value.lessonsPer} onChange={(e) => onChange({ ...value, lessonsPer: e.target.value })} error={whole(value.lessonsPer) == null ? t('range', { max: MAX_PER_LEVEL }) : undefined} />
          <TextField label={t('activitiesPer')} type="number" inputMode="numeric" min={1} max={MAX_PER_LEVEL} value={value.activitiesPer} onChange={(e) => onChange({ ...value, activitiesPer: e.target.value })} error={whole(value.activitiesPer) == null ? t('range', { max: MAX_PER_LEVEL }) : undefined} />
        </div>
      ) : (
        <div className="mt-3">
          <p className="text-xs text-muted">{t('sizeEachHint')}</p>
          <div className="mt-2 grid grid-cols-[minmax(0,1fr)_5.5rem_5.5rem_auto] items-center gap-x-3 gap-y-2">
            <span aria-hidden="true" />
            <span aria-hidden="true" className="text-xs text-muted">
              {t('colLessons')}
            </span>
            <span aria-hidden="true" className="text-xs text-muted">
              {t('colActivities')}
            </span>
            <span aria-hidden="true" />
            {value.rows.map((row, i) => (
              <div key={row.k} className="contents">
                <span className="text-sm font-medium">{t('moduleN', { n: i + 1 })}</span>
                <input
                  type="number"
                  inputMode="numeric"
                  min={1}
                  max={MAX_PER_LEVEL}
                  className={NUMBER}
                  aria-label={t('lessonsOf', { n: i + 1 })}
                  aria-invalid={whole(row.lessons) == null ? true : undefined}
                  value={row.lessons}
                  onChange={(e) => setRow(row.k, { lessons: e.target.value })}
                />
                <input
                  type="number"
                  inputMode="numeric"
                  min={1}
                  max={MAX_PER_LEVEL}
                  className={NUMBER}
                  aria-label={t('activitiesOf', { n: i + 1 })}
                  aria-invalid={whole(row.activities) == null ? true : undefined}
                  value={row.activities}
                  onChange={(e) => setRow(row.k, { activities: e.target.value })}
                />
                <Button variant="ghost" aria-label={t('removeModule', { n: i + 1 })} disabled={value.rows.length === 1} onClick={() => removeRow(row.k)}>
                  {tEditor('remove')}
                </Button>
              </div>
            ))}
          </div>
          {badRow >= 0 ? <p className="mt-2 text-xs text-negative">{t('rowRange', { n: badRow + 1, max: MAX_PER_LEVEL })}</p> : null}
          <div className="mt-3">
            <Button onClick={addRow} disabled={value.rows.length >= MAX_PER_LEVEL}>
              {t('addModule')}
            </Button>
          </div>
        </div>
      )}

      <p className={`mt-2 text-sm ${tooLarge ? 'font-medium text-negative' : 'text-muted'}`} role={tooLarge ? 'alert' : undefined}>
        {tooLarge
          ? t('tooLarge', { lessons: totals.lessons, activities: totals.activities, maxLessons: MAX_LESSONS, maxActivities })
          : t('total', { modules: sizes?.length ?? 0, lessons: totals.lessons, activities: totals.activities, maxLessons: MAX_LESSONS, maxActivities })}
      </p>
    </fieldset>
  );
}
