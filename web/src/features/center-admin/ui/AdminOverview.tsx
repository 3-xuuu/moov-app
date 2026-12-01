'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useLocalFlag } from '@/shared/useLocalFlag';
import { useOrigin } from '@/shared/useOrigin';
import { useAdminSession } from './AdminContext';
import { OverviewStats } from './OverviewStats';

/**
 * Tổng quan khu quản trị. Câu hỏi của màn hình: app của trung tâm đã sẵn sàng cho học sinh chưa, việc gì làm tiếp. Mã,
 * khoá học và học sinh thêm vào đây khi có (tuần 2 trở đi).
 */
export function AdminOverview() {
  const t = useTranslations('centerAdmin.overview');
  const tRole = useTranslations('centerAdmin.role');
  const session = useAdminSession();
  // App học sinh nằm ở gốc của chính host này.
  const origin = useOrigin();

  return (
    <div>
      {/* Trung tâm MOOV (kho giáo trình) không có mã, học sinh hay credit: chỉ giữ tiêu đề và thiết lập. */}
      {session.isMoov ? (
        <>
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{session.name}</h1>
          <p className="mt-1 text-sm text-muted">{t('subtitle', { role: tRole(session.role) })}</p>
        </>
      ) : (
        <OverviewStats />
      )}
      <div className="mt-4 grid items-start gap-4 lg:grid-cols-[minmax(0,1fr)_340px]">
        {/* Trung tâm MOOV không có credit, mã hay mẫu khoá học: thẻ "Bắt đầu" không áp dụng (các bước nạp và tạo lô không bao giờ xong). */}
        {session.role === 'OWNER' && !session.isMoov ? <SetupChecklist /> : null}
        <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
          <h2 className="text-sm text-muted">{t('address')}</h2>
          {origin ? (
            <a href={origin} target="_blank" rel="noopener" className="mt-1 block text-lg font-semibold text-accent-ink hover:underline">
              {/* Địa chỉ dài thì xuống dòng sau dấu chấm, không cắt giữa chữ. */}
              {new URL(origin).host.split('.').map((part, i) => (
                <span key={`${i}-${part}`}>
                  {i > 0 ? '.' : null}
                  {i > 0 ? <wbr /> : null}
                  {part}
                </span>
              ))}
            </a>
          ) : (
            <p className="mt-1 text-lg font-semibold">{session.slug}</p>
          )}
          <p className="mt-2 text-sm text-muted">{t('addressHint')}</p>
        </section>
      </div>
    </div>
  );
}

type CenterOverview = components['schemas']['CenterOverview'];

/**
 * Thẻ "Bắt đầu" cho trung tâm mới (C2): các bước từ lúc có khoá tới lúc phát mã, tự đánh dấu xong theo dữ liệu thật (`onboarding` của `/api/admin/overview`). Bước "chia sẻ link
 * app" api không biết nên chỉ nhớ ở máy này (bấm "Mở link app" là đánh dấu). Thẻ ẩn khi xong hết hoặc khi bấm Ẩn (cũng nhớ ở máy). Chỉ OWNER thấy (nạp credit là việc của chủ trung tâm).
 * Chưa có frame Figma (plan mục 4.7).
 */
function SetupChecklist() {
  const t = useTranslations('centerAdmin.overview');
  const session = useAdminSession();
  const origin = useOrigin();
  const overview = useQuery({ queryKey: ['admin', 'overview'], queryFn: () => api.get<CenterOverview>('/api/admin/overview') });
  const [shared, setShared] = useLocalFlag(`moov.onboarding.shared.${session.slug}`);
  const [hidden, setHidden] = useLocalFlag(`moov.onboarding.hidden.${session.slug}`);
  const onboarding = overview.data?.onboarding;
  // Chưa tải xong thì chưa vẽ gì (không nháy một thẻ rỗng rồi biến mất ở trung tâm đã xong hết).
  if (!onboarding || hidden) return null;

  const steps = [
    { key: 'course', done: Boolean(onboarding.hasCourse), href: '/admin/templates' },
    { key: 'publish', done: Boolean(onboarding.published), href: '/admin/courses' },
    { key: 'logo', done: Boolean(onboarding.hasLogo), href: '/admin/branding' },
    { key: 'funded', done: Boolean(onboarding.funded), href: '/admin/wallet' },
    { key: 'batch', done: Boolean(onboarding.hasBatch), href: '/admin/codes' },
    { key: 'share', done: shared, href: origin ?? '/', external: true },
  ];
  const doneCount = steps.filter((step) => step.done).length;
  if (doneCount === steps.length) return null;

  return (
    <section aria-labelledby="getting-started" className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex items-baseline justify-between gap-4">
        <h2 id="getting-started" className="text-base font-semibold">
          {t('start.title')}
        </h2>
        <span className="flex items-center gap-3">
          <span className="num text-sm text-muted">{t('setupProgress', { done: doneCount, total: steps.length })}</span>
          <button type="button" onClick={() => setHidden(true)} className="min-h-11 text-sm font-medium text-muted hover:text-ink focus-visible:outline-2 focus-visible:outline-accent">
            {t('start.hide')}
          </button>
        </span>
      </div>
      <div className="mt-3 h-1.5 overflow-hidden rounded-full bg-accent-track" aria-hidden="true">
        <div className="h-full rounded-full bg-accent transition-[width] duration-300" style={{ width: `${(doneCount / steps.length) * 100}%` }} />
      </div>
      <ul className="mt-2 divide-y divide-rule">
        {steps.map((step) => (
          <li key={step.key} className="flex items-center gap-3 py-3">
            <span aria-hidden="true" className={`flex size-5 shrink-0 items-center justify-center rounded-full text-[11px] font-bold ${step.done ? 'bg-accent text-white' : 'border-[1.5px] border-control'}`}>
              {step.done ? '✓' : ''}
            </span>
            <span className="min-w-0 flex-1">
              <span className="block font-medium">{t(`start.steps.${step.key}.title`)}</span>
              <span className="block text-[13px] text-muted">{t(`start.steps.${step.key}.${step.done ? 'done' : 'todo'}`)}</span>
            </span>
            {step.external ? (
              <a href={step.href} target="_blank" rel="noopener" onClick={() => setShared(true)} className="shrink-0 text-sm font-medium text-accent-ink hover:underline">
                {t(`start.steps.${step.key}.action`)}
              </a>
            ) : (
              <Link href={step.href} className="shrink-0 text-sm font-medium text-accent-ink hover:underline">
                {t(`start.steps.${step.key}.action`)}
              </Link>
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}
