'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import type { ComponentType } from 'react';
import { locales, rememberLocale, type Locale } from '@/i18n/config';
import { api } from '@/shared/api/http';
import { shown, type AppLayout, type MenuItem } from '@/shared/appLayout';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { InstallGuide } from '../auth/InstallGuide';
import { DevicesPanel } from '../DevicesPanel';
import { SwitchProfile } from '../family/SwitchProfile';
import { setSfxEnabled, useSfxEnabled } from '../fx/sfx';
import { useStudentBrand } from '../brandContext';
import { STUDENT_ME_KEY, useStudentMe } from '../useStudentMe';
import { centerName, useCenterHome } from './centerLinks';
import { BellIcon, CheckIcon, ChevronRightIcon, ClipboardIcon, ExternalIcon, GlobeIcon, LogOutIcon, VolumeIcon } from './icons';
import { topItems } from './HubTopBar';
import { useUnreadCount } from './notifications';
import { useStudentCenters, useStudentProgress, type StudentCenter } from './queries';
import { CARD, FOCUS } from './styles';
import { StudentAvatar } from './StudentAvatar';
import { useShowcaseOpen } from '../showcase/showcase';
import { clearOffline, confirmSignOut } from '../../offline/sync';
import { PushCard } from '../../push/PushCard';
import { disablePush } from '../../push/pushClient';

/** Tên mỗi ngôn ngữ viết bằng chính ngôn ngữ đó. */
const LANGUAGE_NAMES: Record<Locale, string> = { vi: 'Tiếng Việt', en: 'English' };

/**
 * Menu "Em" (V3-17): hồ sơ (biệt danh, chuỗi ngày), trung tâm của em, ngôn ngữ, thiết bị, đăng xuất. Âm thanh hiệu ứng
 * (chưa có âm thanh) và Chế độ phụ huynh (GĐ2) của Figma chưa làm. Thiết bị hiện ngay trên màn này thay vì màn riêng V3-14.
 */
export function MeScreen({ center }: { center: { name: string; logoUrl: string | null } }) {
  const t = useTranslations('student.me');
  const me = useStudentMe();
  const { layout } = useStudentBrand();
  if (me.isPending) return null;
  if (!me.data) return <SignedOut />;

  return (
    <div className="mx-auto flex w-full max-w-xl flex-col gap-6">
      <h1 className="sr-only">{t('title')}</h1>
      <ProfileCard contact={me.data.student?.contact ?? ''} />
      <InstallGuide center={center} />
      <NotificationsLink />
      <PushCard />
      {/* Nhiệm vụ luôn có lối vào: trung tâm không để nó ở thanh dưới thì điện thoại vào từ đây (máy tính có ở thanh trên). */}
      {layout.tabs.includes('quests') ? null : <QuestsLink />}
      <LeaderboardLink />
      {shown(layout.menu).map((code) => {
        const where = menuPlace(layout, code);
        const MenuLink = MENU_LINKS[code];
        return where === null ? null : <MenuLink key={code} where={where} />;
      })}
      <PracticeLink type="speaking" />
      <PracticeLink type="writing" />
      <ParentLink />
      <CentersSection />
      <SettingsSection />
      <SwitchProfile />
      <DevicesPanel />
      <SignOutButton />
    </div>
  );
}

/** Lối vào hộp thư (V2-06). Điện thoại không có chuông ở thanh trên (Figma V3-07), nên đây là lối chính; số chưa đọc hiện ở bên phải. */
function NotificationsLink() {
  const t = useTranslations('student.me');
  const unread = useUnreadCount().data ?? 0;
  return (
    <Link href="/notifications" className={`flex items-center gap-3 p-4 ${CARD} ${FOCUS}`}>
      <span className="grid size-11 shrink-0 place-items-center rounded-xl bg-site-cyan-soft text-site-navy">
        <BellIcon size={24} />
      </span>
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('notifications')}</span>
        <span className="block text-sm text-site-muted">{unread > 0 ? t('notificationsUnread', { count: unread }) : t('notificationsHint')}</span>
      </span>
      {unread > 0 ? (
        <span aria-hidden="true" className="num grid min-w-6 place-items-center rounded-full bg-site-orange px-1.5 font-display text-sm font-bold text-site-night">
          {unread > 9 ? '9+' : unread}
        </span>
      ) : null}
      <ChevronRightIcon size={20} />
    </Link>
  );
}

/**
 * Mục menu hiện ở cỡ màn nào của màn Em: chỗ khác đã có lối vào thì khỏi lặp. Điện thoại: đã ở thanh dưới; máy tính: đã ở thanh trên. null là cả hai nơi đều có.
 */
