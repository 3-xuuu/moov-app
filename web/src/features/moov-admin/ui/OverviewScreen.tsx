'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { centerHost } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { Button } from '@/shared/ui/Button';
import { ChevronRightIcon, HomeIcon, ReceiptIcon, StudentIcon, TicketIcon, WalletIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Overview = components['schemas']['Overview'];
type TopupMonth = components['schemas']['TopupMonth'];
type WatchItem = components['schemas']['MinTopupWatchItem'];

const CARD = 'rounded-[var(--radius-card)] border border-border bg-surface';

/**
 * Tổng quan nền tảng (Figma V6-08). Câu hỏi của màn hình: nền tảng đang lớn thế nào, tiền vào ra sao, và trung tâm nào
 * sắp bị khoá nút Tạo mã. Khác Figma: không có doanh thu AI (GĐ2) và "Xuất báo cáo" (api chưa có); số tiền là VND.
 */
export function OverviewScreen() {
  const t = useTranslations('moovAdmin.overview');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const overview = useQuery({
    queryKey: ['moov-admin', 'overview'],
    queryFn: () => api.get<Overview>('/api/moov-admin/overview'),
    // Mỗi lần đọc api quét mọi trung tâm ACTIVE (danh sách sắp quá hạn): không đọc lại mỗi lần quay lại tab.
    staleTime: 60_000,
  });
  const month = parseMonth(overview.data?.month);

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 text-sm text-muted">{month ? t('subtitle', { month: month.month, year: month.year }) : t('subtitleShort')}</p>

      <div className="mt-6">
        {overview.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : overview.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(overview.error)}</Notice>
            <Button onClick={() => overview.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (
          <OverviewBody data={overview.data} />
        )}
      </div>
    </>
  );
}

function OverviewBody({ data }: { data: Overview }) {
  const t = useTranslations('moovAdmin.overview');
  const format = useFormatter();
  const centers = data.centers;
  const codes = data.codes;
  const students = data.students;
  const months = data.topups?.months ?? [];
  const current = months.at(-1);
  const previous = months.at(-2);
  const currentMonth = parseMonth(current?.month);
  const previousMonth = parseMonth(previous?.month);

  return (
    <div className="flex flex-col gap-4">
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Kpi icon={<HomeIcon />} label={t('kpi.centers')} value={format.number(centers?.active ?? 0)}>
          {t('kpi.centersSub', { exempt: centers?.exempt ?? 0, suspended: centers?.suspended ?? 0 })}
        </Kpi>
        <Kpi icon={<TicketIcon />} label={t('kpi.codes')} value={format.number(codes?.created ?? 0)}>
          <Growth value={codes?.createdThisMonth ?? 0}>
            {t('kpi.codesSub', { count: format.number(codes?.createdThisMonth ?? 0), month: currentMonth?.month ?? 0 })}
          </Growth>
        </Kpi>
        <Kpi icon={<StudentIcon />} label={t('kpi.students')} value={format.number(students?.learning ?? 0)}>
          <Growth value={students?.newLast7Days ?? 0}>{t('kpi.studentsSub', { count: format.number(students?.newLast7Days ?? 0) })}</Growth>
        </Kpi>
        <Kpi
          icon={<WalletIcon />}
          label={t('kpi.topups', { month: currentMonth?.month ?? 0 })}
          value={[
            format.number(current?.amountVnd ?? 0, { style: 'currency', currency: 'VND' }),
            // Đơn PayPal tính bằng USD (cent): không cộng lẫn với VND, hiện thêm khi có.
            (current?.amountUsdCents ?? 0) > 0 ? format.number((current?.amountUsdCents ?? 0) / 100, { style: 'currency', currency: 'USD' }) : null,
          ]
            .filter(Boolean)
            .join(' + ')}
        >
          <TopupChange current={current?.amountVnd ?? 0} previous={previous?.amountVnd ?? 0} previousMonth={previousMonth?.month ?? 0} />
          {(current?.amountUsdCents ?? 0) > 0 || (previous?.amountUsdCents ?? 0) > 0 ? <> · {t('kpi.topupsVndOnly')}</> : null}
        </Kpi>
      </div>

      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_320px]">
        <TopupChart months={months} />
        <PendingCard pending={data.topups?.pending ?? 0} />
      </div>

      <WatchCard watch={data.minTopup} />
    </div>
  );
}

