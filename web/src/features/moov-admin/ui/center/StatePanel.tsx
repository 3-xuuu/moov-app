'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { formatLocalDate, minTopupState } from '@/shared/minTopup';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { type CenterStatus } from '../CenterStatusPill';
import { centerKey, type CenterWallet, type WalletQuery } from './queries';

type Summary = components['schemas']['Summary'];
type ExemptResult = components['schemas']['ExemptResult'];

const STATUSES: CenterStatus[] = ['ACTIVE', 'SUSPENDED', 'CLOSED'];

type Change = { status?: CenterStatus; exempt?: boolean; reason: string };
type Saved = { status?: CenterStatus; exempt?: ExemptResult };

/**
 * Trạng thái trung tâm và miễn mức nạp tối thiểu, chung một nút "Lưu trạng thái" như Figma V6-10. Api tách hai lệnh,
 * mỗi lệnh bắt buộc lý do và ghi nhật ký: form gửi lần lượt lệnh nào có đổi, cùng một lý do.
 */
export function StatePanel({ centerId, current, wallet }: { centerId: string; current: CenterStatus | undefined; wallet: WalletQuery }) {
  const t = useTranslations('moovAdmin.center.state');
  const tStatus = useTranslations('moovAdmin.status');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const walletData = wallet.data;
  const exemptNow = walletData?.minTopup?.exempt ?? false;
  // Chưa chọn gì thì theo giá trị hiện tại; lưu xong giá trị hiện tại đổi theo nên form tự về trạng thái "không đổi".
  const [pickedStatus, setPickedStatus] = useState<CenterStatus | null>(null);
  const [pickedExempt, setPickedExempt] = useState<boolean | null>(null);
  const [reason, setReason] = useState('');
  const status = pickedStatus ?? current;
  const exempt = pickedExempt ?? exemptNow;
  const statusChanged = status !== undefined && status !== current;
  const exemptChanged = walletData !== undefined && exempt !== exemptNow;
  const dirty = statusChanged || exemptChanged;

  const save = useMutation({
    mutationFn: async (change: Change): Promise<Saved> => {
      const base = `/api/moov-admin/centers/${encodeURIComponent(centerId)}`;
      const saved: Saved = {};
      if (change.status) {
        await api.patch(`${base}/status`, { status: change.status, reason: change.reason });
        saved.status = change.status;
      }
      if (change.exempt !== undefined) {
        saved.exempt = await api.patch<ExemptResult>(`${base}/min-topup-exempt`, { exempt: change.exempt, reason: change.reason });
      }
      return saved;
    },
    onSuccess: (saved) => {
      // Ghi kết quả vào cache TRƯỚC khi bỏ lựa chọn: không có lúc form quay về giá trị cũ cạnh chữ "Đã lưu".
      if (saved.status) {
        queryClient.setQueryData<Summary>(centerKey(centerId), (old) => (old ? { ...old, status: saved.status } : old));
      }
      if (saved.exempt) {
        const result = saved.exempt;
        queryClient.setQueryData<CenterWallet>([...centerKey(centerId), 'wallet'], (old) =>
          old ? { ...old, codeIssuingBlocked: result.codeIssuingBlocked, minTopup: old.minTopup ? { ...old.minTopup, exempt: result.exempt } : old.minTopup } : old,
        );
      }
      setPickedStatus(null);
      setPickedExempt(null);
      setReason('');
    },
    // Lệnh đầu có thể đã xong dù lệnh sau lỗi, và cờ khoá, tình trạng nạp tính ở api: luôn đọc lại.
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['moov-admin'] }),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!dirty) return;
    save.mutate({ status: statusChanged ? status : undefined, exempt: exemptChanged ? exempt : undefined, reason: reason.trim() });
  }

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5" aria-labelledby="center-state">
      <h2 id="center-state" className="text-base font-semibold">
        {t('title')}
      </h2>
      <form onSubmit={submit} className="mt-4 flex flex-col gap-4">
        <fieldset className="flex flex-col gap-2">
          <legend className="sr-only">{t('statusLegend')}</legend>
          {STATUSES.map((value) => (
            <label
              key={value}
              className={`flex cursor-pointer items-start gap-3 rounded-[var(--radius-control)] border p-3.5 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent ${
                status === value ? 'border-primary bg-raised/50' : 'border-border hover:bg-raised/40'
              }`}
            >
              <input
                type="radio"
                name="status"
                value={value}
                checked={status === value}
                onChange={() => setPickedStatus(value)}
                className="mt-0.5 size-4 shrink-0 accent-[var(--primary)]"
              />
              <span>
                <span className="block text-sm font-semibold">
                  {tStatus(value)}
                  {value === current ? <span className="ml-2 text-xs font-normal text-muted">{t('current')}</span> : null}
                </span>
                <span className="mt-0.5 block text-[13px] text-muted">{t(`describe.${value}`)}</span>
              </span>
            </label>
          ))}
        </fieldset>

        {walletData ? (
          <div className="flex flex-col gap-1.5 rounded-[var(--radius-control)] bg-raised/60 p-3.5">
            <label className="flex cursor-pointer items-center gap-3">
              <input
                type="checkbox"
                role="switch"
                checked={exempt}
                onChange={(event) => setPickedExempt(event.target.checked)}
                className="size-5 shrink-0 accent-[var(--primary)]"
              />
              <span className="text-sm font-medium">{t('exempt')}</span>
            </label>
            <p className="pl-8 text-[13px] text-muted">
              <MinTopupLine wallet={walletData} active={current === 'ACTIVE'} />
            </p>
          </div>
        ) : wallet.isError && !isApiError(wallet.error, 'CENTER_NOT_FOUND') ? (
          // Không tải được ví thì nói rõ: không lặng lẽ giấu công tắc miễn.
          <div className="flex flex-col items-start gap-2">
            <ErrorNotice error={wallet.error} message={t('walletFailed', { error: errorText(wallet.error) })} />
            <Button onClick={() => wallet.refetch()} pending={wallet.isFetching}>
              {tCommon('retry')}
            </Button>
          </div>
        ) : null}

        {dirty ? (
          <TextField
            label={t('reason')}
            name="reason"
            minLength={3}
            maxLength={500}
            required
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            hint={t('reasonHint')}
          />
        ) : null}

        {save.isError ? <ErrorNotice error={save.error} /> : null}
        {save.isSuccess && !dirty ? <Notice tone="success">{t('saved')}</Notice> : null}

        <Button type="submit" pending={save.isPending} disabled={!dirty} className="self-end">
          {t('save')}
        </Button>
      </form>
    </section>
  );
}

