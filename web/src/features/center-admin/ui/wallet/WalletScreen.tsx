'use client';

import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { Button, BUTTON_BASE, CREDIT_BUTTON } from '@/shared/ui/Button';
import { PlusIcon, WalletIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { formatLocalDate, minTopupState } from '@/shared/minTopup';
import { topupRef } from '@/shared/topupRef';
import { useReplaceQuery } from '@/shared/useReplaceQuery';
import { LEDGER_PAGE_SIZE, LEDGER_TYPES, useLedger, useWallet, type LedgerRow, type LedgerType, type Wallet } from './queries';
import { QuotaCard } from './QuotaCard';
import { TopupHistory } from './TopupHistory';
import { TopupStatus } from './TopupStatus';

/**
 * Ví & Thanh toán (Figma V5-02; api `GET /api/admin/wallet`, `/ledger`): số dư, nạp và dùng trong tháng, mức nạp tối thiểu,
 * và sổ credit lọc theo loại (C1: bỏ ví doanh thu AI, Moov giữ 100% tiền Kim cương). Thêm so với Figma: thẻ mức nạp tối thiểu; chưa có "Tải sao kê" (api chưa có).
 * Bộ lọc, trang và đơn vừa nạp nằm trên URL (`?type=&page=&order=`): VNPAY trả về `?order=` qua trang kết quả của trang Moov.
 */
export function WalletScreen() {
  const t = useTranslations('centerAdmin.wallet');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const params = useSearchParams();
  const replaceQuery = useReplaceQuery();
  const wallet = useWallet();
  const orderId = params.get('order');

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl leading-8 font-bold">{t('title')}</h1>
          <p className="mt-1 max-w-[760px] text-sm text-muted">{t('subtitle')}</p>
        </div>
      </div>

      {orderId ? <TopupStatus orderId={orderId} onDismiss={() => replaceQuery((query) => query.delete('order'))} /> : null}

      {wallet.isPending ? (
        <p className="text-sm text-muted">{tCommon('loading')}</p>
      ) : wallet.isError ? (
        <div className="flex flex-col items-start gap-3">
          <Notice tone="error">{errorText(wallet.error)}</Notice>
          <Button onClick={() => wallet.refetch()}>{tCommon('retry')}</Button>
        </div>
      ) : (
        <>
          {wallet.data.codeIssuingBlocked ? (
            <Notice tone="error">{wallet.data.blockedReason === 'MIN_TOPUP' ? t('blockedMinTopup') : t('blockedOther')}</Notice>
          ) : null}
          <div className={`grid gap-5 ${(wallet.data.minTopup?.periodCredits ?? 0) > 0 ? 'lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]' : ''}`}>
            <BalanceCard wallet={wallet.data} />
            {(wallet.data.minTopup?.periodCredits ?? 0) > 0 ? <MinTopupCard wallet={wallet.data} /> : null}
          </div>
          <QuotaCard balance={wallet.data.balance ?? 0} />
        </>
      )}

      <LedgerCard
        type={LEDGER_TYPES.find((type) => type === params.get('type')) ?? null}
        page={Math.max(0, Math.floor(Number(params.get('page') ?? 0)) || 0)}
        onChange={(type, page) =>
          replaceQuery((query) => {
            if (type) query.set('type', type);
            else query.delete('type');
            if (page > 0) query.set('page', String(page));
            else query.delete('page');
          })
        }
      />

      <TopupHistory />
    </div>
  );
}

