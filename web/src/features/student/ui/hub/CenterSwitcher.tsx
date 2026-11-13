'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState } from 'react';
import { centerUrl, platformUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { CheckIcon, ChevronDownIcon, ExternalIcon } from './icons';
import { useStudentCenters, type StudentCenter } from './queries';
import { FOCUS } from './styles';

/**
 * Nút trung tâm ở góc trái (V1-01): bấm mở danh sách mọi trung tâm em có khoá (`GET /api/student/centers`). Mỗi trung tâm
 * là một origin riêng (cookie đăng nhập dùng chung tên miền), nên chuyển trung tâm là mở trang của nó, không đổi dữ liệu tại
 * chỗ. Chưa đăng nhập thì chỉ hiện tên, không có menu.
 */
export function CenterSwitcher({ slug, name, logoUrl, signedIn }: { slug: string; name: string; logoUrl: string | null; signedIn: boolean }) {
  const t = useTranslations('student.hub');
  const [open, setOpen] = useState(false);
  const menuId = useId();
  const root = useRef<HTMLDivElement>(null);
  const centers = useStudentCenters(open);

  useEffect(() => {
    if (!open) return;
    const close = (event: Event) => {
      if (event instanceof KeyboardEvent ? event.key === 'Escape' : !root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener('pointerdown', close);
    document.addEventListener('keydown', close);
    return () => {
      document.removeEventListener('pointerdown', close);
      document.removeEventListener('keydown', close);
    };
  }, [open]);

  const brand = (
    <>
      <CenterAvatar name={name} logoUrl={logoUrl} size={40} />
      <span className="flex min-w-0 flex-col text-left">
        <span className="truncate font-display text-[15px] font-bold text-site-ink lg:text-base">{name}</span>
        <span className="hidden text-xs text-site-muted lg:block">{t('runsOnMoov')}</span>
      </span>
    </>
  );

  if (!signedIn) return <div className="flex min-w-0 items-center gap-2.5">{brand}</div>;

  return (
    <div ref={root} className="relative min-w-0 shrink">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={menuId}
        aria-label={t('switchCenter', { center: name })}
        onClick={() => setOpen((value) => !value)}
        className={`flex h-12 max-w-[11rem] items-center gap-2 rounded-2xl border-2 border-site-lift bg-white pr-2 pl-1.5 sm:max-w-[16rem] lg:h-14 lg:max-w-[17.5rem] lg:pr-3 ${FOCUS}`}
      >
        {brand}
        <ChevronDownIcon size={18} className={`shrink-0 text-site-muted transition-transform duration-150 ${open ? 'rotate-180' : ''}`} />
      </button>
      {open ? (
        <div id={menuId} className="absolute top-full left-0 z-40 mt-2 w-[min(20rem,calc(100vw-2rem))] rounded-2xl border-2 border-site-lift bg-white p-2 shadow-[0_12px_32px_rgb(11_37_81/0.16)]">
          <p className="px-2.5 pt-1 pb-2 font-display text-sm font-semibold text-site-muted">{t('yourCenters')}</p>
          {centers.isPending ? <p className="px-2.5 py-2 text-sm text-site-muted">…</p> : null}
          {centers.isError ? <p className="px-2.5 py-2 text-sm text-site-muted">{t('centersError')}</p> : null}
          <ul className="flex flex-col gap-1">
            {(centers.data ?? []).map((center) => (
              <li key={center.slug}>
                <CenterRow center={center} current={center.slug === slug} />
              </li>
            ))}
          </ul>
        </div>
      ) : null}
    </div>
  );
}

function CenterRow({ center, current }: { center: StudentCenter; current: boolean }) {
  const t = useTranslations('student.hub');
  const origin = useOrigin();
  const name = center.appName ?? center.name ?? center.slug ?? '';
  const body = (
    <>
      <CenterAvatar name={name} logoUrl={center.logoUrl} size={36} />
      <span className="flex min-w-0 flex-1 flex-col">
        <span className="truncate font-display text-[15px] font-semibold text-site-ink">{name}</span>
        <span className="text-xs text-site-muted">{t('activeCourses', { count: center.activeCourses ?? 0 })}</span>
      </span>
    </>
  );
  const row = 'flex min-h-14 items-center gap-2.5 rounded-xl px-2.5 py-2';
  if (current) {
    return (
      <div aria-current="true" className={`${row} bg-site-cyan-soft`}>
        {body}
        <CheckIcon size={18} className="text-site-green" />
        <span className="sr-only">{t('currentCenter')}</span>
      </div>
    );
  }
  if (!origin || !center.slug) return <div className={row}>{body}</div>;
  return (
    <a href={centerUrl(platformUrl(origin, ''), center.slug, '/')} className={`${row} hover:bg-site-paper ${FOCUS}`}>
      {body}
      <ExternalIcon size={16} className="text-site-muted" />
    </a>
  );
}
