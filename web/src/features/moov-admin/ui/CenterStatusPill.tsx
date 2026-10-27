import { useTranslations } from 'next-intl';
import { StatusPill } from '@/shared/ui/StatusPill';

export type CenterStatus = 'ACTIVE' | 'SUSPENDED' | 'CLOSED';

export function isCenterStatus(value: string | undefined): value is CenterStatus {
  return value === 'ACTIVE' || value === 'SUSPENDED' || value === 'CLOSED';
}

/** Hoạt động: xanh; tạm ngưng: vàng (cần xử lý); đã đóng: xám. */
export function CenterStatusPill({ status }: { status: string | undefined }) {
  const t = useTranslations('moovAdmin.status');
  if (!isCenterStatus(status)) return <span className="text-muted">—</span>;
  const tone = status === 'ACTIVE' ? 'positive' : status === 'SUSPENDED' ? 'warning' : 'neutral';
  return <StatusPill tone={tone}>{t(status)}</StatusPill>;
}