/** Thẻ navy (Figma `.wallet-hero`): số dư lớn, nạp và dùng trong tháng, nút nạp. */
function BalanceCard({ wallet }: { wallet: Wallet }) {
  const t = useTranslations('centerAdmin.wallet');
  const format = useFormatter();
  return (
    <section
      aria-labelledby="wallet-balance"
      className="rounded-[var(--radius-card)] bg-linear-135 from-site-night to-site-night-raised p-6 text-white"
    >
      <div className="flex items-center gap-3.5">
        <span aria-hidden="true" className="grid size-11 shrink-0 place-items-center rounded-[10px] bg-white/12 text-[#ffb27d] [&_svg]:size-5">
          <WalletIcon />
        </span>
        <div>
          <h2 id="wallet-balance" className="text-[13px] font-medium text-white/80">
            {t('balanceTitle')}
          </h2>
          <p className="num mt-1 text-4xl leading-[1.15] font-bold">
            {format.number(wallet.balance ?? 0)} <span className="text-base font-medium text-white/70">{t('credit')}</span>
          </p>
        </div>
      </div>
      <dl className="mt-4 flex flex-wrap gap-x-5 gap-y-1 text-[13px] text-white/85">
        <div className="flex gap-1">
          <dt>{t('toppedUpThisMonth')}</dt>
          <dd className="num font-bold text-white">{format.number(wallet.toppedUpThisMonth ?? 0)}</dd>
        </div>
        <div className="flex gap-1">
          <dt>{t('spentThisMonth')}</dt>
          <dd className="num font-bold text-white">{format.number(wallet.spentThisMonth ?? 0)}</dd>
        </div>
      </dl>
      <div className="mt-5 flex flex-wrap gap-2.5">
        <Link href="/admin/wallet/topup" className={`${BUTTON_BASE} ${CREDIT_BUTTON} focus-visible:outline-white`}>
          <PlusIcon />
          {t('topUp')}
        </Link>
      </div>
    </section>
  );
}

/**
 * Mức nạp tối thiểu (thay cho ví AI của Figma, GĐ2): mức mỗi kỳ, đã nạp, còn thiếu bao nhiêu trước hạn nào. Cùng cách tính
 * với job khoá tạo mã (api `minTopup`).
 */
function MinTopupCard({ wallet }: { wallet: Wallet }) {
  const t = useTranslations('centerAdmin.wallet.minTopup');
  const format = useFormatter();
  const min = wallet.minTopup;
  if (!min) return null;
  const deadline = formatLocalDate(format, min.deadline);
  const shortfall = format.number(min.shortfall ?? 0);
  const state = minTopupState(wallet);

  let pill = <StatusPill tone="positive">{t('ok')}</StatusPill>;
  let line = t('okLine', { deadline });
  if (state === 'exempt') {
    pill = <StatusPill tone="neutral">{t('exempt')}</StatusPill>;
    line = t('exemptLine');
  } else if (state === 'overdueBlocked' || state === 'overdueNotBlocked') {
    pill = <StatusPill tone="warning">{t('overdue')}</StatusPill>;
    // Chưa bị khoá vì nạp thiếu thì không nói "mở lại" (xem `minTopupState`).
    line = state === 'overdueBlocked' ? t('overdueLine', { shortfall }) : t('overdueNotBlocked', { shortfall });
  } else if (state === 'short') {
    pill = <StatusPill tone="warning">{t('short')}</StatusPill>;
    line = t('shortLine', { shortfall, deadline });
  }

  return (
    <section aria-labelledby="wallet-min" className="rounded-[var(--radius-card)] border border-border bg-surface p-6">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 id="wallet-min" className="text-[13px] font-medium text-muted">
          {t('title')}
        </h2>
        {pill}
      </div>
      <p className="num mt-1 text-2xl leading-8 font-bold">
        {t('perPeriod', { credits: format.number(min.periodCredits ?? 0), period: min.period ?? 'MONTH' })}
      </p>
      <p className="mt-3 text-sm">{line}</p>
      <p className="num mt-1 text-[13px] text-muted">{t('toppedUp', { credits: format.number(min.toppedUp ?? 0) })}</p>
      <p className="mt-3 text-[13px] text-muted">{t('rule')}</p>
    </section>
  );
}

