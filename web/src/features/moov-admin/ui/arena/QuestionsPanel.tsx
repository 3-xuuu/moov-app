'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useDeferredValue, useId, useState, type ChangeEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { TOPICS_KEY, useArenaTopics } from './TopicsPanel';

type Question = components['schemas']['QuestionAdmin'];
type QuestionPage = components['schemas']['PageResponseQuestionAdmin'];
type ImportResult = components['schemas']['QuestionImportResult'];

const PAGE_SIZE = 20;
const QUESTIONS_KEY = ['moov-admin', 'arena', 'questions'] as const;
/** Khớp `ArenaAdminService.MAX_CSV_CHARS`: api từ chối file lớn hơn, nên báo ngay ở trình duyệt. */
const MAX_CSV_CHARS = 200_000;
/** Số dòng lỗi hiện ra một lần (file lỗi hàng trăm dòng thì sửa từng đợt). */
const SHOWN_ERRORS = 30;

/** Bộ câu hỏi của một chủ đề BANK: tìm, thêm, sửa, tắt, xoá, nhập CSV. Moov admin thấy đáp án đúng (api chỉ trả đáp án ở khu này). */
export function QuestionsPanel({ topicId, onTopic }: { topicId: string | null; onTopic: (id: string | null) => void }) {
  const t = useTranslations('moovAdmin.arena.questions');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const topics = useArenaTopics();
  const banks = (topics.data ?? []).filter((topic) => topic.kind === 'BANK');
  const selected = banks.find((topic) => topic.id === topicId) ?? banks[0];
  const selectId = useId();
  const [search, setSearch] = useState('');
  const query = useDeferredValue(search.trim());
  const [page, setPage] = useState(0);
  const [dialog, setDialog] = useState<{ kind: 'create' } | { kind: 'import' } | { kind: 'edit'; question: Question } | { kind: 'delete'; question: Question } | null>(null);
  const id = selected?.id;
  const questions = useQuery({
    queryKey: [...QUESTIONS_KEY, id, query, page],
    queryFn: () => api.get<QuestionPage>(`/api/moov-admin/arena/topics/${id}/questions`, { q: query || undefined, page, size: PAGE_SIZE }),
    enabled: !!id,
    staleTime: 0,
    placeholderData: (previous) => previous,
  });

  if (topics.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (topics.isError) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(topics.error)}</Notice>
        <Button onClick={() => topics.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  if (!selected) return <Notice tone="info">{t('noBank')}</Notice>;

  const total = questions.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  return (
    <>
      <div className="flex flex-wrap items-end gap-3">
        <div>
          <label htmlFor={selectId} className="mb-2 block text-sm font-medium">
            {t('topic')}
          </label>
          <select
            id={selectId}
            value={selected.id}
            onChange={(event) => {
              onTopic(event.target.value);
              setPage(0);
            }}
            className="h-10 min-w-56 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent"
          >
            {banks.map((topic) => (
              <option key={topic.id} value={topic.id}>
                {topic.name}
              </option>
            ))}
          </select>
        </div>
        <TextField
          label={t('search')}
          name="search"
          type="search"
          value={search}
          onChange={(event) => {
            setSearch(event.target.value);
            setPage(0);
          }}
          className="min-w-56 flex-1"
          autoComplete="off"
        />
        <Button onClick={() => setDialog({ kind: 'import' })}>{t('import')}</Button>
        <Button variant="primary" onClick={() => setDialog({ kind: 'create' })}>
          {t('add')}
        </Button>
      </div>
      <p className="num mt-3 text-sm text-muted">{t('counts', { enabled: selected.enabledQuestions ?? 0, total: selected.questions ?? 0 })}</p>

      <div className="mt-3">
        {questions.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : questions.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(questions.error)}</Notice>
            <Button onClick={() => questions.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (questions.data.items ?? []).length === 0 ? (
          <Notice tone="info">{query ? t('noMatch') : t('empty')}</Notice>
        ) : (
          <ul aria-label={t('list')} className="flex flex-col gap-3">
            {(questions.data.items ?? []).map((question) => (
              <li key={question.id} className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <p className="min-w-0 flex-1 text-[15px] font-medium">{question.prompt}</p>
                  {question.enabled ? null : <StatusPill tone="neutral">{t('disabled')}</StatusPill>}
                </div>
                {question.kind && question.kind !== 'CHOICE' ? <StatusPill tone="neutral">{t(`kind.${question.kind as 'ORDER' | 'MATCH' | 'FILL'}`)}</StatusPill> : null}
                <ol className="mt-2 grid gap-1 sm:grid-cols-2">
                  {(question.options ?? []).map((option, index) => {
                    // Trắc nghiệm: một đáp án đúng. ORDER, MATCH: mọi mục đều là đáp án (theo thứ tự soạn). FILL: các từ đầu là đáp án (số chỗ trống = slots), còn lại là từ gây nhiễu.
                    const choice = !question.kind || question.kind === 'CHOICE';
                    const right = choice ? index === question.correctIndex : question.kind === 'FILL' ? index < (question.slots ?? 0) : true;
                    const lead = question.kind === 'MATCH' ? (question.lefts?.[index] ?? '') : choice ? 'ABCD'[index] : String(index + 1);
                    return (
                      <li key={`${index}-${option}`} className={`flex items-center gap-2 rounded-md px-2 py-1 text-sm ${right ? 'bg-pill-positive-bg font-medium text-pill-positive-ink' : 'text-muted'}`}>
                        <span aria-hidden="true" className="num font-semibold">
                          {lead}
                          {question.kind === 'MATCH' ? ' →' : ''}
                        </span>
                        <span>{option}</span>
                        {right && choice ? <span className="sr-only">{t('correct')}</span> : null}
                      </li>
                    );
                  })}
                </ol>
                <div className="mt-3 flex gap-2">
                  <Button onClick={() => setDialog({ kind: 'edit', question })}>{t('edit')}</Button>
                  <Button variant="danger" onClick={() => setDialog({ kind: 'delete', question })}>
                    {t('delete')}
                  </Button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </div>

      {total > PAGE_SIZE ? (
        <nav aria-label={t('pages')} className="mt-4 flex items-center justify-between gap-3">
          <Button disabled={page === 0} onClick={() => setPage((p) => Math.max(0, p - 1))}>
            {t('previous')}
          </Button>
          <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
          <Button disabled={page + 1 >= pages} onClick={() => setPage((p) => p + 1)}>
            {t('next')}
          </Button>
        </nav>
      ) : null}

      {dialog?.kind === 'create' ? <QuestionDialog topicId={selected.id ?? ''} question={null} onClose={() => setDialog(null)} resetPage={() => setPage(0)} /> : null}
      {dialog?.kind === 'edit' ? <QuestionDialog topicId={selected.id ?? ''} question={dialog.question} onClose={() => setDialog(null)} resetPage={() => undefined} /> : null}
      {dialog?.kind === 'delete' ? <DeleteQuestionDialog question={dialog.question} onClose={() => setDialog(null)} resetPage={() => setPage(0)} /> : null}
      {dialog?.kind === 'import' ? <ImportDialog topicId={selected.id ?? ''} onClose={() => setDialog(null)} resetPage={() => setPage(0)} /> : null}
    </>
  );
}

function useRefreshQuestions(resetPage: () => void) {
  const queryClient = useQueryClient();
  return () => {
    // Câu mới hiện đầu danh sách; xoá câu cuối của trang cuối thì trang đó không còn: về trang đầu cho khỏi thấy danh sách rỗng mà không có nút quay lại.
    resetPage();
    void queryClient.invalidateQueries({ queryKey: QUESTIONS_KEY });
    void queryClient.invalidateQueries({ queryKey: TOPICS_KEY });
  };
}

function QuestionDialog({ topicId, question, onClose, resetPage }: { topicId: string; question: Question | null; onClose: () => void; resetPage: () => void }) {
  const t = useTranslations('moovAdmin.arena.questions.dialog');
  const errorText = useErrorMessage();
  const refresh = useRefreshQuestions(resetPage);
  const creating = question === null;
  const radioName = useId();
  const [pickedCorrect, setPickedCorrect] = useState<number | null>(null);
  const [missingCorrect, setMissingCorrect] = useState(false);
  const [kind, setKind] = useState<QuestionKind>((question?.kind as QuestionKind | undefined) ?? 'CHOICE');
  const save = useMutation({
    mutationFn: (body: { kind: QuestionKind; prompt: string; options: string[]; correctIndex: number; lefts?: string[]; slots?: number; enabled: boolean }) =>
      creating
        ? api.post<Question>(`/api/moov-admin/arena/topics/${topicId}/questions`, { kind: body.kind, prompt: body.prompt, options: body.options, correctIndex: body.correctIndex, lefts: body.lefts, slots: body.slots })
        : api.put<Question>(`/api/moov-admin/arena/questions/${question.id}`, body),
    onSuccess: () => {
      refresh();
      onClose();
    },
  });
  const correct = pickedCorrect ?? question?.correctIndex ?? null;

  function submit(form: FormData) {
    const prompt = String(form.get('prompt') ?? '').trim();
    const enabled = creating ? true : form.get('enabled') === 'on';
    if (kind !== 'CHOICE') {
      setMissingCorrect(false);
      const lines = (name: string) =>
        String(form.get(name) ?? '')
          .split('\n')
          .map((line) => line.trim())
          .filter(Boolean);
      if (kind === 'ORDER') {
        save.mutate({ kind, prompt, options: lines('items'), correctIndex: 0, enabled });
      } else if (kind === 'MATCH') {
        // Mỗi dòng "vế trái | vế phải".
        const pairs = lines('pairs').map((line) => line.split('|').map((part) => part.trim()));
        save.mutate({ kind, prompt, options: pairs.map((pair) => pair[1] ?? ''), lefts: pairs.map((pair) => pair[0] ?? ''), correctIndex: 0, enabled });
      } else {
        const answers = lines('answers');
        save.mutate({ kind, prompt, options: [...answers, ...lines('decoys')], slots: answers.length, correctIndex: 0, enabled });
      }
      return;
    }
    if (correct === null) {
      setMissingCorrect(true);
      return;
    }
    setMissingCorrect(false);
    save.mutate({
      kind,
      prompt,
      options: [0, 1, 2, 3].map((index) => String(form.get(`option${index}`) ?? '').trim()),
      correctIndex: correct,
      enabled,
    });
  }

  return (
    <FormDialog
      title={creating ? t('createTitle') : t('editTitle')}
      submitLabel={creating ? t('create') : t('save')}
      cancelLabel={t('cancel')}
      pending={save.isPending}
      error={missingCorrect ? t('pickCorrect') : save.isError ? errorText(save.error) : null}
      onSubmit={submit}
      onCancel={onClose}
    >
      <div>
        <label htmlFor={`${radioName}-kind`} className="mb-2 block text-sm font-medium">
          {t('kind')}
        </label>
        <select
          id={`${radioName}-kind`}
          value={kind}
          onChange={(event) => setKind(event.target.value as QuestionKind)}
          className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
        >
          {KINDS.map((item) => (
            <option key={item} value={item}>
              {t(`kinds.${item}`)}
            </option>
          ))}
        </select>
        {kind !== 'CHOICE' ? <p className="mt-1.5 text-xs text-muted">{t(`kindHint.${kind}`)}</p> : null}
      </div>
      <TextField label={t('prompt')} name="prompt" required maxLength={300} defaultValue={question?.prompt ?? ''} autoFocus autoComplete="off" />
      {kind === 'ORDER' ? <LinesField name="items" label={t('items')} hint={t('itemsHint')} defaultValue={question?.kind === 'ORDER' ? (question.options ?? []).join('\n') : ''} /> : null}
      {kind === 'MATCH' ? (
        <LinesField
          name="pairs"
          label={t('pairs')}
          hint={t('pairsHint')}
          defaultValue={question?.kind === 'MATCH' ? (question.options ?? []).map((right, index) => `${question.lefts?.[index] ?? ''} | ${right}`).join('\n') : ''}
        />
      ) : null}
      {kind === 'FILL' ? (
        <>
          <LinesField name="answers" label={t('answers')} hint={t('answersHint')} defaultValue={question?.kind === 'FILL' ? (question.options ?? []).slice(0, question.slots ?? 0).join('\n') : ''} />
          <LinesField name="decoys" label={t('decoys')} hint={t('decoysHint')} required={false} defaultValue={question?.kind === 'FILL' ? (question.options ?? []).slice(question.slots ?? 0).join('\n') : ''} />
        </>
      ) : null}
      {kind === 'CHOICE' ? (
      <fieldset className="flex flex-col gap-3">
        <legend className="mb-1 text-sm font-medium">{t('options')}</legend>
        <p className="-mt-1 text-xs text-muted">{t('optionsHint')}</p>
        {[0, 1, 2, 3].map((index) => (
          <div key={index} className="flex items-end gap-3">
            <TextField label={t('option', { letter: 'ABCD'[index] })} name={`option${index}`} required maxLength={100} defaultValue={question?.options?.[index] ?? ''} className="flex-1" autoComplete="off" />
            <label className="flex h-10 items-center gap-2 text-sm">
              <input type="radio" name={radioName} checked={correct === index} onChange={() => setPickedCorrect(index)} className="size-4 accent-[var(--color-accent)]" />
              {t('isCorrect', { letter: 'ABCD'[index] })}
            </label>
          </div>
        ))}
      </fieldset>
      ) : null}
      {!creating ? (
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" name="enabled" defaultChecked={question.enabled ?? true} className="size-4 accent-[var(--color-accent)]" />
          {t('enabled')}
        </label>
      ) : null}
    </FormDialog>
  );
}

type QuestionKind = 'CHOICE' | 'ORDER' | 'MATCH' | 'FILL';
const KINDS: QuestionKind[] = ['CHOICE', 'ORDER', 'MATCH', 'FILL'];

/** Ô nhiều dòng: mỗi dòng một mục (xem gợi ý của từng loại câu). */
function LinesField({ name, label, hint, defaultValue, required = true }: { name: string; label: string; hint: string; defaultValue: string; required?: boolean }) {
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {label}
      </label>
      <textarea
        id={id}
        name={name}
        required={required}
        rows={5}
        defaultValue={defaultValue}
        aria-describedby={`${id}-hint`}
        className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track"
      />
      <p id={`${id}-hint`} className="mt-1.5 text-xs text-muted">
        {hint}
      </p>
    </div>
  );
}

function DeleteQuestionDialog({ question, onClose, resetPage }: { question: Question; onClose: () => void; resetPage: () => void }) {
  const t = useTranslations('moovAdmin.arena.questions.deleteDialog');
  const errorText = useErrorMessage();
  const refresh = useRefreshQuestions(resetPage);
  const remove = useMutation({
    mutationFn: () => api.del<void>(`/api/moov-admin/arena/questions/${question.id}`),
    onSuccess: () => {
      refresh();
      onClose();
    },
  });
  return (
    <ConfirmDialog title={t('title')} confirmLabel={t('confirm')} cancelLabel={t('cancel')} pending={remove.isPending} error={remove.isError ? errorText(remove.error) : null} onConfirm={() => remove.mutate()} onCancel={onClose}>
      <p className="font-medium">{question.prompt}</p>
      <p>{t('text')}</p>
    </ConfirmDialog>
  );
}

function ImportDialog({ topicId, onClose, resetPage }: { topicId: string; onClose: () => void; resetPage: () => void }) {
  const t = useTranslations('moovAdmin.arena.questions.importDialog');
  const errorText = useErrorMessage();
  const refresh = useRefreshQuestions(resetPage);
  const fileId = useId();
  const [csv, setCsv] = useState('');
  const [tooLarge, setTooLarge] = useState(false);
  const [result, setResult] = useState<ImportResult | null>(null);
  const run = useMutation({
    mutationFn: () => api.post<ImportResult>(`/api/moov-admin/arena/topics/${topicId}/questions/import`, { csv }),
    onSuccess: (data) => {
      setResult(data);
      if ((data.imported ?? 0) > 0) refresh();
    },
  });

  async function choose(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    const text = await file.text();
    setTooLarge(text.length > MAX_CSV_CHARS);
    setCsv(text.length > MAX_CSV_CHARS ? '' : text);
    setResult(null);
  }

  const done = result !== null && (result.imported ?? 0) > 0;
  const errors = result?.errors ?? [];
  return (
    <FormDialog
      title={t('title')}
      description={t('description')}
      hint={t('template')}
      submitLabel={done ? t('close') : t('submit')}
      cancelLabel={done ? t('close') : t('cancel')}
      pending={run.isPending}
      error={run.isError ? errorText(run.error) : null}
      onSubmit={() => (done ? onClose() : run.mutate())}
      onCancel={onClose}
    >
      {done ? (
        <Notice tone="success">{t('imported', { count: result.imported ?? 0 })}</Notice>
      ) : (
        <>
          <div>
            <label htmlFor={fileId} className="mb-2 block text-sm font-medium">
              {t('file')}
            </label>
            <input id={fileId} type="file" accept=".csv,text/csv,text/plain" onChange={(event) => void choose(event)} className="block w-full text-sm" />
            {tooLarge ? <p role="alert" className="mt-1.5 text-xs text-negative">{t('tooLarge')}</p> : null}
          </div>
          <div>
            <label htmlFor={`${fileId}-csv`} className="mb-2 block text-sm font-medium">
              {t('paste')}
            </label>
            <textarea
              id={`${fileId}-csv`}
              value={csv}
              onChange={(event) => {
                setCsv(event.target.value);
                setResult(null);
              }}
              rows={8}
              maxLength={MAX_CSV_CHARS}
              spellCheck={false}
              className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 font-mono text-sm outline-none focus:border-accent"
            />
          </div>
          {errors.length > 0 ? (
            <div role="alert" className="rounded-[var(--radius-card)] bg-pill-negative-bg px-4 py-3 text-sm text-pill-negative-ink">
              <p className="font-medium">{t('errorsTitle', { count: errors.length })}</p>
              <ul className="mt-1 list-disc pl-5">
                {errors.slice(0, SHOWN_ERRORS).map((error) => (
                  <li key={`${error.line}-${error.reason}`}>{t('errorLine', { line: error.line ?? 0, reason: t(`reason.${error.reason ?? 'COLUMNS'}`) })}</li>
                ))}
              </ul>
              {errors.length > SHOWN_ERRORS ? <p className="mt-1">{t('moreErrors', { count: errors.length - SHOWN_ERRORS })}</p> : null}
            </div>
          ) : null}
        </>
      )}
    </FormDialog>
  );
}
