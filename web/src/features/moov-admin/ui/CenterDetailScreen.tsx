'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { centerHost, centerUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { SECONDARY_BUTTON, BUTTON_BASE } from '@/shared/ui/Button';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CenterStatusPill, isCenterStatus } from './CenterStatusPill';
import { ContentPanel } from './center/ContentPanel';
import { CreditPanel } from './center/CreditPanel';
import { DirectoryPanel } from './center/DirectoryPanel';
import { LedgerPanel } from './center/LedgerPanel';
import { StatePanel } from './center/StatePanel';
import { centerKey, useCenterWallet } from './center/queries';

type Summary = components['schemas']['Summary'];

/**
 * Một trung tâm (Figma V6-10). Câu hỏi của màn hình: trung tâm này còn bao nhiêu credit, tiền vào ra thế nào, đang ở
 * trạng thái nào; và khi cần thì Moov can thiệp (cộng trừ credit, khoá, miễn mức nạp, gỡ nội dung, gỡ khỏi danh bạ).
 * Khác Figma: dòng phụ không có chủ, số học sinh, số giáo viên (api chưa có); có thêm khối Nội dung và Danh bạ.
 */
export function CenterDetailScreen({ centerId }: { centerId: string }) {
  const t = useTranslations('moovAdmin.center');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const origin = useOrigin();
  const center = useQuery({
    queryKey: centerKey(centerId),
    queryFn: () => api.get<Summary>(`/api/moov-admin/centers/${encodeURIComponent(centerId)}`),
  });
  const wallet = useCenterWallet(centerId);

  if (center.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (center.isError) {
    return (
      <div className="flex max-w-[420px] flex-col items-start gap-3">
        <BackLink />
        <Notice tone="error">{errorText(center.error)}</Notice>
      </div>
    );
  }

  const data = center.data;
  const name = data.name ?? '';
  return (
    <>
      <BackLink />
      <div className="mt-3 flex max-w-[1120px] flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="flex min-w-0 items-start gap-4">
          <CenterAvatar name={name} size={48} />
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-2.5">
              <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{name}</h1>
              <CenterStatusPill status={data.status} />
              {wallet.data?.minTopup?.exempt ? <StatusPill tone="accent">{t('exemptTag')}</StatusPill> : null}
            </div>
            <p className="mt-1 text-sm break-words text-muted">
              {centerHost(origin, data.slug)}
              {data.createdAt ? ` · ${t('registered', { date: format.dateTime(new Date(data.createdAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) })}` : ''}
            </p>
          </div>
        </div>
        {origin && data.slug ? (
          <a href={centerUrl(origin, data.slug, '/admin')} className={`${BUTTON_BASE} ${SECONDARY_BUTTON}`}>
            {t('openAdmin')}
          </a>
        ) : null}
      </div>

      <div className="mt-6 flex max-w-[1120px] flex-col gap-6">
        <div className="grid items-start gap-6 lg:grid-cols-2">
          <CreditPanel centerId={centerId} balance={data.creditBalance ?? 0} />
          <StatePanel centerId={centerId} current={isCenterStatus(data.status) ? data.status : undefined} wallet={wallet} />
        </div>
        <LedgerPanel centerId={centerId} />
        <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_340px]">
          <ContentPanel centerId={centerId} />
          <DirectoryPanel centerId={centerId} />
        </div>
      </div>
    </>
  );
}

function BackLink() {
  const t = useTranslations('moovAdmin.center');
  return (
    <Link href="/moov-admin/centers" className="text-sm text-muted hover:text-ink">
      ← {t('back')}
    </Link>
  );
}