function LedgerCard({ type, page, onChange }: { type: LedgerType | null; page: number; onChange: (type: LedgerType | null, page: number) => void }) {
  const t = useTranslations('centerAdmin.wallet.ledger');
  const errorText = useErrorMessage();
  const ledger = useLedger(type, page);
  const total = ledger.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / LEDGER_PAGE_SIZE));
  const rows = ledger.data?.items ?? [];

  return (
    <section aria-labelledby="ledger-title" className="rounded-[var(--radius-card)] border border-border bg-surface">
      <div className="flex flex-wrap items-center justify-between gap-3 px-5 pt-5">
        <h2 id="ledger-title" className="text-base font-semibold">
          {t('title')}
        </h2>
        <div role="group" aria-label={t('filter')} className="flex flex-wrap gap-2">
          {[null, ...LEDGER_TYPES].map((option) => (
            <button
              key={option ?? 'ALL'}
              type="button"
              aria-pressed={type === option}
              onClick={() => onChange(option, 0)}
              className={`h-9 rounded-full border px-3.5 text-[13px] font-medium whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                type === option ? 'border-primary bg-primary text-white' : 'border-control bg-surface text-ink hover:bg-raised'
              }`}
            >
              {t(`type.${option ?? 'ALL'}`)}
            </button>
          ))}
        </div>
      </div>
      <p className="px-5 pt-2 pb-3 text-[13px] text-muted">{t('appendOnly')}</p>

      {ledger.isError ? (
        <div className="flex flex-col items-start gap-3 px-5 pb-5">
          <Notice tone="error">{errorText(ledger.error)}</Notice>
          <Button onClick={() => ledger.refetch()}>{t('retry')}</Button>
        </div>
      ) : (
        <>
          {/* Điện thoại: mỗi dòng sổ là một thẻ (bảng 6 cột cuộn ngang sẽ giấu mất cột Thay đổi). */}
          <ul className="border-t border-border md:hidden" aria-busy={ledger.isFetching || undefined}>
            {rows.map((row) => (
              <MobileRow key={row.id} row={row} />
            ))}
          </ul>
          <div className="hidden overflow-x-auto md:block">
            <table className="w-full min-w-[820px] text-sm" aria-busy={ledger.isFetching || undefined}>
              <thead>
                <tr className="border-y border-border bg-raised/60 text-left text-xs text-muted uppercase">
                  <th scope="col" className="px-4 py-2.5 font-semibold">{t('col.time')}</th>
                  <th scope="col" className="px-4 py-2.5 font-semibold">{t('col.type')}</th>
                  <th scope="col" className="px-4 py-2.5 font-semibold">{t('col.detail')}</th>
                  <th scope="col" className="px-4 py-2.5 text-right font-semibold">{t('col.delta')}</th>
                  <th scope="col" className="px-4 py-2.5 text-right font-semibold">{t('col.balanceAfter')}</th>
                  <th scope="col" className="px-4 py-2.5 font-semibold">{t('col.actor')}</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => (
                  <Row key={row.id} row={row} />
                ))}
              </tbody>
            </table>
          </div>
          {ledger.isPending ? <p className="px-5 py-4 text-sm text-muted">…</p> : null}
          {ledger.isSuccess && total === 0 ? <p className="px-5 py-6 text-sm text-muted">{type ? t('emptyType') : t('empty')}</p> : null}
        </>
      )}

      {pages > 1 ? (
        <nav aria-label={t('paging')} className="flex items-center justify-end gap-2 border-t border-border px-5 py-3">
          <Button disabled={page === 0} onClick={() => onChange(type, page - 1)}>
            {t('prev')}
          </Button>
          <span className="num text-sm text-muted">{t('page', { page: page + 1, pages })}</span>
          <Button disabled={page + 1 >= pages} onClick={() => onChange(type, page + 1)}>
            {t('next')}
          </Button>
        </nav>
      ) : null}
    </section>
  );
}

/** Ngày rồi giờ ("06/11/26 09:42"): một lần format cả hai thì vi-VN đặt giờ trước. */
function useStamp() {
  const format = useFormatter();
  return (value: string | undefined) => {
    if (!value) return '—';
    const at = new Date(value);
    return `${format.dateTime(at, { day: '2-digit', month: '2-digit', year: '2-digit' })} ${format.dateTime(at, { hour: '2-digit', minute: '2-digit' })}`;
  };
}

