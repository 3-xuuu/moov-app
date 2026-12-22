'use client';

import { useInfiniteQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { signed } from './queries';

type LedgerPage = components['schemas']['LedgerPage'];
type Entry = components['schemas']['EntryView'];

const PAGE_SIZE = 10;
const TYPES = ['TOPUP', 'MANUAL_ADJUST', 'CODE_ISSUE', 'CODE_CANCEL_REFUND', 'AI_REVENUE', 'AI_VOICE', 'AI_VOICE_REFUND', 'AI_PACK', 'STORAGE_PACK'] as const;

/**
 * Sổ credit của trung tâm cho Moov admin (Figma V6-10): khác màn Ví của trung tâm, cột người thao tác có cả tên nhân sự
 * Moov. Mới nhất trước, "Xem thêm" tải tiếp.
 */
export function LedgerPanel({ centerId }: { centerId: string }) {
  const t = useTranslations('moovAdmin.center.ledger');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const ledger = useInfiniteQuery({
    queryKey: ['moov-admin', 'ledger', centerId],
    queryFn: ({ pageParam }) =>
      api.get<LedgerPage>(`/api/moov-admin/centers/${encodeURIComponent(centerId)}/credit-ledger`, { page: pageParam, size: PAGE_SIZE }),
    initialPageParam: 0,
    getNextPageParam: (last) => {
      const page = last.entries?.page ?? 0;
      return (page + 1) * PAGE_SIZE < (last.entries?.total ?? 0) ? page + 1 : undefined;
    },
  });

  const entries = ledger.data?.pages.flatMap((page) => page.entries?.items ?? []) ?? [];
  const total = ledger.data?.pages[0]?.entries?.total ?? 0;

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface" aria-labelledby="center-ledger">
      <h2 id="center-ledger" className="px-5 pt-5 pb-3 text-base font-semibold">
        {t('title')}
      </h2>
      {ledger.isPending ? (
        <p className="px-5 pb-5 text-sm text-muted">{tCommon('loading')}</p>
      ) : ledger.isError ? (
        <div className="flex flex-col items-start gap-3 px-5 pb-5">
          <Notice tone="error">{errorText(ledger.error)}</Notice>
          <Button onClick={() => ledger.refetch()}>{tCommon('retry')}</Button>
        </div>
      ) : entries.length === 0 ? (
        <p className="px-5 pb-5 text-sm text-muted">{t('empty')}</p>
      ) : (
        <>
          <table className="w-full table-fixed border-collapse text-sm">
            <thead>
              <tr className="h-9 bg-raised/60 text-left text-xs text-muted">
                <th scope="col" className="hidden w-[150px] pl-5 font-normal sm:table-cell">{t('when')}</th>
                <th scope="col" className="pl-5 font-normal sm:pl-3">{t('type')}</th>
                <th scope="col" className="w-[104px] pr-5 text-right font-normal sm:w-[84px] sm:pr-0">{t('change')}</th>
                <th scope="col" className="hidden w-[120px] pr-5 text-right font-normal sm:table-cell md:w-[100px] md:pr-0">{t('after')}</th>
                <th scope="col" className="hidden w-[180px] pr-5 pl-6 font-normal md:table-cell">{t('actor')}</th>
              </tr>
            </thead>
            <tbody>
              {entries.map((entry) => (
                <Row key={entry.id} entry={entry} />
              ))}
            </tbody>
          </table>
          {ledger.hasNextPage ? (
            <div className="flex items-center justify-between gap-3 border-t border-rule px-5 py-3">
              <span className="num text-sm text-muted">{t('shown', { shown: entries.length, total })}</span>
              <Button onClick={() => ledger.fetchNextPage()} pending={ledger.isFetchingNextPage}>
                {t('more')}
              </Button>
            </div>
          ) : null}
        </>
      )}
    </section>
  );
}

function Row({ entry }: { entry: Entry }) {
  const t = useTranslations('moovAdmin.center.ledger');
  const format = useFormatter();
  const type = TYPES.find((value) => value === entry.type);
  const delta = entry.delta ?? 0;
  const label =
    type === 'MANUAL_ADJUST'
      ? t(delta >= 0 ? 'manualAdd' : 'manualSubtract', { note: entry.note ?? '' })
      : type
        ? t(`types.${type}`)
        : (entry.type ?? '—');
  // Nạp qua cổng không có người thao tác: ghi tên cổng như Figma.
  const actor = type === 'TOPUP' ? t('gateway') : (entry.actorName ?? '—');
  const when = entry.createdAt
    ? format.dateTime(new Date(entry.createdAt), { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' })
    : '—';
  return (
    <tr className="border-t border-rule align-top">
      <td className="num hidden py-2.5 pl-5 whitespace-nowrap text-muted sm:table-cell">{when}</td>
      <td className="py-2.5 pr-3 pl-5 sm:pl-3">
        <span className="block break-words">{label}</span>
        {/* Điện thoại: thời điểm và người thao tác xuống dòng dưới, không bị bỏ. */}
        <span className="num block text-[13px] text-muted sm:hidden">{when}</span>
        <span className="block text-[13px] text-muted md:hidden">{actor}</span>
      </td>
      <td className={`num py-2.5 pr-5 text-right font-semibold sm:pr-0 ${delta > 0 ? 'text-positive' : delta < 0 ? 'text-negative' : ''}`}>
        {signed(delta, format.number)}
      </td>
      <td className="num hidden py-2.5 pr-5 text-right sm:table-cell md:pr-0">{format.number(entry.balanceAfter ?? 0)}</td>
      <td className="hidden truncate py-2.5 pr-5 pl-6 md:table-cell">{actor}</td>
    </tr>
  );
}
