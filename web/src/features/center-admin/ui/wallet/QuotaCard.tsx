'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { formatBytes } from '@/shared/formatBytes';
import { Button, BUTTON_BASE, CREDIT_BUTTON } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ISSUE_OPTIONS_KEY } from '../issueOptions';
import { WALLET_KEY } from './queries';

type QuotaView = components['schemas']['QuotaView'];
type AiRuns = components['schemas']['AiRuns'];
type Usage = components['schemas']['Usage'];
type Kind = 'AI' | 'STORAGE' | 'WRITING';

const QUOTA_KEY = ['admin', 'quotas'] as const;

/**
 * Nâng hạn mức bằng credit (V148): lượt soạn bài bằng AI (chỉ trừ khi hết lượt miễn phí trong ngày, không hết hạn), lượt AI chấm viết (V174, không có phần miễn phí) và dung lượng thư viện (theo tháng). Chỉ OWNER vào được màn Ví nên không
 * kiểm lại vai trò ở đây; api vẫn chặn.
 *
 * @param balance số credit hiện có, để báo thiếu trước khi bấm mua
 */
export function QuotaCard({ balance }: { balance: number }) {
  const t = useTranslations('centerAdmin.wallet.quota');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const quota = useQuery({ queryKey: QUOTA_KEY, queryFn: () => api.get<QuotaView>('/api/admin/quotas'), staleTime: 0 });
  // Cùng khoá với thư viện media: tải file ở màn kia thì số ở đây cũng mới.
  const usage = useQuery({ queryKey: ['admin', 'media', 'usage'], queryFn: () => api.get<Usage>('/api/admin/media/usage'), staleTime: 0 });
  // Mỗi lần mở hộp là một yêu cầu mới; bấm lại trong cùng hộp gửi lại cùng requestId nên không trừ hai lần.
  const [buying, setBuying] = useState<{ kind: Kind; requestId: string } | null>(null);
  const [bought, setBought] = useState(false);
  const buy = useMutation({
    mutationFn: (body: { requestId: string; kind: Kind; quantity: number; credits: number }) => api.post<QuotaView>('/api/admin/quotas/purchases', body),
    onSuccess: async (view) => {
      queryClient.setQueryData(QUOTA_KEY, view);
      setBuying(null);
      setBought(true);
      await Promise.all(
        [WALLET_KEY, ISSUE_OPTIONS_KEY, ['admin', 'media']].map((queryKey) => queryClient.invalidateQueries({ queryKey })),
      );
    },
    // Giá vừa đổi: đọc lại để hộp hiện giá mới.
    onError: () => void queryClient.invalidateQueries({ queryKey: QUOTA_KEY }),
  });

  const open = (kind: Kind) => {
    buy.reset();
    setBought(false);
    setBuying({ kind, requestId: crypto.randomUUID() });
  };
  const view = quota.data;
  // Màn chấm bài dẫn tới #wallet-writing; mục này chỉ có sau khi đọc xong nên trình duyệt không tự cuộn.
  const loaded = !!view;
  useEffect(() => {
    if (loaded && window.location.hash === '#wallet-writing') document.getElementById('wallet-writing')?.scrollIntoView();
  }, [loaded]);
  const date = (iso: string | undefined) => (iso ? format.dateTime(new Date(iso), { dateStyle: 'medium' }) : '');

  return (
    <section aria-labelledby="wallet-quota" className="rounded-[var(--radius-card)] border border-rule bg-surface p-5">
      <h2 id="wallet-quota" className="text-base font-bold">
        {t('title')}
      </h2>
      <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
      {bought ? (
        <div className="mt-3">
          <Notice tone="success">{t('bought')}</Notice>
        </div>
      ) : null}
      {quota.isPending ? (
        <p className="mt-4 text-sm text-muted">{tCommon('loading')}</p>
      ) : quota.isError || !view ? (
        <div className="mt-4 flex flex-col items-start gap-3">
          <Notice tone="error">{errorText(quota.error)}</Notice>
          <Button onClick={() => quota.refetch()}>{tCommon('retry')}</Button>
        </div>
      ) : (
        <div className="mt-4 grid gap-6 md:grid-cols-2">
          <div className="flex flex-col items-start gap-3">
            <h3 className="text-sm font-bold">{t('aiTitle')}</h3>
            <Runs label={t('courseRuns')} runs={view.courseRuns} />
            <Runs label={t('lessonRuns')} runs={view.lessonRuns} />
            <p className="text-[13px] text-muted">
              {t('aiPack', { courses: view.aiPack?.courseRuns ?? 0, lessons: view.aiPack?.lessonRuns ?? 0 })}
            </p>
            <Button className="mt-auto" onClick={() => open('AI')}>
              {t('buyAi', { credits: view.aiPack?.credits ?? 0 })}
            </Button>
          </div>
          <div className="flex flex-col items-start gap-3">
            <h3 id="wallet-writing" className="text-sm font-bold">
              {t('writingTitle')}
            </h3>
            <p className="num text-sm font-medium">{t('writingLeft', { left: view.writingRuns ?? 0 })}</p>
            <p className="text-[13px] text-muted">
              {t('writingPack', {
                credits: view.writingPack?.credits ?? 0,
                runs: view.writingPack?.runs ?? 0,
                ielts: grades(view, 'ielts'),
                cambridge: grades(view, 'cambridge'),
                toeic: grades(view, 'toeic'),
              })}
            </p>
            <Button className="mt-auto min-h-11" onClick={() => open('WRITING')}>
              {t('buyWriting', { credits: view.writingPack?.credits ?? 0 })}
            </Button>
          </div>
          <div className="flex flex-col items-start gap-3">
            <h3 className="text-sm font-bold">{t('storageTitle')}</h3>
            <Meter
              label={t('storageUsed')}
              used={usage.data?.usedBytes ?? 0}
              total={(view.storage?.freeBytes ?? 0) + (view.storage?.extraBytes ?? 0)}
              text={t('storageLine', {
                used: usage.data ? formatBytes(format, usage.data.usedBytes) : '…',
                total: formatBytes(format, (view.storage?.freeBytes ?? 0) + (view.storage?.extraBytes ?? 0)),
              })}
            />
            {view.storage?.active?.length ? (
              <ul className="text-[13px] text-muted">
                {view.storage.active.map((pack, index) => (
                  <li key={`${pack.expiresAt}-${index}`}>{t('storageActive', { size: formatBytes(format, pack.bytes), date: date(pack.expiresAt) })}</li>
                ))}
              </ul>
            ) : null}
            <p className="text-[13px] text-muted">
              {t('storagePack', { size: formatBytes(format, view.storagePack?.bytes), months: view.storagePack?.months ?? 0 })}
            </p>
            <Button className="mt-auto" onClick={() => open('STORAGE')}>
              {t('buyStorage', { size: formatBytes(format, view.storagePack?.bytes), credits: view.storagePack?.credits ?? 0 })}
            </Button>
          </div>
        </div>
      )}
      {buying && view ? (
        <BuyDialog
          key={buying.requestId}
          kind={buying.kind}
          view={view}
          balance={balance}
          pending={buy.isPending}
          error={buy.isError ? errorText(buy.error) : null}
          onConfirm={(quantity, credits) => buy.mutate({ ...buying, quantity, credits })}
          onCancel={() => setBuying(null)}
        />
      ) : null}
    </section>
  );
}