/** Dấu và màu của số credit thay đổi: luôn có dấu +/− (không chỉ dựa vào màu). */
function Delta({ value }: { value: number }) {
  const format = useFormatter();
  return (
    <span className={`num font-bold ${value > 0 ? 'text-positive' : 'text-negative'}`}>
      {value > 0 ? `+${format.number(value)}` : `−${format.number(-value)}`}
    </span>
  );
}

function MobileRow({ row }: { row: LedgerRow }) {
  const t = useTranslations('centerAdmin.wallet.ledger');
  const format = useFormatter();
  const stamp = useStamp();
  return (
    <li className="border-b border-rule px-5 py-3.5 last:border-b-0">
      <div className="flex items-baseline justify-between gap-3">
        <span className="font-semibold">{t(`kind.${row.type ?? 'MANUAL_ADJUST'}`)}</span>
        <Delta value={row.delta ?? 0} />
      </div>
      <p className="mt-0.5 text-sm text-muted">
        <Detail row={row} />
      </p>
      <p className="num mt-1 flex justify-between gap-3 text-[13px] text-muted">
        <span>
          {stamp(row.createdAt)} · {row.byMoov ? t('moov') : (row.actorName ?? '—')}
        </span>
        <span>{t('after', { balance: format.number(row.balanceAfter ?? 0) })}</span>
      </p>
    </li>
  );
}

function Row({ row }: { row: LedgerRow }) {
  const t = useTranslations('centerAdmin.wallet.ledger');
  const format = useFormatter();
  const stamp = useStamp();
  return (
    <tr className="border-b border-rule last:border-b-0">
      <td className="num px-4 py-3 whitespace-nowrap text-muted">{stamp(row.createdAt)}</td>
      <td className="px-4 py-3 font-semibold whitespace-nowrap">{t(`kind.${row.type ?? 'MANUAL_ADJUST'}`)}</td>
      <td className="px-4 py-3 text-muted">
        <Detail row={row} />
      </td>
      <td className="px-4 py-3 text-right">
        <Delta value={row.delta ?? 0} />
      </td>
      <td className="num px-4 py-3 text-right font-semibold">{format.number(row.balanceAfter ?? 0)}</td>
      <td className="px-4 py-3">{row.byMoov ? t('moov') : (row.actorName ?? '—')}</td>
    </tr>
  );
}

/** Cột "Chi tiết": lô (link sang chi tiết lô), số thứ tự mã đã huỷ (không bao giờ là chính mã), mã đơn nạp, lý do của Moov. */
function Detail({ row }: { row: LedgerRow }) {
  const t = useTranslations('centerAdmin.wallet.ledger');
  const batch = row.batchLabel ?? t('unlabeled');
  const course = row.courseTitle ? ` · ${row.courseTitle}` : '';
  const batchLink = (text: string) =>
    row.batchId ? (
      <Link href={`/admin/codes/${row.batchId}`} className="text-ink underline-offset-2 hover:underline">
        {text}
      </Link>
    ) : (
      text
    );
  switch (row.type) {
    case 'CODE_ISSUE':
      return (
        <>
          {batchLink(batch)}
          {course}
          {row.quantity ? ` · ${t('codes', { count: row.quantity })}` : ''}
        </>
      );
    case 'CODE_CANCEL_REFUND':
      return (
        <>
          {row.codeSeq ? `${t('codeSeq', { seq: row.codeSeq })} · ` : ''}
          {batchLink(batch)}
          {course}
        </>
      );
    case 'TOPUP':
      // Mã gửi VNPAY là id đơn bỏ gạch: 8 ký tự đầu đủ để đối chiếu với sao kê của cổng.
      return <span className="num">{row.orderId ? t('order', { ref: topupRef(row.orderId) }) : '—'}</span>;
    case 'AI_VOICE':
    case 'AI_VOICE_REFUND':
      return <>{row.courseTitle || '—'}</>;
    case 'AI_PACK':
    case 'STORAGE_PACK':
      return <>{t('packs', { count: row.quantity ?? 1 })}</>;
    default:
      return <>{row.note ?? '—'}</>;
  }
}
