'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { Switch } from '@/shared/ui/Switch';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Topic = components['schemas']['TopicAdmin'];

export const TOPICS_KEY = ['moov-admin', 'arena', 'topics'] as const;
export const useArenaTopics = () => useQuery({ queryKey: TOPICS_KEY, queryFn: () => api.get<Topic[]>('/api/moov-admin/arena/topics'), staleTime: 0 });

/**
 * Chủ đề Đấu trường. Chủ đề BANK do Moov soạn câu; chủ đề GENERATED (Toán nhanh) do server sinh câu nên không có câu hỏi để soạn. Không xoá chủ đề (trận
 * cũ trỏ vào nó): chỉ ẩn. Sảnh của em chỉ hiện chủ đề đang bật và, với chủ đề BANK, đủ số câu một trận.
 */
export function TopicsPanel({ onQuestions }: { onQuestions: (topicId: string) => void }) {
  const t = useTranslations('moovAdmin.arena.topics');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const topics = useArenaTopics();
  const [dialog, setDialog] = useState<{ kind: 'create' } | { kind: 'edit'; topic: Topic } | null>(null);

  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="max-w-[640px] text-sm text-muted">{t('help')}</p>
        <Button variant="primary" onClick={() => setDialog({ kind: 'create' })}>
          {t('add')}
        </Button>
      </div>
      <div className="mt-4">
        {topics.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : topics.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(topics.error)}</Notice>
            <Button onClick={() => topics.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (
          <ul aria-label={t('list')} className="grid gap-3 lg:grid-cols-2">
            {topics.data.map((topic) => (
              <TopicCard key={topic.id} topic={topic} onEdit={() => setDialog({ kind: 'edit', topic })} onQuestions={() => topic.id && onQuestions(topic.id)} />
            ))}
          </ul>
        )}
      </div>
      {dialog?.kind === 'create' ? <TopicDialog topic={null} onClose={() => setDialog(null)} /> : null}
      {dialog?.kind === 'edit' ? <TopicDialog topic={dialog.topic} onClose={() => setDialog(null)} /> : null}
    </>
  );
}

function TopicCard({ topic, onEdit, onQuestions }: { topic: Topic; onEdit: () => void; onQuestions: () => void }) {
  const t = useTranslations('moovAdmin.arena.topics');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const bank = topic.kind === 'BANK';
  const toggle = useMutation({
    mutationFn: (enabled: boolean) => api.patch<Topic>(`/api/moov-admin/arena/topics/${topic.id}`, { enabled }),
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: TOPICS_KEY });
    },
  });
  return (
    <li className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <h2 className="text-base font-semibold">{topic.name}</h2>
          <p className="num mt-0.5 text-[13px] text-muted">
            {topic.key} · {t(bank ? 'bank' : 'generated')}
          </p>
        </div>
        <StatusPill tone={topic.enabled ? 'positive' : 'neutral'}>{topic.enabled ? t('visible') : t('hidden')}</StatusPill>
      </div>
      {bank ? (
        <p className="num text-sm text-muted">{t('counts', { enabled: topic.enabledQuestions ?? 0, total: topic.questions ?? 0 })}</p>
      ) : (
        <p className="text-sm text-muted">{t('generatedText')}</p>
      )}
      <Switch label={t('showLabel')} hint={t('showHint')} checked={topic.enabled ?? false} disabled={toggle.isPending} onChange={(next) => toggle.mutate(next)} />
      {toggle.isError ? <Notice tone="error">{errorText(toggle.error)}</Notice> : null}
      <div className="flex flex-wrap gap-2">
        <Button onClick={onEdit}>{t('edit', { name: topic.name ?? '' })}</Button>
        {bank ? <Button onClick={onQuestions}>{t('questions', { name: topic.name ?? '' })}</Button> : null}
      </div>
    </li>
  );
}

function TopicDialog({ topic, onClose }: { topic: Topic | null; onClose: () => void }) {
  const t = useTranslations('moovAdmin.arena.topics.dialog');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const creating = topic === null;
  const save = useMutation({
    mutationFn: (form: FormData) => {
      const name = String(form.get('name') ?? '').trim();
      return creating
        ? api.post<Topic>('/api/moov-admin/arena/topics', { key: String(form.get('key') ?? '').trim(), name })
        : api.patch<Topic>(`/api/moov-admin/arena/topics/${topic.id}`, { name, sortOrder: Number(form.get('sortOrder') ?? 0) });
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: TOPICS_KEY });
      onClose();
    },
  });
  return (
    <FormDialog
      title={creating ? t('createTitle') : t('editTitle', { name: topic.name ?? '' })}
      description={creating ? t('createDescription') : undefined}
      submitLabel={creating ? t('create') : t('save')}
      cancelLabel={t('cancel')}
      pending={save.isPending}
      error={save.isError ? errorText(save.error) : null}
      onSubmit={(form) => save.mutate(form)}
      onCancel={onClose}
    >
      {creating ? <TextField label={t('key')} hint={t('keyHint')} name="key" required pattern="[a-z0-9\-]{1,30}" maxLength={30} autoFocus autoComplete="off" /> : null}
      <TextField label={t('name')} name="name" required maxLength={60} defaultValue={topic?.name ?? ''} autoFocus={!creating} autoComplete="off" />
      {!creating ? <TextField label={t('sortOrder')} hint={t('sortOrderHint')} name="sortOrder" type="number" inputMode="numeric" min={0} max={10000} step={1} required defaultValue={topic?.sortOrder ?? 0} className="max-w-40" /> : null}
    </FormDialog>
  );
}