/** Một gói chấm được mấy bài (câu) của một hệ. */
function grades(view: QuotaView, system: 'ielts' | 'cambridge' | 'toeic'): number {
  const each = view.writingPack?.gradeRuns?.[system] ?? 0;
  return each > 0 ? Math.floor((view.writingPack?.runs ?? 0) / each) : 0;
}

/** Lượt miễn phí đã dùng trong ngày và lượt mua thêm còn lại của một nhóm. */
function Runs({ label, runs }: { label: string; runs: AiRuns | undefined }) {
  const t = useTranslations('centerAdmin.wallet.quota');
  const used = runs?.usedToday ?? 0;
  const free = runs?.freePerDay ?? 0;
  const extra = runs?.extra ?? 0;
  return <Meter label={label} used={used} total={free} text={`${t('monthlyRunsLine', { used, free })}${extra > 0 ? ` · ${t('extra', { extra })}` : ''}`} />;
}

function Meter({ label, used, total, text }: { label: string; used: number; total: number; text: string }) {
  const percent = total > 0 ? Math.min(100, Math.round((used / total) * 100)) : 0;
  return (
    <div className="w-full">
      <div className="flex flex-wrap items-baseline justify-between gap-x-3 text-sm">
        <span>{label}</span>
        <span className="num font-medium">{text}</span>
      </div>
      <div
        role="meter"
        aria-label={label}
        aria-valuemin={0}
        aria-valuemax={total}
        aria-valuenow={Math.min(used, total)}
        aria-valuetext={text}
        className="mt-1.5 h-1.5 overflow-hidden rounded-full bg-accent-track"
      >
        <div className="h-full bg-accent" style={{ width: `${percent}%` }} />
      </div>
    </div>
  );
}