function Kpi({ icon, label, value, children }: { icon: ReactNode; label: string; value: string; children: ReactNode }) {
  return (
    <section className={`${CARD} p-5`}>
      <h2 className="flex items-center gap-2.5 text-sm text-muted">
        <span className="grid size-7 flex-none place-items-center rounded-[6px] bg-accent-soft text-accent-ink">{icon}</span>
        {label}
      </h2>
      <p className="num mt-3 text-[28px] leading-9 font-bold tracking-[-0.01em]">{value}</p>
      <p className="mt-1 text-[13px] text-muted">{children}</p>
    </section>
  );
}

/** Dòng tăng thêm (+N) màu xanh như Figma; dấu + nằm trong chữ nên màu chỉ nhấn thêm. */
function Growth({ value, children }: { value: number; children: ReactNode }) {
  return <span className={value > 0 ? 'text-positive' : undefined}>{children}</span>;
}

/** Dấu nằm trong chữ (+15%, −8%), màu chỉ nhấn thêm. Tháng trước không có đơn thì không tính phần trăm. */
function TopupChange({ current, previous, previousMonth }: { current: number; previous: number; previousMonth: number }) {
  const t = useTranslations('moovAdmin.overview.kpi');
  if (previous <= 0) return <>{t('topupsNoPrevious', { month: previousMonth })}</>;
  const change = Math.round(((current - previous) / previous) * 100);
  const sign = change > 0 ? '+' : change < 0 ? '−' : '±';
  return (
    <span className={change > 0 ? 'text-positive' : change < 0 ? 'text-negative' : undefined}>
      {t('topupsChange', { change: `${sign}${Math.abs(change)}`, month: previousMonth })}
    </span>
  );
}

/**
 * Cột tiền nạp 6 tháng, tháng này màu cam (Figma). Mỗi cột có nhãn số ngay trên đầu (không cần hover), và một bảng ẩn
 * cho trình đọc màn hình đọc đủ số.
 */
