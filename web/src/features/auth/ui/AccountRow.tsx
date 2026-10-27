'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { SignOutIcon } from '@/shared/ui/icons';
import { MoovMark } from '@/shared/ui/MoovMark';

type StaffProfile = components['schemas']['StaffProfile'];

/** Cuối sidebar: người đang đăng nhập, nút đăng xuất, và dấu Moov App (sản phẩm đứng sau). */
export function AccountRow({ onSignOut }: { onSignOut: () => void }) {
  const tCommon = useTranslations('common');
  const me = useQuery({ queryKey: ['auth', 'me'], queryFn: () => api.get<StaffProfile>('/api/auth/me') });

  return (
    <div className="flex flex-col gap-3">
      <div className="flex items-center gap-2 px-3">
        <span className="min-w-0 flex-1">
          <span className="block truncate text-sm font-medium">{me.data?.fullName ?? '—'}</span>
          <span className="block truncate text-xs text-muted">{me.data?.email ?? ''}</span>
        </span>
        <button
          type="button"
          onClick={onSignOut}
          className="flex size-10 shrink-0 items-center justify-center rounded-[var(--radius-control)] text-muted hover:bg-raised hover:text-ink lg:size-8"
          aria-label={tCommon('signOut')}
          title={tCommon('signOut')}
        >
          <SignOutIcon />
        </button>
      </div>
      <span className="flex items-center gap-1.5 px-3 text-xs text-muted">
        <MoovMark size={14} />
        Moov App
      </span>
    </div>
  );
}