/** Tình trạng mức nạp tối thiểu, cùng cách phân loại với màn Ví của trung tâm (`minTopupState`), lời cho Moov admin. */
function MinTopupLine({ wallet, active }: { wallet: CenterWallet; active: boolean }) {
  const t = useTranslations('moovAdmin.center.state.minTopup');
  const format = useFormatter();
  const state = minTopupState(wallet);
  const min = wallet.minTopup;
  const values = { shortfall: format.number(min?.shortfall ?? 0), date: formatLocalDate(format, min?.deadline) };
  let line = '';
  switch (state) {
    case 'exempt':
      line = t('exempt');
      break;
    case 'off':
      line = t('off');
      break;
    case 'overdueBlocked':
      line = t('overdueBlocked', values);
      break;
    case 'overdueNotBlocked':
      // Job chỉ khoá trung tâm ACTIVE chưa bị khoá: đang khoá vì lý do khác hay không hoạt động thì không hứa job sẽ khoá.
      line = wallet.codeIssuingBlocked ? t('overduePlain', values) : active ? t('overdue', values) : t('overdueInactive', values);
      break;
    case 'short':
      line = t('short', values);
      break;
    case 'ok':
      line = t('ok', { toppedUp: format.number(min?.toppedUp ?? 0) });
      break;
  }
  const blockedNote = wallet.codeIssuingBlocked && state !== 'overdueBlocked';
  return (
    <>
      {line}
      {blockedNote ? ` ${t('blocked', { reason: wallet.blockedReason ?? '' })}` : ''}
    </>
  );
}
