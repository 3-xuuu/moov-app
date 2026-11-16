'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { useLoginRedirect } from './useLoginRedirect';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { centerUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/* eslint-disable @next/next/no-img-element -- logo từ bucket công khai và ảnh tĩnh, không qua image optimizer (AGENTS.md) */

type MyCenter = components['schemas']['MyCenter'];
type StaffProfile = components['schemas']['StaffProfile'];

const CARD = 'flex flex-col gap-4 rounded-3xl border border-site-line bg-white p-6 shadow-[0_1px_2px_rgba(15,23,42,0.04),0_12px_32px_rgba(15,23,42,0.05)]';
const PILL = 'inline-flex h-7 items-center rounded-full px-3 text-[13px] font-semibold';
const GO = 'mt-auto inline-flex h-12 items-center justify-center gap-2 rounded-[10px] font-display text-[15px] font-extrabold transition-colors focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy';

/** Tên người đang đăng nhập ở góc phải thanh logo (Figma v3). Chưa tải xong hoặc chưa đăng nhập thì để trống. */
export function HeaderUser() {
  const me = useQuery({ queryKey: ['auth', 'me'], queryFn: () => api.get<StaffProfile>('/api/auth/me') });
  const name = me.data?.fullName;
  if (!name) return null;
  return (
    <span className="flex min-w-0 items-center gap-3">
      <span aria-hidden="true" className="grid size-10 shrink-0 place-items-center rounded-full bg-site-orange font-display text-base font-extrabold text-site-night">
        {name.trim().charAt(0).toUpperCase()}
      </span>
      <span className="truncate font-display text-[15px] font-bold text-site-text">{name}</span>
    </span>
  );
}

function Avatar({ name, logoUrl }: { name: string; logoUrl?: string }) {
  if (logoUrl) return <img src={logoUrl} alt="" width={48} height={48} className="size-12 shrink-0 rounded-xl bg-white object-contain" />;
  return (
    <span aria-hidden="true" className="grid size-12 shrink-0 place-items-center rounded-xl bg-site-orange font-display text-xl font-extrabold text-site-night">
      {name.trim().charAt(0).toUpperCase() || '·'}
    </span>
  );
}

/**
 * Sau đăng nhập, khi tài khoản thuộc nhiều trung tâm (hoặc là nhân viên Moov): "Chọn nơi làm việc", mỗi nơi một thẻ (Figma
 * v3). Figma còn hiện số credit và số học sinh trên thẻ trung tâm: `/api/me/centers` chưa trả hai số đó nên thẻ chỉ có
 * vai trò và địa chỉ app.
 */
export function CenterChooser() {
  const t = useTranslations('auth.centers');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const origin = useOrigin();
  const centers = useQuery({ queryKey: ['me', 'centers'], queryFn: () => api.get<MyCenter[]>('/api/me/centers') });
  const me = useQuery({ queryKey: ['auth', 'me'], queryFn: () => api.get<StaffProfile>('/api/auth/me') });
  const isMoovAdmin = me.data?.platformRole === 'MOOV_ADMIN';
  const signedOut = isApiError(centers.error, 'UNAUTHENTICATED') || isApiError(me.error, 'UNAUTHENTICATED');

  // Hết phiên thì về trang đăng nhập, quay lại đây sau khi đăng nhập.
  useLoginRedirect(signedOut, false);

  // Chờ cả hai: thẻ Moov admin (và câu "chưa có trung tâm") phụ thuộc `me`.
  if (centers.isPending || me.isPending || signedOut) return <p className="text-sm text-site-muted">{tCommon('loading')}</p>;
  if (centers.isError || me.isError) {
    return (
      <div className="flex w-full max-w-[480px] flex-col gap-3">
        <Notice tone="error">{errorText(centers.error ?? me.error)}</Notice>
        <Button
          onClick={() => {
            if (centers.isError) void centers.refetch();
            if (me.isError) void me.refetch();
          }}
        >
          {tCommon('retry')}
        </Button>
      </div>
    );
  }
  if (centers.data.length === 0 && !isMoovAdmin) return <p className="max-w-[480px] text-center">{t('empty')}</p>;

  return (
    <section className="w-full max-w-[1040px]">
      <h1 className="font-display text-[32px] leading-[1.15] font-extrabold tracking-[-0.01em] sm:text-[40px]">{t('title')}</h1>
      <p className="mt-3 text-base leading-[1.6] text-site-muted">{isMoovAdmin ? t('subtitleAdmin', { count: centers.data.length }) : t('subtitle', { count: centers.data.length })}</p>
      <ul className="mt-8 grid gap-5 md:grid-cols-2 lg:grid-cols-3">
        {centers.data.map((center) => {
          const owner = center.role === 'OWNER' && center.kind !== 'MOOV';
          const address = origin && center.slug ? centerUrl(origin, center.slug, '').replace(/^https?:\/\//, '') : null;
          return (
            <li key={center.slug} className="flex">
              <div className={`${CARD} w-full ${owner ? 'border-2 border-site-night' : ''}`}>
                <div className="flex items-center gap-4">
                  <Avatar name={center.name ?? ''} logoUrl={center.logoUrl} />
                  <div className="min-w-0">
                    <h2 className="font-display text-xl leading-[1.25] font-extrabold break-words">{center.name}</h2>
                    {address ? <p className="truncate font-mono text-[13px] text-site-muted">{address}</p> : null}
                  </div>
                </div>
                <ul className="flex flex-wrap gap-2">
                  {center.kind === 'MOOV' ? (
                    <li className={`${PILL} bg-[#eef1f8] text-site-text-2`}>{t('library')}</li>
                  ) : (
                    <li className={`${PILL} ${owner ? 'bg-[#fff0e0] text-[#8a4a10]' : 'bg-[#eaf1fb] text-site-navy'}`}>{owner ? t('owner') : t('teacher')}</li>
                  )}
                </ul>
                <a href={origin && center.slug ? centerUrl(origin, center.slug, '/admin') : undefined} className={`${GO} ${owner ? 'bg-site-night text-white hover:bg-black' : 'border-2 border-site-line-2 bg-white text-site-text hover:border-site-night'}`}>
                  {owner ? t('enterAdmin') : t('enterStudio')}
                  <ArrowRightIcon size={18} stroke={2.4} />
                </a>
              </div>
            </li>
          );
        })}
        {isMoovAdmin ? (
          <li className="flex">
            <div className={`${CARD} w-full bg-[#f6f4ff]`}>
              <div className="flex items-center gap-4">
                <span className="grid size-12 shrink-0 place-items-center rounded-xl bg-white">
                  <img src="/icon-192.png" alt="" width={32} height={32} className="size-8 rounded-md object-contain" />
                </span>
                <div className="min-w-0">
                  <h2 className="font-display text-xl leading-[1.25] font-extrabold">{t('moovAdmin')}</h2>
                  <p className="truncate font-mono text-[13px] text-site-muted">{origin ? `${new URL(origin).host}/moov-admin` : ''}</p>
                </div>
              </div>
              <ul className="flex flex-wrap gap-2">
                <li className={`${PILL} bg-[#e6e1fb] text-[#3d2f8f]`}>{t('platformAdmin')}</li>
              </ul>
              <a href="/moov-admin" className={`${GO} border-2 border-site-line-2 bg-white text-site-text hover:border-site-night`}>
                {t('enterMoovAdmin')}
                <ArrowRightIcon size={18} stroke={2.4} />
              </a>
            </div>
          </li>
        ) : null}
      </ul>
    </section>
  );
}
