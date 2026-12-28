'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import { useOrigin } from '@/shared/useOrigin';
import { BTN_ORANGE } from '../hub/styles';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { ArenaHud, ArenaPanel, ArenaShell } from './ArenaShell';
import { useReferrals } from './arena';
import { CopyShare } from './ShareButtons';

/**
 * Rủ bạn cùng học (Figma V2-18, nửa phải). Link `<trung tâm>/moi/<mã>` ghi mã vào cookie rồi đưa bạn tới trang kích hoạt; khi bạn học xong bài đầu
 * tiên, cả hai nhận năng lượng. Khác frame: api chỉ có hai trạng thái (chờ bạn học bài đầu tiên, đã học), không có "Đã mở link" hay "Đang chờ kích hoạt mã".
 */
export function ReferScreen() {
  const t = useTranslations('student.refer');
  const tArena = useTranslations('student.arena');
  const format = useFormatter();
  const me = useStudentMe();
  const referrals = useReferrals();
  const origin = useOrigin();
  const hud = <ArenaHud backHref="/me" title={t('title')} />;

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <ArenaShell>
        {hud}
        <main className="mx-auto w-full max-w-md px-4 py-10 text-center">
          <ArenaPanel>
            <p className="text-base">{t('signedOut')}</p>
            <a href="/" className={`${BTN_ORANGE} mt-4`}>
              {tArena('signIn')}
            </a>
          </ArenaPanel>
        </main>
      </ArenaShell>
    );
  }
  if (referrals.isPending) {
    return (
      <ArenaShell>
        {hud}
        <main aria-busy="true" className="mx-auto w-full max-w-2xl px-4 py-6 sm:px-7">
          <div className="h-72 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-white/10 motion-reduce:animate-none" />
        </main>
      </ArenaShell>
    );
  }
  if (referrals.isError || !referrals.data) {
    return (
      <ArenaShell>
        {hud}
        <main className="mx-auto w-full max-w-xl px-4 py-8">
          <div className="rounded-2xl bg-white p-3 text-site-ink">
            <StudentError error={referrals.error} onResolved={() => void referrals.refetch()} onRetry={() => void referrals.refetch()} />
          </div>
        </main>
      </ArenaShell>
    );
  }

  const data = referrals.data;
  const invited = data.invited ?? [];
  const link = origin && data.code ? `${origin}/moi/${data.code}` : '';
  const energy = data.energyPerInvite ?? 0;

  return (
    <ArenaShell>
      {hud}
      <main className="mx-auto w-full max-w-2xl flex-1 px-4 py-5 sm:px-7 lg:py-8">
        <ArenaPanel className="flex flex-col gap-5">
          <div className="flex items-end gap-3">
            <div className="min-w-0 flex-1">
              <h2 className="font-display text-xl font-bold">{t('title')}</h2>
              <p className="mt-1 text-[15px] text-white/85">{t('text')}</p>
            </div>
            <img src="/site/mascot-wave.webp" alt="" width={100} height={100} className="size-20 shrink-0 object-contain sm:size-24" />
          </div>
          {energy > 0 ? (
            <p className="flex items-center gap-3 rounded-2xl bg-site-reward-light/20 px-4 py-3 font-display text-lg font-bold text-site-reward-light">
              <img src="/site/icon-energy.webp" alt="" width={36} height={36} className="size-9 shrink-0" />
              {t('reward', { energy: format.number(energy) })}
            </p>
          ) : null}
          <div>
            <p className="font-display text-sm font-semibold text-site-night-text">{t('linkLabel')}</p>
            <p className="num mt-2 min-h-12 rounded-xl bg-white px-4 py-3 text-[15px] break-all text-site-ink">{link.replace(/^https?:\/\//, '')}</p>
            {link ? (
              <div className="mt-3">
                <CopyShare copyText={link} shareText={t('shareText')} shareUrl={link} copyLabel={t('copy')} copiedLabel={t('copied')} shareLabel={t('share')} />
              </div>
            ) : null}
            <p className="mt-2 text-sm text-site-night-text">{t('usage', { used: data.usedThisMonth ?? 0, max: data.maxPerMonth ?? 0 })}</p>
          </div>
          <div>
            <h3 className="mb-2 font-display text-base font-bold">{t('invitedTitle', { count: invited.length })}</h3>
            {invited.length === 0 ? (
              <p className="text-[15px] text-white/85">{t('empty')}</p>
            ) : (
              <ul className="flex flex-col gap-2">
                {invited.map((friend, index) => (
                  <li key={`${friend.createdAt ?? index}-${friend.nickname ?? index}`} className="flex items-center gap-3 rounded-xl bg-white/10 px-3 py-2">
                    <span aria-hidden="true" className="grid size-9 shrink-0 place-items-center rounded-full bg-site-green font-display text-sm font-bold text-white">
                      {friend.nickname ? Array.from(friend.nickname)[0]?.toUpperCase() : '?'}
                    </span>
                    <span className="min-w-0 flex-1">
                      <span className="block truncate font-display text-[15px] font-semibold">{friend.nickname ?? t('unnamed')}</span>
                      <span className={`block text-sm ${friend.status === 'COMPLETED' ? 'text-site-reward-light' : 'text-site-night-text'}`}>
                        {friend.status === 'COMPLETED' ? t('status.COMPLETED') : t('status.PENDING')}
                      </span>
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </ArenaPanel>
      </main>
    </ArenaShell>
  );
}