function menuPlace(layout: AppLayout, code: MenuItem): string | null {
  const inTabs = (layout.tabs as readonly string[]).includes(code);
  const inTop = (topItems(layout) as readonly string[]).includes(code);
  if (inTabs && inTop) return null;
  return inTabs ? 'max-lg:hidden' : inTop ? 'lg:hidden' : '';
}

function QuestsLink() {
  const t = useTranslations('student.me');
  return (
    <Link href="/quests" className={`flex items-center gap-3 p-4 lg:hidden ${CARD} ${FOCUS}`}>
      <img src="/site/icon-quests.webp" alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('quests')}</span>
        <span className="block text-sm text-site-muted">{t('questsHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

function ArenaLink({ where }: { where: string }) {
  const t = useTranslations('student.me');
  return (
    <Link href="/arena" className={`flex items-center gap-3 p-4 ${where} ${CARD} ${FOCUS}`}>
      <img src="/site/icon-challenge.webp" alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('arena')}</span>
        <span className="block text-sm text-site-muted">{t('arenaHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

/** Lối vào Cửa hàng (V2-04): tiêu năng lượng kiếm được. Không hiện số dư ở đây: số dư chỉ có khi em đã có khoá (api nhiệm vụ), cửa hàng tự báo. */
function ShopLink({ where }: { where: string }) {
  const t = useTranslations('student.me');
  return (
    <Link href="/shop" className={`flex items-center gap-3 p-4 ${where} ${CARD} ${FOCUS}`}>
      <img src="/site/icon-gift.webp" alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('shop')}</span>
        <span className="block text-sm text-site-muted">{t('shopHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

/** Lối vào Bảng xếp hạng trên điện thoại và tablet (máy tính có mục này ở thanh trên; thanh dưới nhường chỗ cho Đấu trường). Chỉ khi trung tâm bật bảng. */
function LeaderboardLink() {
  const t = useTranslations('student.me');
  const progress = useStudentProgress();
  if (progress.data?.leaderboardEnabled !== true) return null;
  return (
    <Link href="/leaderboard" className={`flex items-center gap-3 p-4 lg:hidden ${CARD} ${FOCUS}`}>
      <img src="/site/icon-leaderboard.webp" alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('leaderboard')}</span>
        <span className="block text-sm text-site-muted">{t('leaderboardHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

function ExamsLink({ where }: { where: string }) {
  const t = useTranslations('student.me');
  return (
    <Link href="/exams" className={`flex items-center gap-3 p-4 ${where} ${CARD} ${FOCUS}`}>
      <span aria-hidden="true" className="grid size-11 shrink-0 place-items-center rounded-xl bg-site-cyan-soft text-site-navy">
        <ClipboardIcon size={24} />
      </span>
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('exams')}</span>
        <span className="block text-sm text-site-muted">{t('examsHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

function ReferLink({ where }: { where: string }) {
  const t = useTranslations('student.me');
  return (
    <Link href="/refer" className={`flex items-center gap-3 p-4 ${where} ${CARD} ${FOCUS}`}>
      <img src="/site/chest.webp" alt="" width={44} height={44} className="size-11 shrink-0 object-contain" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('refer')}</span>
        <span className="block text-sm text-site-muted">{t('referHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

/** Luyện nói và Luyện viết (C6). Trên máy tính cũng có ở HUD của màn game (khung app mới); ở Em là đường vào trên mọi màn hình. */
function PracticeLink({ type }: { type: 'speaking' | 'writing' }) {
  const t = useTranslations('student.me');
  return (
    <Link href={`/practice/${type}`} className={`flex items-center gap-3 p-4 ${CARD} ${FOCUS}`}>
      <img src="/site/icon-vocab.webp" alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t(`practice_${type}`)}</span>
        <span className="block text-sm text-site-muted">{t(`practice_${type}Hint`)}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

function VocabLink({ where }: { where: string }) {
  const t = useTranslations('student.me');
  return (
    <Link href="/vocab" className={`flex items-center gap-3 p-4 ${where} ${CARD} ${FOCUS}`}>
      <img src="/site/icon-vocab.webp" alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('vocab')}</span>
        <span className="block text-sm text-site-muted">{t('vocabHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

/** Phòng trưng bày (Nhóm 10, G2). Ẩn khi trung tâm chưa bật (công tắc `showcase.enabled`). */
function ShowcaseLink({ where }: { where: string }) {
  const t = useTranslations('student.me');
  const open = useShowcaseOpen();
  if (!open) return null;
  return (
    <Link href="/showcase" className={`flex items-center gap-3 p-4 ${where} ${CARD} ${FOCUS}`}>
      <img src="/site/icon-star.webp" alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('showcase')}</span>
        <span className="block text-sm text-site-muted">{t('showcaseHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

const MENU_LINKS: Record<MenuItem, ComponentType<{ where: string }>> = { exams: ExamsLink, arena: ArenaLink, shop: ShopLink, refer: ReferLink, vocab: VocabLink, showcase: ShowcaseLink };

function ParentLink() {
  const t = useTranslations('student.me');
  return (
    <Link href="/parent" className={`flex items-center gap-3 p-4 ${CARD} ${FOCUS}`}>
      <img src="/site/icon-school.webp" alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1">
        <span className="block font-display text-base font-bold text-site-ink">{t('parent')}</span>
        <span className="block text-sm text-site-muted">{t('parentHint')}</span>
      </span>
      <ChevronRightIcon size={20} />
    </Link>
  );
}

function SignedOut() {
  const t = useTranslations('student.me');
  return (
    <div className={`mx-auto max-w-md p-6 ${CARD}`}>
      <p className="text-base text-site-text-2">{t('signedOut')}</p>
    </div>
  );
}

function ProfileCard({ contact }: { contact: string }) {
  const t = useTranslations('student.me');
  const progress = useStudentProgress();
  const nickname = progress.data?.nickname;
  // Cả thẻ là link sang Hồ sơ (V2-03: biệt danh, huy hiệu).
  return (
    <Link
      href="/profile"
      className={`flex items-center gap-4 rounded-[calc(24px*var(--tenant-radius-scale,1))] bg-site-navy px-5 py-5 text-white shadow-[0_5px_0_var(--site-navy-deep)] ${FOCUS}`}
    >
      <StudentAvatar size={64} />
      <span className="flex min-w-0 flex-1 flex-col items-start">
        <span className="max-w-full truncate font-display text-xl font-bold">{nickname ?? t('noNickname')}</span>
        <span className="num max-w-full truncate text-sm text-site-sky-text">{contact}</span>
        {progress.data ? (
          <span className="mt-2 inline-flex items-center gap-1.5 rounded-full bg-white/12 py-1 pr-3 pl-1 font-display text-sm font-semibold">
            <img src="/site/badge-streak.webp" alt="" width={22} height={22} className="size-[22px]" />
            {t('streak', { count: progress.data.streak ?? 0 })}
          </span>
        ) : null}
      </span>
      <span className="flex shrink-0 items-center gap-1 font-display text-sm font-semibold text-site-sky-text">
        {t('profile')}
        <ChevronRightIcon size={18} />
      </span>
    </Link>
  );
}

function CentersSection() {
  const t = useTranslations('student.me');
  const centers = useStudentCenters();
  return (
    <section aria-labelledby="me-centers">
      <h2 id="me-centers" className="mb-2 px-1 font-display text-base font-semibold text-site-muted">
        {t('centers')}
      </h2>
      <ul className={`overflow-hidden ${CARD}`}>
        {centers.isPending ? <li className="px-4 py-4 text-sm text-site-muted">…</li> : null}
        {(centers.data ?? []).map((center) => (
          <li key={center.slug} className="border-t-2 border-site-paper first:border-t-0">
            <CenterItem center={center} />
          </li>
        ))}
      </ul>
    </section>
  );
}

function CenterItem({ center }: { center: StudentCenter }) {
  const t = useTranslations('student.me');
  const href = useCenterHome(center);
  const name = centerName(center);
  const host = href ? new URL(href).host : '';
  const body = (
    <>
      <CenterAvatar name={name} logoUrl={center.logoUrl} size={40} />
      <span className="flex min-w-0 flex-1 flex-col">
        <span className="truncate font-display text-base font-bold text-site-ink">{name}</span>
        <span className="truncate text-sm text-site-muted">{center.current ? host : t('openCenter')}</span>
      </span>
    </>
  );
  const row = 'flex min-h-[68px] items-center gap-3 px-4 py-3';
  if (center.current) {
    return (
      <div className={row} aria-current="true">
        {body}
        <span className="grid size-8 place-items-center rounded-lg bg-site-cyan-soft text-site-green">
          <CheckIcon size={16} />
        </span>
        <span className="sr-only">{t('current')}</span>
      </div>
    );
  }
  if (!href) return <div className={row}>{body}</div>;
  return (
    <a href={href} className={`${row} hover:bg-site-paper-2 ${FOCUS}`}>
      {body}
      <ExternalIcon size={18} className="text-site-muted" />
    </a>
  );
}

/** Ngôn ngữ: ghi cookie mà `i18n/request.ts` đọc rồi tải lại dữ liệu trang từ server (như `LocaleSwitch` của trang công khai). */
function SettingsSection() {
  const t = useTranslations('student.me');
  const current = useLocale() as Locale;
  const router = useRouter();
  const choose = (locale: Locale) => {
    rememberLocale(locale);
    router.refresh();
  };
  return (
    <section aria-labelledby="me-settings">
      <h2 id="me-settings" className="mb-2 px-1 font-display text-base font-semibold text-site-muted">
        {t('settings')}
      </h2>
      <div className={`flex min-h-[68px] items-center gap-3 px-4 py-3 ${CARD}`}>
        <span className="grid size-10 place-items-center rounded-xl bg-site-cyan-soft text-site-cyan-ink">
          <GlobeIcon size={20} />
        </span>
        <span id="me-language" className="flex-1 font-display text-base font-bold text-site-ink">
          {t('language')}
        </span>
        <div role="group" aria-labelledby="me-language" className="flex gap-1 rounded-xl bg-site-paper-2 p-1">
          {locales.map((locale) => (
            <button
              key={locale}
              type="button"
              lang={locale}
              aria-label={LANGUAGE_NAMES[locale]}
              aria-pressed={locale === current}
              onClick={() => choose(locale)}
              className={`h-11 min-w-12 touch-manipulation rounded-lg px-3 font-display text-sm font-bold uppercase ${FOCUS} ${
                locale === current ? 'bg-white text-site-ink shadow-[0_2px_0_var(--site-lift)]' : 'text-site-text-2'
              }`}
            >
              {locale}
            </button>
          ))}
        </div>
      </div>
      <SoundRow />
    </section>
  );
}

/** Âm thanh hiệu ứng (Figma V3-17): bật tắt trên máy này. */
function SoundRow() {
  const t = useTranslations('student.me');
  const on = useSfxEnabled();
  return (
    <div className={`mt-3 flex min-h-[68px] items-center gap-3 px-4 py-3 ${CARD}`}>
      <span className="grid size-10 place-items-center rounded-xl bg-site-orange-soft text-site-orange-edge">
        <VolumeIcon size={20} />
      </span>
      <span id="me-sound" className="flex-1 font-display text-base font-bold text-site-ink">
        {t('sound')}
      </span>
      <button
        type="button"
        role="switch"
        aria-checked={on}
        aria-labelledby="me-sound"
        onClick={() => setSfxEnabled(!on)}
        className={`relative h-8 w-14 shrink-0 touch-manipulation rounded-full transition-colors duration-150 ${on ? 'bg-site-green' : 'bg-site-line-2'} ${FOCUS}`}
      >
        <span className={`absolute top-1 left-1 size-6 rounded-full bg-white shadow-[0_2px_0_rgba(0,0,0,0.15)] transition-transform duration-150 ${on ? 'translate-x-6' : ''}`} />
      </button>
    </div>
  );
}

function SignOutButton() {
  const t = useTranslations('student.me');
  const studentId = useStudentMe().data?.student?.id;
  const queryClient = useQueryClient();
  const router = useRouter();
  const signOut = useMutation({
    mutationFn: async () => {
      // Gửi nốt các bài làm lúc mất mạng (cần phiên còn hiệu lực); còn bài chưa gửi được thì hỏi em trước khi xoá.
      if (!(await confirmSignOut(studentId, (count) => t('signOutPending', { count })))) return false;
      // Máy dùng chung: thông báo của em này không được tới em sau. Huỷ đăng ký khi còn phiên (cần đăng nhập để api xoá).
      await disablePush().catch(() => undefined);
      await api.post<void>('/api/student/auth/logout');
      return true;
    },
    onSuccess: (done) => {
      if (!done) return;
      void clearOffline();
      // Xoá cả cache học bài: máy dùng chung trong nhà, em sau đăng nhập không được thấy dữ liệu của em trước.
      queryClient.removeQueries({ queryKey: ['student'] });
      queryClient.setQueryData(STUDENT_ME_KEY, null);
      router.push('/');
    },
  });
  return (
    <button
      type="button"
      disabled={signOut.isPending}
      onClick={() => signOut.mutate()}
      className={`flex min-h-[60px] touch-manipulation items-center gap-3 px-4 font-display text-base font-bold text-site-red-ink disabled:opacity-60 ${CARD} ${FOCUS}`}
    >
      <span className="grid size-10 place-items-center rounded-xl bg-site-red-soft">
        <LogOutIcon size={20} />
      </span>
      {t('signOut')}
    </button>
  );
}
