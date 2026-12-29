'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState } from 'react';
import { parseContent, type EBlock, type EContent } from '@/features/activities/editor/model';
import { AI_WRITING_TASKS, aiTaskIndex } from '@/features/activities/writing/aiTasks';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { FormDialog } from '@/shared/ui/FormDialog';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useCourseTree } from '../courseTree';
import { cancelAiJob } from './aiCourse';
import { aiTypesFor, markJobSaved, useAiJob, useAiStatus, useStartGenerate, type AiDraft } from './aiGenerate';
import { Spinner } from './aiWait';

/** Chữ giữ chỗ của đề tạo từ mẫu (api `PracticeTemplates.PLACEHOLDER`): câu còn chữ này là câu còn trống. */
const PLACEHOLDER = '[Chưa soạn';
const DIFFICULTIES = ['EASY', 'MEDIUM', 'HARD'] as const;
type Writing = Extract<EContent, { type: 'WRITING' }>;

const unwritten = (block: EBlock) => block.type === 'TEXT' && block.markdown.includes(PLACEHOLDER);
const textOf = (content: Writing) => content.prompt.flatMap((block) => (block.type === 'TEXT' ? [block.markdown] : [])).join('\n\n');

type Props = { courseId: string; lessonId: string; content: Writing; onInsert: (content: Writing) => void };

/**
 * "AI soạn giúp" (mockup 82-08) cho một câu viết còn trống của đề mẫu mà dạng đề không cần hình (email, thư, bài luận). AI sinh đúng dạng đề đang chọn (`writingTask`), giáo viên đọc rồi mới chèn;
 * câu dẫn có số chữ tối thiểu của mẫu được giữ nguyên. Có ở cả đề thi (IELTS, TOEIC) lẫn bài học thường (đề Viết Cambridge).
 */
export function WritingCompose({ courseId, lessonId, content, onInsert }: Props) {
  const t = useTranslations('centerAdmin.practice.compose');
  const tree = useCourseTree(courseId);
  const status = useAiStatus();
  const [open, setOpen] = useState(false);
  const [rubric = '', taskType = ''] = content.aiTask.split('/');
  const task = AI_WRITING_TASKS[aiTaskIndex(rubric, taskType)];
  const offered = status.data?.available === true && aiTypesFor(undefined, tree.data?.subject).includes('WRITING');
  if (!offered || !task || task.picture || !content.prompt.some(unwritten)) return null;
  return (
    <>
      <Button className="min-h-11 self-start" onClick={() => setOpen(true)}>
        {t('open')}
      </Button>
      {open ? (
        <ComposeDialog
          courseId={courseId}
          lessonId={lessonId}
          content={content}
          maxItems={status.data?.maxItems ?? 1}
          onClose={() => setOpen(false)}
          onInsert={(next) => {
            onInsert(next);
            setOpen(false);
          }}
        />
      ) : null}
    </>
  );
}

