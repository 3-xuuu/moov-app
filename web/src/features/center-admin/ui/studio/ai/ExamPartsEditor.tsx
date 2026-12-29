'use client';

import { useTranslations } from 'next-intl';
import { AI_WRITABLE_TASKS, aiConvertsToPercent } from '@/features/activities/writing/aiTasks';
import { Button } from '@/shared/ui/Button';
import { TextField } from '@/shared/ui/TextField';
import type { AiType } from './aiGenerate';

/** Trần số phần của một đề (khớp `StudioCourseService.MAX_EXAM_PARTS`). */
export const MAX_EXAM_PARTS = 6;

/** Đề thi AI soạn không có ảnh: chỉ dạng đề không hình (cùng luật với `StudioCourseService.aiCanWrite`). */
const WRITING_TASKS = AI_WRITABLE_TASKS;
/** Dạng điền sẵn: Cambridge, vì IELTS và TOEIC đổi thang điểm của cả đề. */
const PRESET_TASK = WRITING_TASKS.find((item) => aiConvertsToPercent(item.rubric)) ?? WRITING_TASKS[0];

/** Một đề chỉ một thang điểm: không trộn IELTS, TOEIC, Cambridge; đề TOEIC thì mọi phần viết chọn dạng TOEIC (cùng luật với `StudioCourseService.checkOneScale`). */
export function mixedScales(parts: PartDraft[]): boolean {
  const writing = parts.filter((part) => part.types.includes('WRITING'));
  const families = new Set(writing.filter((part) => part.writingTask).map((part) => part.writingTask.split('_')[0]));
  return families.size > 1 || (families.has('TOEIC') && writing.some((part) => !part.writingTask));
}

const PRESETS = [
  { id: 'listening', types: ['LISTENING'], questions: '2' },
  { id: 'reading', types: ['PASSAGE'], questions: '1' },
  { id: 'language', types: ['MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC'], questions: '10' },
  { id: 'writing', types: ['WRITING'], questions: '1' },
  { id: 'speaking', types: ['SPEAKING'], questions: '1' },
] as const;

export type PartDraft = { key: number; name: string; types: AiType[]; questions: string; minutes: string; writingTask: string };

/** Các phần điền sẵn theo loại câu môn của khoá dùng được; phần không còn loại nào thì bỏ. */
export function defaultParts(available: readonly AiType[], nameOf: (id: string) => string): PartDraft[] {
  return PRESETS.map((preset, key) => ({
    key,
    name: nameOf(preset.id),
    types: preset.types.filter((type) => available.includes(type)),
    questions: preset.questions,
    minutes: '',
    writingTask: preset.id === 'writing' ? `${PRESET_TASK.rubric}/${PRESET_TASK.taskType}` : '',
  })).filter((part) => part.types.length > 0);
}

const SELECT =
  'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-60';

export function ExamPartsEditor({ parts, available, disabled, onChange }: { parts: PartDraft[]; available: readonly AiType[]; disabled: boolean; onChange: (parts: PartDraft[]) => void }) {
  const t = useTranslations('centerAdmin.aiExam.parts');
  const tType = useTranslations('centerAdmin.activityType');
  const tTask = useTranslations('centerAdmin.writings.ai');
  const update = (key: number, patch: Partial<PartDraft>) => onChange(parts.map((part) => (part.key === key ? { ...part, ...patch } : part)));

  return (
    <div className="mt-3 flex flex-col gap-3">
      {parts.map((part, index) => (
        <fieldset key={part.key} disabled={disabled} className="rounded-[var(--radius-control)] bg-raised p-3">
          <legend className="sr-only">{t('legend', { n: index + 1 })}</legend>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-[1fr_7rem_7rem]">
            <TextField className="col-span-2 sm:col-span-1" label={t('name', { n: index + 1 })} maxLength={40} value={part.name} onChange={(e) => update(part.key, { name: e.target.value })} />
            <TextField label={t('questions')} type="number" inputMode="numeric" min={1} max={100} value={part.questions} onChange={(e) => update(part.key, { questions: e.target.value })} />
            <TextField label={t('minutes')} type="number" inputMode="numeric" min={1} max={300} value={part.minutes} onChange={(e) => update(part.key, { minutes: e.target.value })} />
          </div>
          <div className="mt-2 flex flex-wrap gap-2">
            {available.map((type) => (
              <label key={type} className="inline-flex min-h-11 items-center gap-2 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm">
                <input
                  type="checkbox"
                  checked={part.types.includes(type)}
                  onChange={() => update(part.key, { types: part.types.includes(type) ? part.types.filter((other) => other !== type) : [...part.types, type] })}
                />
                {tType.has(type) ? tType(type) : type}
              </label>
            ))}
          </div>
          {part.types.includes('WRITING') ? (
            <div className="mt-2">
              <label htmlFor={`exam-task-${part.key}`} className="block text-sm font-medium">
                {t('task')}
              </label>
              <select id={`exam-task-${part.key}`} className={`${SELECT} mt-1`} value={part.writingTask} onChange={(e) => update(part.key, { writingTask: e.target.value })}>
                <option value="">{t('taskManual')}</option>
                {WRITING_TASKS.map((item) => (
                  <option key={`${item.rubric}/${item.taskType}`} value={`${item.rubric}/${item.taskType}`}>
                    {tTask(`rubric.${item.rubric}`)} · {tTask(`taskType.${item.taskType}`)}
                  </option>
                ))}
              </select>
              <p className="mt-1.5 text-xs text-muted">{part.writingTask ? t('writingAi') : t('writingManual')}</p>
              {part.writingTask && !aiConvertsToPercent(part.writingTask.split('/')[0]) ? <p className="mt-1 text-xs text-muted">{t('scaleNote')}</p> : null}
            </div>
          ) : null}
          {part.types.includes('SPEAKING') ? <p className="mt-2 text-xs text-muted">{t('speakingHint')}</p> : null}
          {part.types.includes('LISTENING') ? <p className="mt-2 text-xs text-muted">{t('listeningHint')}</p> : null}
          {parts.length > 1 ? (
            <Button variant="ghost" className="mt-2" disabled={disabled} onClick={() => onChange(parts.filter((other) => other.key !== part.key))}>
              {t('remove', { n: index + 1 })}
            </Button>
          ) : null}
        </fieldset>
      ))}
      {parts.length < MAX_EXAM_PARTS ? (
        <Button
          variant="ghost"
          className="self-start"
          disabled={disabled}
          onClick={() => onChange([...parts, { key: Math.max(-1, ...parts.map((part) => part.key)) + 1, name: '', types: [], questions: '5', minutes: '', writingTask: '' }])}
        >
          {t('add')}
        </Button>
      ) : null}
      <p className="text-xs text-muted">{t('minutesHint')}</p>
    </div>
  );
}
