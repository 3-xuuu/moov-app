'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { REACTIONS, REPORT_REASONS, isReaction, type ReportReason } from '@/features/showcase/kinds';
import { isApiError } from '@/shared/api/http';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { FOCUS } from '../hub/styles';
import { SHOWCASE_KEY, useDeleteOwn, useReact, useReport, type ShowcaseItem } from './showcase';

/**
 * Cảm xúc và nút báo cáo của một tác phẩm. Chỉ có năm cảm xúc có sẵn (không có ô chữ): bấm cảm xúc đang chọn là bỏ, bấm cảm xúc khác là đổi.
 * Tác phẩm của chính em không thả cảm xúc hay báo cáo được (api 403 `SHOWCASE_OWN_ITEM`), chỉ xoá được.
 */
export function ItemActions({ item, onGone }: { item: ShowcaseItem; onGone?: () => void }) {
  const t = useTranslations('showcase.student');
  const errorText = useErrorMessage();
  const id = item.id ?? '';
  const react = useReact(id);
  const report = useReport(id);
  const remove = useDeleteOwn();
  const queryClient = useQueryClient();
  const [confirm, setConfirm] = useState<'report' | 'delete' | null>(null);
  const [reason, setReason] = useState<ReportReason | null>(null);
  const [reported, setReported] = useState(false);
  const current = isReaction(item.myReaction) ? item.myReaction : undefined;

  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-2">
        {item.mine ? null : (
          <div role="group" aria-label={t('reactions')} className="flex flex-wrap gap-1.5">
            {REACTIONS.map((reaction) => (
              <button
                key={reaction.key}
                type="button"
                aria-pressed={current === reaction.key}
                aria-label={t(`react.${reaction.key}`)}
                disabled={react.isPending}
                onClick={() => react.mutate(current === reaction.key ? null : reaction.key)}
                className={`grid size-11 touch-manipulation place-items-center rounded-full border-2 text-xl transition-colors ${FOCUS} ${
                  current === reaction.key ? 'border-site-cyan bg-site-cyan-soft' : 'border-site-lift bg-white hover:bg-site-paper'
                }`}
              >
                <span aria-hidden="true">{reaction.glyph}</span>
              </button>
            ))}
          </div>
        )}
        <span className="num text-sm font-semibold text-site-text-2">{t('likes', { count: item.likeCount ?? 0 })}</span>
        {item.remixCount ? <span className="num text-sm font-semibold text-site-text-2">{t('remixes', { count: item.remixCount })}</span> : null}
        <span className="ml-auto flex gap-2">
          {item.mine ? (
            <button type="button" onClick={() => setConfirm('delete')} className={`min-h-11 rounded-xl border-2 border-site-lift px-3 text-sm font-semibold text-site-ink hover:bg-site-paper ${FOCUS}`}>
              {t('delete')}
            </button>
          ) : (
            <button type="button" disabled={reported} onClick={() => setConfirm('report')} className={`min-h-11 rounded-xl border-2 border-site-lift px-3 text-sm font-semibold text-site-text-2 hover:bg-site-paper disabled:opacity-60 ${FOCUS}`}>
              {reported ? t('reported') : t('report')}
            </button>
          )}
        </span>
      </div>
      {react.isError ? (
        <p role="alert" className="text-sm text-negative">
          {errorText(react.error)}
        </p>
      ) : null}
      {confirm === 'report' ? (
        <ConfirmDialog
          title={t('reportTitle')}
          confirmLabel={t('reportConfirm')}
          cancelLabel={t('cancel')}
          pending={report.isPending}
          confirmDisabled={!reason}
          error={report.isError ? errorText(report.error) : null}
          onCancel={() => {
            setConfirm(null);
            setReason(null);
            report.reset();
          }}
          onConfirm={() => {
            if (!reason) return;
            report.mutate(reason, {
              onSuccess: () => {
                setReported(true);
                setConfirm(null);
                setReason(null);
              },
            });
          }}
        >
          <p>{t('reportBody')}</p>
          <fieldset className="flex flex-col gap-1">
            <legend className="sr-only">{t('reportBody')}</legend>
            {REPORT_REASONS.map((value) => (
              <label key={value} className="flex min-h-11 cursor-pointer items-center gap-3 rounded-lg px-2 hover:bg-raised">
                <input type="radio" name="report-reason" checked={reason === value} onChange={() => setReason(value)} className="size-5 accent-[var(--accent)]" />
                {t(`reason.${value}`)}
              </label>
            ))}
          </fieldset>
        </ConfirmDialog>
      ) : null}
      {confirm === 'delete' ? (
        <ConfirmDialog
          title={t('deleteTitle')}
          confirmLabel={t('deleteConfirm')}
          cancelLabel={t('cancel')}
          pending={remove.isPending}
          error={remove.isError ? errorText(remove.error) : null}
          onCancel={() => {
            setConfirm(null);
            remove.reset();
          }}
          onConfirm={() => {
            const done = () => {
              setConfirm(null);
              remove.reset();
              onGone?.();
            };
            remove.mutate(id, {
              onSuccess: done,
              // Mục đã bị xoá ở nơi khác (giáo viên, tab khác): mục tiêu "không còn" đã đạt, làm mới danh sách rồi đóng.
              onError: (error) => {
                if (isApiError(error, 'SHOWCASE_NOT_FOUND')) {
                  void queryClient.invalidateQueries({ queryKey: SHOWCASE_KEY });
                  done();
                }
              },
            });
          }}
        >
          <p>{t('deleteBody')}</p>
        </ConfirmDialog>
      ) : null}
    </div>
  );
}