function TopupChart({ months }: { months: TopupMonth[] }) {
  const t = useTranslations('moovAdmin.overview');
  const format = useFormatter();
  const max = Math.max(1, ...months.map((m) => m.amountVnd ?? 0));
  const compact = (value: number) => format.number(value, { notation: 'compact', maximumFractionDigits: 1 });

  return (
    <section className={`${CARD} p-5`} aria-labelledby="topup-chart">
      <h2 id="topup-chart" className="text-base font-semibold">
        {t('chart.title')}
      </h2>
      <p className="mt-0.5 text-[13px] text-muted">{t('chart.hint')}</p>
      <div aria-hidden="true" className="mt-5 flex h-[200px] items-end gap-3 border-b border-rule sm:gap-5">
        {months.map((m, i) => {
          const amount = m.amountVnd ?? 0;
          const current = i === months.length - 1;
          return (
            <div key={m.month} className="flex h-full min-w-0 flex-1 flex-col items-center justify-end gap-1.5">
              <span className="num text-xs text-muted">{amount > 0 ? compact(amount) : '0'}</span>
              <span
                className={`w-full max-w-12 rounded-t-[4px] ${current ? 'bg-site-orange' : 'bg-accent'}`}
                style={{ height: amount > 0 ? `max(${(amount / max) * 85}%, 3px)` : '1px' }}
              />
            </div>
          );
        })}
      </div>
      <div aria-hidden="true" className="mt-2 flex gap-3 sm:gap-5">
        {months.map((m) => (
          <span key={m.month} className="min-w-0 flex-1 text-center text-xs text-muted">
            {t('monthShort', { month: parseMonth(m.month)?.month ?? 0 })}
          </span>
        ))}
      </div>
      <table className="sr-only">
        <caption>{t('chart.title')}</caption>
        <thead>
          <tr>
            <th scope="col">{t('chart.month')}</th>
            <th scope="col">{t('chart.amount')}</th>
            <th scope="col">{t('chart.amountUsd')}</th>
            <th scope="col">{t('chart.credits')}</th>
            <th scope="col">{t('chart.orders')}</th>
          </tr>
        </thead>
        <tbody>
          {months.map((m) => {
            const parsed = parseMonth(m.month);
            return (
              <tr key={m.month}>
                <th scope="row">{parsed ? t('monthLong', { month: parsed.month, year: parsed.year }) : m.month}</th>
                <td>{format.number(m.amountVnd ?? 0, { style: 'currency', currency: 'VND' })}</td>
                <td>{format.number((m.amountUsdCents ?? 0) / 100, { style: 'currency', currency: 'USD' })}</td>
                <td>{format.number(m.credits ?? 0)}</td>
                <td>{format.number(m.orders ?? 0)}</td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </section>
  );
}

/** Thay khối doanh thu AI (GĐ2) của Figma: đơn chưa có kết quả là việc Moov admin có thể phải làm tay. */
function PendingCard({ pending }: { pending: number }) {
  const t = useTranslations('moovAdmin.overview.pending');
  const format = useFormatter();
  return (
    <section className={`${CARD} flex flex-col p-5`} aria-labelledby="pending-orders">
      <h2 id="pending-orders" className="flex items-center gap-2.5 text-base font-semibold">
        <span className="grid size-7 flex-none place-items-center rounded-[6px] bg-accent-soft text-accent-ink">
          <ReceiptIcon />
        </span>
        {t('title')}
      </h2>
      <p className="num mt-4 text-[28px] leading-9 font-bold">{format.number(pending)}</p>
      <p className="mt-1 text-sm text-muted">{pending > 0 ? t('hint') : t('none')}</p>
      <Link
        href={pending > 0 ? '/moov-admin/topups?status=PENDING' : '/moov-admin/topups'}
        className="mt-auto inline-flex items-center gap-1 self-start pt-4 text-sm font-medium text-accent-ink hover:underline"
      >
        {pending > 0 ? t('open') : t('all')}
        <ChevronRightIcon />
      </Link>
    </section>
  );
}

function WatchCard({ watch }: { watch: Overview['minTopup'] }) {
  const t = useTranslations('moovAdmin.overview.watch');
  const format = useFormatter();
  const origin = useOrigin();
  const items = watch?.items ?? [];
  const more = (watch?.total ?? 0) - items.length;

  return (
    <section className={CARD} aria-labelledby="min-topup-watch">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 px-5 pt-5 pb-3">
        <h2 id="min-topup-watch" className="text-base font-semibold">
          {t('title')}
        </h2>
        <p className="text-[13px] text-muted">{t('rule', { days: watch?.graceDays ?? 0 })}</p>
      </div>
      {items.length === 0 ? (
        <p className="px-5 pb-5 text-sm text-muted">{t('empty')}</p>
      ) : (
        <ul>
          {items.map((item) => (
            <WatchRow key={item.centerId} item={item} host={centerHost(origin, item.slug)} />
          ))}
        </ul>
      )}
      {more > 0 ? <p className="border-t border-rule px-5 py-3 text-[13px] text-muted">{t('more', { count: format.number(more) })}</p> : null}
    </section>
  );
}

function WatchRow({ item, host }: { item: WatchItem; host: string }) {
  const t = useTranslations('moovAdmin.overview.watch');
  const format = useFormatter();
  const days = item.daysLeft ?? 0;
  return (
    <li className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-1.5 border-t border-rule px-5 py-3 sm:grid-cols-[minmax(0,1fr)_130px_minmax(0,220px)_auto]">
      <div className="min-w-0">
        <p className="truncate text-sm font-medium">{item.name}</p>
        <p className="truncate text-[13px] text-muted">{host}</p>
      </div>
      <span className="col-start-1 row-start-2 sm:col-start-auto sm:row-start-auto">
        {item.overdue ? (
          <StatusPill tone="negative">{t('overdue', { days: Math.abs(days) })}</StatusPill>
        ) : (
          <StatusPill tone="warning">{t('left', { days })}</StatusPill>
        )}
      </span>
      <span className="num col-start-1 row-start-3 text-[13px] text-muted sm:col-start-auto sm:row-start-auto">
        {t('shortfall', { credits: format.number(item.shortfall ?? 0) })}
        {item.blocked ? ` · ${t('blocked')}` : ''}
      </span>
      <Link
        href={`/moov-admin/centers/${item.centerId}`}
        aria-label={t('openLabel', { name: item.name ?? '' })}
        className="col-start-2 row-span-3 row-start-1 inline-flex items-center gap-1 text-sm font-medium text-accent-ink hover:underline sm:col-start-auto sm:row-span-1 sm:row-start-auto"
      >
        {t('open')}
        <ChevronRightIcon />
      </Link>
    </li>
  );
}

/** "2026-11" ra tháng và năm (số), không qua Date: không lệch múi giờ. */
function parseMonth(value: string | undefined): { month: number; year: number } | null {
  const match = value ? /^(\d{4})-(\d{2})$/.exec(value) : null;
  return match ? { year: Number(match[1]), month: Number(match[2]) } : null;
}