/** Chọn số gói, xem tổng tiền và số dư sau khi mua, rồi mới trừ credit. */
function BuyDialog({ kind, view, balance, pending, error, onConfirm, onCancel }: { kind: Kind; view: QuotaView; balance: number; pending: boolean; error: string | null; onConfirm: (quantity: number, credits: number) => void; onCancel: () => void }) {
  const t = useTranslations('centerAdmin.wallet.quota');
  const format = useFormatter();
  const max = view.maxPacksPerPurchase ?? 1;
  const [typed, setTyped] = useState('1');
  const quantity = /^\d{1,4}$/.test(typed) ? Number(typed) : 0;
  const valid = quantity >= 1 && quantity <= max;
  const count = valid ? quantity : 0;
  const price = { AI: view.aiPack?.credits, WRITING: view.writingPack?.credits, STORAGE: view.storagePack?.credits }[kind];
  const credits = (price ?? 0) * count;
  const short = credits - balance;
  const rows: [string, string][] = [
    ...(kind === 'AI'
      ? ([
          [t('getCourseRuns'), format.number((view.aiPack?.courseRuns ?? 0) * count)],
          [t('getLessonRuns'), format.number((view.aiPack?.lessonRuns ?? 0) * count)],
        ] as [string, string][])
      : kind === 'WRITING'
      ? ([[t('getWritingRuns'), format.number((view.writingPack?.runs ?? 0) * count)]] as [string, string][])
      : ([
          [t('getStorage'), formatBytes(format, (view.storagePack?.bytes ?? 0) * count)],
          [t('getMonths'), t('months', { months: view.storagePack?.months ?? 0 })],
        ] as [string, string][])),
    [t('total'), t('credits', { credits })],
    ...(valid && short <= 0 ? ([[t('after'), t('credits', { credits: balance - credits })]] as [string, string][]) : []),
  ];
  return (
    <ConfirmDialog
      title={t(({ AI: 'aiDialog', WRITING: 'writingDialog', STORAGE: 'storageDialog' } as const)[kind])}
      hint={t(({ AI: 'aiHint', WRITING: 'writingHint', STORAGE: 'storageHint' } as const)[kind])}
      confirmLabel={t('confirm', { credits })}
      confirmVariant="credit"
      cancelLabel={t('cancel')}
      pending={pending}
      confirmDisabled={!valid || short > 0}
      error={error}
      onConfirm={() => onConfirm(quantity, credits)}
      onCancel={onCancel}
    >
      <label className="flex items-center justify-between gap-4">
        <span className="font-semibold text-ink">{t('quantity')}</span>
        <input
          type="number"
          inputMode="numeric"
          min={1}
          max={max}
          step={1}
          value={typed}
          onChange={(event) => setTyped(event.target.value)}
          aria-invalid={!valid || undefined}
          className="num h-10 w-24 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-right text-base text-ink"
        />
      </label>
      {!valid ? (
        <p role="alert" className="mt-2 text-negative">
          {t('quantityInvalid', { max })}
        </p>
      ) : null}
      <dl className="mt-3 grid grid-cols-[1fr_auto] gap-x-6 gap-y-1.5">
        {rows.map(([label, value]) => (
          <div key={label} className="contents">
            <dt className="text-muted">{label}</dt>
            <dd className="num text-right font-semibold text-ink">{value}</dd>
          </div>
        ))}
      </dl>
      {valid && short > 0 ? (
        <div className="mt-3 flex flex-wrap items-center gap-3">
          <p className="text-negative">{t('short', { credits: short })}</p>
          <Link href="/admin/wallet/topup" className={`${BUTTON_BASE} ${CREDIT_BUTTON}`}>
            {t('topup')}
          </Link>
        </div>
      ) : null}
    </ConfirmDialog>
  );
}
