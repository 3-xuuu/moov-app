'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useOrigin } from '@/shared/useOrigin';
import { useAdminSession } from './AdminContext';
import { OverviewStats } from './OverviewStats';

type Branding = components['schemas']['BrandingResponse'];
type MemberPage = components['schemas']['PageResponseMember'];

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
    <div className="max-w-[1120px]">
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
        {session.role === 'OWNER' ? <SetupChecklist /> : null}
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

/** Các bước thiết lập đang làm được, với tiến độ thật. Bước mới (khoá học, mã) thêm khi tính năng có. */
function SetupChecklist() {
  const t = useTranslations('centerAdmin.overview');
  const branding = useQuery({ queryKey: ['admin', 'branding'], queryFn: () => api.get<Branding>('/api/admin/branding') });
  // Khoá con của ['admin', 'members']: mời hay gỡ giáo viên ở màn Giáo viên làm mới cả con số này.
  const members = useQuery({
    queryKey: ['admin', 'members', 'summary'],
    queryFn: () => api.get<MemberPage>('/api/admin/members', { page: 0, size: 100 }),
  });
  const teachers = (members.data?.items ?? []).filter((m) => m.role === 'TEACHER' && m.status !== 'DISABLED').length;

  const steps = [
    {
      key: 'branding',
      done: Boolean(branding.data?.logoUrl),
      title: t('steps.branding.title'),
      status: branding.data?.logoUrl ? t('steps.branding.done') : t('steps.branding.todo'),
      href: '/admin/branding',
      action: t('steps.branding.action'),
    },
    {
      key: 'teachers',
      done: teachers > 0,
      title: t('steps.teachers.title'),
      status: teachers > 0 ? t('steps.teachers.done', { count: teachers }) : t('steps.teachers.todo'),
      href: '/admin/teachers',
      action: t('steps.teachers.action'),
    },
  ];
  const loaded = branding.isSuccess && members.isSuccess;
  const doneCount = steps.filter((s) => s.done).length;
  // Đã xong hết thì thẻ này hết việc, nhường chỗ cho số liệu (Figma V5-01 không có nó).
  if (loaded && doneCount === steps.length) return null;

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex items-baseline justify-between gap-4">
        <h2 className="text-base font-semibold">{t('setupTitle')}</h2>
        {loaded ? <span className="num text-sm text-muted">{t('setupProgress', { done: doneCount, total: steps.length })}</span> : null}
      </div>
      {/* Thanh tiến độ đúng tỉ lệ; 0 bước thì không có vạch nào. */}
      <div className="mt-3 h-1.5 overflow-hidden rounded-full bg-accent-track" aria-hidden="true">
        <div className="h-full rounded-full bg-accent transition-[width] duration-300" style={{ width: loaded ? `${(doneCount / steps.length) * 100}%` : '0%' }} />
      </div>
      <ul className="mt-2 divide-y divide-rule">
        {steps.map((step) => (
          <li key={step.key} className="flex items-center gap-3 py-3">
            <span
              aria-hidden="true"
              className={`flex size-5 shrink-0 items-center justify-center rounded-full text-[11px] font-bold ${
                step.done ? 'bg-accent text-white' : 'border-[1.5px] border-control'
              }`}
            >
              {step.done ? '✓' : ''}
            </span>
            <span className="min-w-0 flex-1">
              <span className="block font-medium">{step.title}</span>
              <span className="block text-[13px] text-muted">{loaded ? step.status : '…'}</span>
            </span>
            <Link href={step.href} className="shrink-0 text-sm font-medium text-accent-ink hover:underline">
              {step.action}
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