function ComposeDialog({ courseId, lessonId, content, maxItems, onInsert, onClose }: Props & { maxItems: number; onClose: () => void }) {
  const t = useTranslations('centerAdmin.practice.compose');
  const tAi = useTranslations('centerAdmin.writings.ai');
  const tJob = useTranslations('centerAdmin.aiGenerate.jobError');
  const id = useId();
  const [topic, setTopic] = useState('');
  const [difficulty, setDifficulty] = useState<(typeof DIFFICULTIES)[number]>('MEDIUM');
  const [jobId, setJobId] = useState<string | null>(null);
  const [picked, setPicked] = useState(0);
  const client = useQueryClient();
  const start = useStartGenerate();
  const job = useAiJob(jobId);
  const state = job.data?.status;
  const running = start.isPending || (jobId !== null && state !== 'DONE' && state !== 'FAILED' && !job.isError);
  const [rubric, taskType] = content.aiTask.split('/') as ['IELTS_GENERAL', 'IELTS_TASK_1'];

  // Đóng hộp khi job còn chạy thì dừng nó: trung tâm chỉ chạy được một job AI một lúc.
  const live = useRef<{ jobId: string | null; running: boolean; closed: boolean }>({ jobId: null, running: false, closed: false });
  useEffect(() => {
    live.current.jobId = jobId;
    live.current.running = running;
  });
  useEffect(() => {
    const current = live.current;
    current.closed = false;
    return () => {
      current.closed = true;
      if (current.jobId && current.running) cancelAiJob(current.jobId);
    };
  }, []);

  // Bản nháp đọc bằng đúng bộ đọc của trình soạn: hình dạng lạ thì bỏ.
  const drafts = (job.data?.drafts ?? []).flatMap((draft: AiDraft) => {
    const parsed = draft.type === 'WRITING' ? parseContent('WRITING', draft.content) : null;
    return parsed && parsed.type === 'WRITING' ? [parsed] : [];
  });
  const chosen = drafts[picked] ?? drafts[0];
  const failure = job.data?.errorCode ?? job.data?.failed?.[0]?.errorCode;

  function compose() {
    if (!topic.trim() || running) return;
    setPicked(0);
    setJobId(null);
    start.mutate(
      {
        courseId,
        lessonId,
        types: Array.from({ length: Math.max(1, Math.min(3, maxItems)) }, () => 'WRITING' as const),
        topic,
        // Lời dặn cho AI, không hiện cho ai: độ khó, và đừng nhắc số chữ vì câu dẫn của đề đã ghi.
        instructions: `Difficulty: ${difficulty.toLowerCase()}. Write only the task itself and do not state a word limit: the paper already states it. Make each task different.`,
        sourceText: '',
        sourceUrl: '',
        section: '',
        writingTask: content.aiTask,
        language: 'en',
        file: null,
      },
      {
        onSuccess: (created) => {
          if (live.current.closed) cancelAiJob(created.id);
          else setJobId(created.id);
        },
      },
    );
  }

  function insert() {
    if (!chosen) return;
    if (jobId) void markJobSaved(client, jobId);
    const lead = content.prompt.filter((block) => !unwritten(block));
    onInsert({ ...content, prompt: [...lead, ...chosen.prompt], aiPoints: chosen.aiPoints });
  }

  return (
    <FormDialog
      wide
      title={t('title', { task: `${tAi(`rubric.${rubric}`)}, ${tAi(`taskType.${taskType}`)}` })}
      hint={t('draftOnly')}
      submitLabel={t('insert')}
      cancelLabel={t('cancel')}
      pending={false}
      submitDisabled={!chosen}
      onSubmit={insert}
      onCancel={onClose}
    >
      <p className="rounded-[var(--radius-control)] bg-accent-soft px-3 py-2 text-[13px] text-accent-ink">{t('noPicture')}</p>
      <div className="grid items-start gap-5 md:grid-cols-[15rem_minmax(0,1fr)]">
        <div className="flex min-w-0 flex-col gap-4">
          <TextField
            label={t('topic')}
            value={topic}
            maxLength={300}
            autoFocus
            onChange={(event) => setTopic(event.target.value)}
            onKeyDown={(event) => {
              if (event.key !== 'Enter') return;
              event.preventDefault();
              compose();
            }}
          />
          <fieldset>
            <legend className="mb-1.5 text-sm font-medium">{t('difficulty')}</legend>
            <div className="grid grid-cols-3 gap-0.5 rounded-[var(--radius-control)] border border-control p-0.5">
              {DIFFICULTIES.map((value) => (
                <label key={value}>
                  <input type="radio" name={`${id}-difficulty`} className="peer sr-only" checked={difficulty === value} onChange={() => setDifficulty(value)} />
                  <span className="flex min-h-11 cursor-pointer items-center justify-center rounded-[6px] text-sm font-semibold peer-checked:bg-primary peer-checked:text-white peer-focus-visible:outline-2 peer-focus-visible:outline-accent">{t(`level.${value}`)}</span>
                </label>
              ))}
            </div>
          </fieldset>
          <Button className="min-h-11" pending={running} disabled={!topic.trim()} onClick={compose}>
            {jobId ? t('again') : t('run')}
          </Button>
        </div>
        <div className="flex min-w-0 flex-col gap-2" aria-live="polite">
          {running ? (
            <p className="flex items-center gap-2 text-sm text-muted">
              <Spinner /> {t('running')}
            </p>
          ) : null}
          {start.isError ? <ErrorNotice error={start.error} /> : null}
          {job.isError ? <LoadError error={job.error} onRetry={() => job.refetch()} /> : null}
          {(state === 'DONE' || state === 'FAILED') && drafts.length === 0 ? <Notice tone="error">{tJob(failure && tJob.has(failure as 'FAILED') ? (failure as 'FAILED') : 'FAILED')}</Notice> : null}
          {drafts.length === 0 && !running && !jobId ? <p className="rounded-[var(--radius-control)] border border-dashed border-control px-3 py-4 text-sm text-muted">{t('empty')}</p> : null}
          {drafts.map((draft, index) => (
            <label key={index} className="flex cursor-pointer gap-3 rounded-[var(--radius-control)] border border-border p-3 has-checked:border-primary has-checked:bg-accent-soft/60">
              <input type="radio" name={`${id}-draft`} className="mt-1 size-4 flex-none" checked={draft === chosen} onChange={() => setPicked(index)} />
              <span className="min-w-0">
                <span className="block text-[13px] font-semibold">{t('draft', { n: index + 1 })}</span>
                <span lang="en" className="block text-sm whitespace-pre-wrap">
                  {textOf(draft)}
                </span>
              </span>
            </label>
          ))}
        </div>
      </div>
    </FormDialog>
  );
}
