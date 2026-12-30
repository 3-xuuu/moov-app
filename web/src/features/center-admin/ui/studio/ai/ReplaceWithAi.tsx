'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { parseContent, type ActivityType, type EContent } from '@/features/activities/editor/model';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { FormDialog } from '@/shared/ui/FormDialog';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useCourseTree } from '../courseTree';
import { cancelAiJob } from './aiCourse';
import { aiTypesFor, markJobSaved, PROJECT_TYPES, useAiJob, useAiStatus, useStartGenerate, type AiType } from './aiGenerate';
import { Spinner } from './aiWait';

/** Khoá không phải chữ hiển thị (mã, loại, đường dẫn). */
const NOT_TEXT = /^(id|key|type|kind|voice|phase|aiTask|rubric|taskType|language)$|Id$|Url$/;

/** Chữ của một câu (đề, lựa chọn, cặp nối...): để AI biết câu cũ mà tránh, và để giáo viên đọc câu mới trước khi thay. */
function textsOf(value: unknown, out: string[] = []): string[] {
  if (typeof value === 'string') {
    if (value.trim()) out.push(value.trim());
  } else if (Array.isArray(value)) {
    value.forEach((item) => textsOf(item, out));
  } else if (value && typeof value === 'object') {
    Object.entries(value).forEach(([key, item]) => {
      if (!NOT_TEXT.test(key)) textsOf(item, out);
    });
  }
  return out;
}

type Props = {
  courseId: string;
  lessonId: string;
  exam: boolean;
  type: ActivityType;
  title: string;
  content: EContent;
  onReplace: (content: EContent, title: string) => void;
};

/** "AI đổi câu": soạn một câu khác cùng dạng (đổi được chủ đề), giáo viên đọc rồi mới thay. Mỗi lần soạn tính một lượt AI như sinh bài. */
export function ReplaceWithAi(props: Props) {
  const t = useTranslations('centerAdmin.aiReplace');
  const tree = useCourseTree(props.courseId);
  const status = useAiStatus();
  const [open, setOpen] = useState(false);
  const offered =
    status.data?.available === true && !PROJECT_TYPES.includes(props.type) && aiTypesFor(props.exam ? 'EXAM' : 'STANDARD', tree.data?.subject).includes(props.type as AiType);
  if (!offered) return null;
  return (
    <>
      <Button className="min-h-11 self-start" onClick={() => setOpen(true)}>
        {t('open')}
      </Button>
      {open ? (
        <ReplaceDialog
          {...props}
          onClose={() => setOpen(false)}
          onReplace={(content, title) => {
            props.onReplace(content, title);
            setOpen(false);
          }}
        />
      ) : null}
    </>
  );
}

function ReplaceDialog({ courseId, lessonId, type, title, content, onReplace, onClose }: Props & { onClose: () => void }) {
  const t = useTranslations('centerAdmin.aiReplace');
  const tJob = useTranslations('centerAdmin.aiGenerate.jobError');
  const [topic, setTopic] = useState('');
  const [jobId, setJobId] = useState<string | null>(null);
  const client = useQueryClient();
  const start = useStartGenerate();
  const job = useAiJob(jobId);
  const state = job.data?.status;
  const running = start.isPending || (jobId !== null && state !== 'DONE' && state !== 'FAILED' && !job.isError);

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
  const draft = job.data?.drafts?.[0];
  const next = draft && draft.type === type ? parseContent(type, draft.content) : null;
  const failure = job.data?.errorCode ?? job.data?.failed?.[0]?.errorCode;

  function compose() {
    if (running) return;
    setJobId(null);
    // Dạng đề thi của câu Viết, Nói tự do: câu mới phải cùng dạng.
    const task = 'aiTask' in content && typeof content.aiTask === 'string' ? content.aiTask : '';
    start.mutate(
      {
        courseId,
        lessonId,
        types: [type as AiType],
        topic: (topic.trim() || title).slice(0, 300),
        // Lời dặn cho AI, không hiện cho ai.
        instructions: `Write a different question from this one, do not repeat it:\n${textsOf(content).join(' | ')}`.slice(0, 2000),
        sourceText: '',
        sourceUrl: '',
        section: '',
        writingTask: type === 'WRITING' ? task : '',
        talkTask: type === 'TALK' ? task : '',
        language: 'auto',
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

  function replace() {
    if (!next || !draft) return;
    if (jobId) void markJobSaved(client, jobId);
    onReplace(next, draft.title);
  }

  return (
    <FormDialog wide title={t('title')} hint={t('hint')} submitLabel={t('use')} cancelLabel={t('cancel')} pending={false} submitDisabled={!next} onSubmit={replace} onCancel={onClose}>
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
      <Button className="min-h-11 self-start" pending={running} onClick={compose}>
        {jobId ? t('again') : t('run')}
      </Button>
      <div className="flex min-w-0 flex-col gap-2" aria-live="polite">
        {running ? (
          <p className="flex items-center gap-2 text-sm text-muted">
            <Spinner /> {t('running')}
          </p>
        ) : null}
        {start.isError ? <ErrorNotice error={start.error} /> : null}
        {job.isError ? <LoadError error={job.error} onRetry={() => job.refetch()} /> : null}
        {(state === 'DONE' || state === 'FAILED') && !next ? <Notice tone="error">{tJob(failure && tJob.has(failure as 'FAILED') ? (failure as 'FAILED') : 'FAILED')}</Notice> : null}
        {next && draft ? (
          <div className="rounded-[var(--radius-control)] border border-border p-3">
            <p className="text-sm font-semibold break-words">{draft.title}</p>
            <ul className="mt-1 flex flex-col gap-1 text-sm break-words whitespace-pre-wrap">
              {textsOf(draft.content).map((line, index) => (
                <li key={index}>{line}</li>
              ))}
            </ul>
          </div>
        ) : null}
      </div>
    </FormDialog>
  );
}
