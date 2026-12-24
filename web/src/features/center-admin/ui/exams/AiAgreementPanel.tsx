'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { AI_WRITING_TASKS, aiTaskIndex } from '@/features/activities/writing/aiTasks';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/** Điểm AI lệch điểm giáo viên bao nhiêu, theo dạng đề: số đo để quyết định có tin được AI hay chưa. Api chỉ tính bài giáo viên chấm trước khi xem điểm AI. */
export function AiAgreementPanel() {
  const t = useTranslations('centerAdmin.writings.ai');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [open, setOpen] = useState(false);
  const data = useQuery({
    queryKey: ['admin', 'exam-writing-draft', 'agreement'],
    queryFn: () => api.get<components['schemas']['WritingAgreement']>('/api/admin/ai/exam-writings/agreement'),
    enabled: open,
    staleTime: 0,
  });

  if (!open) {
    return (
      <div className="mt-4">
        <Button onClick={() => setOpen(true)}>{t('agreement.open')}</Button>
      </div>
    );
  }
  const tasks = data.data?.tasks ?? [];
  return (
    <section aria-label={t('agreement.title')} className="mt-4 rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 className="text-base font-semibold">{t('agreement.title')}</h2>
      <p className="mt-0.5 max-w-[720px] text-[13px] text-muted">{t('agreement.hint')}</p>
      {data.isPending ? <p className="mt-3 text-sm text-muted">{tCommon('loading')}</p> : null}
      {data.isError ? <div className="mt-3"><Notice tone="error">{errorText(data.error)}</Notice></div> : null}
      {data.isSuccess && tasks.length === 0 ? <div className="mt-3"><Notice tone="info">{t('agreement.empty')}</Notice></div> : null}
      {tasks.length > 0 ? (
        <div className="mt-3 overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="text-xs text-muted">
              <tr>
                <th className="py-1 pr-3 font-medium">{t('task')}</th>
                <th className="py-1 pr-3 text-right font-medium">{t('agreement.pairs')}</th>
                <th className="py-1 pr-3 text-right font-medium">{t('agreement.meanGap')}</th>
                <th className="py-1 text-right font-medium">{t('agreement.within10')}</th>
              </tr>
            </thead>
            <tbody>
              {tasks.map((row) => {
                const task = AI_WRITING_TASKS[aiTaskIndex(row.rubric, row.taskType)];
                return (
                  <tr key={`${row.rubric}/${row.taskType}`} className="border-t border-border">
                    <td className="py-2 pr-3">{task ? `${t(`rubric.${task.rubric}`)} · ${t(`taskType.${task.taskType}`)}` : `${row.rubric} · ${row.taskType}`}</td>
                    <td className="num py-2 pr-3 text-right">{row.pairs}</td>
                    <td className="num py-2 pr-3 text-right">{Math.round((row.meanGap ?? 0) * 10) / 10}</td>
                    <td className="num py-2 text-right">{row.within10}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ) : null}
      {(data.data?.leftOut ?? 0) > 0 ? <p className="mt-2 text-[13px] text-muted">{t('agreement.leftOut', { n: data.data?.leftOut ?? 0 })}</p> : null}
      <div className="mt-3">
        <Button pending={data.isFetching} onClick={() => data.refetch()}>{t('agreement.refresh')}</Button>
      </div>
    </section>
  );
}
