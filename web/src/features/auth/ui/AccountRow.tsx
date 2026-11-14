'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { initials } from '@/shared/initials';
import { SignOutIcon } from '@/shared/ui/icons';

type StaffProfile = components['schemas']['StaffProfile'];

/** Cuối sidebar navy (V5-01): người đang đăng nhập (chữ đầu trên nền cam, tên, `subtitle` hoặc email) và nút đăng xuất. */
export function AccountRow({ onSignOut, subtitle }: { onSignOut: () => void; subtitle?: string }) {
  const tCommon = useTranslations('common');
  const me = useQuery({ queryKey: ['auth', 'me'], queryFn: () => api.get<StaffProfile>('/api/auth/me') });
  const name = me.data?.fullName ?? '';

  return (
    <div className="flex items-center gap-2.5 px-1.5 py-1">
      <span aria-hidden="true" className="grid size-[34px] shrink-0 place-items-center rounded-full bg-site-orange text-xs font-bold text-site-night">
        {initials(name, 'last')}
      </span>
      <span className="min-w-0 flex-1">
        <span className="block truncate text-[13px] font-semibold text-white">{name || '—'}</span>
        <span className="block truncate text-xs text-site-night-muted">{subtitle ?? me.data?.email ?? ''}</span>
      </span>
      <button
        type="button"
        onClick={onSignOut}
        className="flex size-10 shrink-0 items-center justify-center rounded-lg text-site-night-text hover:bg-white/8 hover:text-white focus-visible:outline-2 focus-visible:outline-white lg:size-8"
        aria-label={tCommon('signOut')}
        title={tCommon('signOut')}
      >
        <SignOutIcon />
      </button>
    </div>
  );
}
