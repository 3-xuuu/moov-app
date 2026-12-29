'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { useNow } from '@/shared/useNow';
import { useStudentBrand } from '../brandContext';
import { useStudentMe } from '../useStudentMe';
import { ANNOUNCEMENT_ICON, NotificationContent, notificationBox } from './NotificationBox';
import { BTN_ORANGE, CARD, FOCUS, H2 } from './styles';
import {
  NOTIFICATION_PAGE_SIZE,
  numberParam,
  textParam,
  useHistory,
  useMarkRead,
  useNotifications,
  type HistoryEntry,
  type NotificationItem,
} from './notifications';

/**
 * Thông báo và lịch sử học (Figma V2-06): hai khung cạnh nhau trên máy tính, một cột trên điện thoại. Thông báo gồm bài mới của
 * thầy cô, lên hạng, khoá sắp hết hạn và rương tuần sẵn sàng; không có tên giáo viên (plan GĐ2 mục 8, điểm 11). Thách đấu của Figma
 * là GĐ3. Lịch sử là một dòng cho mỗi bài học của mỗi ngày, gom theo ngày.
 */
export function NotificationsScreen() {
  const t = useTranslations('student.notifications');
  const me = useStudentMe();
  if (me.isPending) return null;
  if (!me.data) {
    return (
      <div className={`mx-auto max-w-md p-6 text-center ${CARD}`}>
        <p className="text-base text-site-text-2">{t('signedOut')}</p>
        <Link href="/" className={`${BTN_ORANGE} mt-4`}>
          {t('signIn')}
        </Link>
      </div>
    );
  }
  return (
    <div className="mx-auto flex w-full max-w-[1280px] flex-col gap-5">
      <h1 className="sr-only">{t('pageTitle')}</h1>
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2 lg:items-start">
        <NotificationList />
        <HistoryPanel />
      </div>
    </div>
  );
}

const ICONS: Record<string, string> = {
  CONTENT_NEW: '/site/icon-school.webp',
  RANK_UP: '/site/icon-leaderboard.webp',
  COURSE_EXPIRING: '/site/icon-coin.webp',
  STREAK_REMINDER: '/site/badge-streak.webp',
  WEEK_CHEST: '/site/icon-gift.webp',
  CAPSTONE_SUBMITTED: '/site/icon-school.webp',
  CAPSTONE_APPROVED: '/site/icon-gift.webp',
  CAPSTONE_RETURNED: '/site/icon-school.webp',
  WRITING_GRADED: '/site/icon-writing.webp',
  ANNOUNCEMENT: ANNOUNCEMENT_ICON,
};

/** Loại về dự án tốt nghiệp và chứng chỉ: cùng một dạng chữ (tên khoá trong tiêu đề, một câu giải thích). */
const PROGRESS_KINDS = ['CAPSTONE_SUBMITTED', 'CAPSTONE_APPROVED', 'CAPSTONE_RETURNED', 'CERTIFICATE_ELIGIBLE', 'CERTIFICATE_ISSUED', 'CERTIFICATE_RETURNED', 'CERTIFICATE_REVOKED'] as const;

function NotificationList() {
  const t = useTranslations('student.notifications');
  const [page, setPage] = useState(0);
  const feed = useNotifications(page);
  const markRead = useMarkRead();
  const now = useNow();
  const items = feed.data?.items ?? [];
  const unread = feed.data?.unread ?? 0;
  const total = feed.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / NOTIFICATION_PAGE_SIZE));
  const week = feed.data?.weekChest;
  // Api chỉ gửi rương tuần khi ĐÃ mở được (`claimable`): chưa đủ ngày thì là null, nên không có dòng "còn N ngày" (số ngày còn lại ở màn Nhiệm vụ).
  const weekReady = !!week && !!week.claimable && !week.claimed;

  return (
    <section aria-labelledby="notifications-title" className={`p-5 ${CARD}`}>
      <div className="flex items-center justify-between gap-3">
        <h2 id="notifications-title" className={H2}>
          {t('title')}
        </h2>
        {unread > 0 ? (
          <button
            type="button"
            disabled={markRead.isPending}
            onClick={() => markRead.mutate(undefined)}
            className={`h-11 touch-manipulation rounded-lg px-2 font-display text-[15px] font-bold text-site-navy hover:underline disabled:opacity-60 ${FOCUS}`}
          >
            {t('markAll')}
          </button>
        ) : null}
      </div>
      {markRead.isError ? (
        <div className="mt-3">
          <ErrorNotice error={markRead.error} />
        </div>
      ) : null}
      {feed.isError ? (
        <div className="mt-3">
          <LoadError error={feed.error} onRetry={() => feed.refetch()} />
        </div>
      ) : null}
      {feed.isPending ? (
        <div aria-hidden="true" className="mt-4 grid grid-cols-1 gap-2.5">
          {[0, 1, 2].map((index) => (
            <div key={index} className="h-20 animate-pulse rounded-2xl bg-site-lift motion-reduce:animate-none" />
          ))}
        </div>
      ) : null}
      {feed.data ? (
        <ul className="mt-4 grid grid-cols-1 gap-2.5">
          {weekReady ? (
            <li>
              <Link href="/quests" className={`flex items-center gap-3 rounded-2xl bg-site-reward-soft p-3 ${FOCUS}`}>
                <img src={ICONS.WEEK_CHEST} alt="" width={44} height={44} className="size-11 shrink-0" />
                <span className="min-w-0">
                  <span className="block font-display font-bold text-site-ink">{t('weekChestReady')}</span>
                  <span className="block text-sm text-site-text-2">{t('weekChestReadyText')}</span>
                </span>
              </Link>
            </li>
          ) : null}
          {items.map((item) => (
            <NotificationRow key={item.id} item={item} now={now} onOpen={() => (item.read || item.id === undefined ? undefined : markRead.mutate([item.id]))} />
          ))}
        </ul>
      ) : null}
      {feed.data && items.length === 0 && !weekReady ? (
        <div className="mt-4 flex flex-col items-center gap-2 py-6 text-center">
          <img src="/site/mascot-empty.webp" alt="" width={120} height={120} className="size-28" />
          <p className="text-site-text-2">{t('empty')}</p>
        </div>
      ) : null}
      {pages > 1 ? (
        <nav aria-label={t('pages')} className="mt-4 flex items-center justify-between gap-3">
          <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)} className={`h-11 rounded-xl border-2 border-site-lift px-4 font-display text-[15px] font-bold text-site-navy disabled:opacity-50 ${FOCUS}`}>
            {t('previous')}
          </button>
          <span className="num font-display text-sm font-bold text-site-text-2">{t('pageOf', { page: page + 1, pages })}</span>
          <button type="button" disabled={page >= pages - 1} onClick={() => setPage(page + 1)} className={`h-11 rounded-xl border-2 border-site-lift px-4 font-display text-[15px] font-bold text-site-navy disabled:opacity-50 ${FOCUS}`}>
            {t('next')}
          </button>
        </nav>
      ) : null}
    </section>
  );
}

function NotificationRow({ item, now, onOpen }: { item: NotificationItem; now: number | null; onOpen: () => void }) {
  const t = useTranslations('student.notifications');
  const format = useFormatter();
  const { centerName } = useStudentBrand();
  const kind = item.kind ?? '';
  const params = item.params;
  const course = textParam(params, 'courseTitle') ?? t('someCourse');
  // Thông báo tự soạn: chữ của người viết nằm ngay trong `params`, người gửi là trung tâm (không bao giờ là tên giáo viên).
  const announced = kind === 'ANNOUNCEMENT' ? textParam(params, 'title') : null;
  const text = announced ? { title: announced, body: textParam(params, 'body') } : kindText(kind, course, params, t);
  const href = kindHref(kind, params);
  const created = item.createdAt ? new Date(item.createdAt) : null;
  const inner = (
    <NotificationContent
      icon={ICONS[kind] ?? '/site/icon-gift.webp'}
      from={announced ? t('kind.ANNOUNCEMENT.from', { center: centerName }) : undefined}
      title={text.title}
      body={text.body}
      unreadLabel={item.read ? undefined : t('unread')}
    >
      {created && now !== null ? (
        <time dateTime={created.toISOString()} className="mt-0.5 block text-xs text-site-muted">
          {/* `now` làm tròn xuống phút nên thông báo vừa tạo có giờ "ở tương lai" tới một phút: coi là vừa xong, không viết "sau N giây nữa". */}
          {now - created.getTime() < 60_000 ? t('justNow') : format.relativeTime(created, now)}
        </time>
      ) : null}
    </NotificationContent>
  );
  const box = `${notificationBox(!!item.read)} ${FOCUS}`;
  if (href) return <li><Link href={href} onClick={onOpen} className={box}>{inner}</Link></li>;
  // Loại chưa có đích: chưa đọc thì bấm để đánh dấu đã đọc (không có thì chuông chỉ xoá được bằng "Đánh dấu đã đọc" cả hộp).
  // Đọc xong nút thành chữ: focus đậu lại ở dòng thay vì rơi mất.
  return (
    <li tabIndex={-1} className="outline-none">
      {!item.read ? (
        <button
          type="button"
          onClick={(event) => {
            event.currentTarget.closest('li')?.focus();
            onOpen();
          }}
          className={`${box} w-full touch-manipulation text-left`}
        >
          {inner}
        </button>
      ) : (
        <div className={box}>{inner}</div>
      )}
    </li>
  );
}

/** Tiêu đề và nội dung theo loại; loại lạ (api thêm loại mới mà web chưa có) vẫn hiện được một dòng chung. */
function kindText(kind: string, course: string, params: unknown, t: ReturnType<typeof useTranslations>): { title: string; body: string | null } {
  if (kind === 'CONTENT_NEW') {
    return { title: t('kind.CONTENT_NEW.title', { course }), body: t('kind.CONTENT_NEW.body', { lessons: numberParam(params, 'newLessons') ?? 0, modules: numberParam(params, 'newModules') ?? 0 }) };
  }
  if (kind === 'RANK_UP') {
    return { title: t('kind.RANK_UP.title', { to: numberParam(params, 'to') ?? 0 }), body: t('kind.RANK_UP.body', { from: numberParam(params, 'from') ?? 0 }) };
  }
  if (kind === 'COURSE_EXPIRING') {
    return { title: t('kind.COURSE_EXPIRING.title', { course, days: numberParam(params, 'daysLeft') ?? 0 }), body: t('kind.COURSE_EXPIRING.body') };
  }
  if (kind === 'STREAK_REMINDER') {
    const days = numberParam(params, 'daysLeft') ?? 1;
    return { title: t('kind.STREAK_REMINDER.title', { streak: numberParam(params, 'streak') ?? 0 }), body: t('kind.STREAK_REMINDER.body', { days }) };
  }
  if (kind === 'WRITING_GRADED') {
    return { title: t('kind.WRITING_GRADED.title', { lesson: textParam(params, 'lessonTitle') ?? '' }), body: t('kind.WRITING_GRADED.body') };
  }
  const progress = PROGRESS_KINDS.find((known) => known === kind);
  if (progress) {
    return { title: t(`kind.${progress}.title`, { course }), body: t(`kind.${progress}.body`) };
  }
  return { title: t('kind.OTHER'), body: null };
}

function kindHref(kind: string, params: unknown): string | null {
  const courseId = textParam(params, 'courseId');
  if (kind === 'WRITING_GRADED') {
    const lessonId = textParam(params, 'lessonId');
    const attemptId = textParam(params, 'attemptId');
    return courseId && lessonId && attemptId ? `/courses/${courseId}/exams/${lessonId}?result=${attemptId}` : null;
  }
  if (kind === 'CONTENT_NEW') return courseId ? `/courses/${courseId}` : '/map';
  if (kind === 'RANK_UP') return '/leaderboard';
  if (kind === 'COURSE_EXPIRING') return '/activate';
  if (kind === 'STREAK_REMINDER') return '/map';
  if (kind.startsWith('CAPSTONE_')) return courseId ? `/courses/${courseId}` : '/map';
  if (kind.startsWith('CERTIFICATE_')) return '/parent';
  return null;
}

// ── Lịch sử học ─────────────────────────────────────────────────────────────

type Range = 'WEEK' | 'MONTH';

/** Cộng `delta` ngày vào một ngày dạng yyyy-mm-dd, thuần lịch (UTC, không giờ địa phương). */
function addDays(day: string, delta: number): string {
  const date = new Date(`${day}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + delta);
  return date.toISOString().slice(0, 10);
}

/** Thứ Hai của tuần chứa `day` (yyyy-mm-dd). */
function mondayOf(day: string): string {
  const weekday = (new Date(`${day}T00:00:00Z`).getUTCDay() + 6) % 7; // thứ Hai = 0
  return addDays(day, -weekday);
}

function HistoryPanel() {
  const t = useTranslations('student.notifications');
  const [range, setRange] = useState<Range>('WEEK');
  return (
    <section aria-labelledby="history-title" className={`p-5 ${CARD}`}>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="history-title" className={H2}>
          {t('history')}
        </h2>
        <div role="group" aria-label={t('range')} className="flex gap-2">
          {(['WEEK', 'MONTH'] as const).map((value) => (
            <button
              key={value}
              type="button"
              aria-pressed={value === range}
              onClick={() => setRange(value)}
              className={`h-11 touch-manipulation rounded-xl border-b-[3px] px-4 font-display text-[15px] font-bold ${FOCUS} ${
                value === range ? 'border-site-cyan bg-site-cyan-soft text-site-ink' : 'border-transparent bg-site-paper text-site-text-2 hover:bg-site-lift'
              }`}
            >
              {t(`rangeOption.${value}`)}
            </button>
          ))}
        </div>
      </div>
      <HistoryList range={range} />
    </section>
  );
}

function HistoryList({ range }: { range: Range }) {
  const t = useTranslations('student.notifications');
  const format = useFormatter();
  const history = useHistory();
  if (history.isPending) {
    return (
      <div aria-hidden="true" className="mt-4 grid grid-cols-1 gap-2.5">
        {[0, 1, 2].map((index) => (
          <div key={index} className="h-20 animate-pulse rounded-2xl bg-site-lift motion-reduce:animate-none" />
        ))}
      </div>
    );
  }
  if (history.isError) return <LoadError error={history.error} onRetry={() => void history.refetch()} className="mt-4" />;

  // "Hôm nay" là ngày api trả (múi giờ trung tâm), không phải ngày của máy. Tuần này: từ thứ Hai của ngày đó.
  const today = history.data.to ?? '';
  const yesterday = today ? addDays(today, -1) : '';
  const weekStart = today ? mondayOf(today) : '';
  const entries = (history.data.entries ?? []).filter((entry) => range === 'MONTH' || (entry.day ?? '') >= weekStart);
  if (entries.length === 0) {
    return (
      <div className="mt-4 flex flex-col items-center gap-2 py-6 text-center">
        <img src="/site/mascot-empty.webp" alt="" width={120} height={120} className="size-28" />
        <p className="text-site-text-2">{t('historyEmpty')}</p>
      </div>
    );
  }
  const days = groupByDay(entries);
  const label = (day: string) => (day === today ? t('today') : day === yesterday ? t('yesterday') : format.dateTime(new Date(`${day}T00:00:00Z`), { weekday: 'long', day: 'numeric', month: 'numeric', timeZone: 'UTC' }));

  return (
    <div className="mt-4">
      {history.data.truncated ? (
        <div className="mb-3">
          <Notice>{t('truncated')}</Notice>
        </div>
      ) : null}
      {days.map(([day, rows]) => (
        <section key={day} aria-label={label(day)} className="mb-4 last:mb-0">
          <h3 className="mb-2 font-display text-sm font-bold text-site-text-2">{label(day)}</h3>
          <ul className="grid grid-cols-1 gap-2">
            {rows.map((entry) => (
              <HistoryRow key={`${entry.day}:${entry.lessonId}`} entry={entry} />
            ))}
          </ul>
        </section>
      ))}
    </div>
  );
}
function groupByDay(entries: HistoryEntry[]): [string, HistoryEntry[]][] {
  const map = new Map<string, HistoryEntry[]>();
  for (const entry of entries) {
    const day = entry.day ?? '';
    map.set(day, [...(map.get(day) ?? []), entry]);
  }
  // Ngày mới nhất trước (api đã sắp, nhưng không dựa vào thứ tự đó).
  return [...map.entries()].sort((a, b) => b[0].localeCompare(a[0]));
}

function HistoryRow({ entry }: { entry: HistoryEntry }) {
  const t = useTranslations('student.notifications');
  const format = useFormatter();
  const world = worldOfCourse(entry.courseId ?? '', null);
  const minutes = Math.max(1, Math.round((entry.seconds ?? 0) / 60));
  const scored = entry.scored ?? 0;
  return (
    <li className="flex items-center gap-3 rounded-2xl border-2 border-site-lift bg-white p-3">
      <img src={planetImage(world)} alt="" width={44} height={44} className="size-11 shrink-0" />
      <div className="min-w-0 flex-1">
        <p className="truncate font-display font-bold text-site-ink">{entry.lessonTitle ?? t('removedLesson')}</p>
        <p className="truncate text-[13px] text-site-muted">
          {[entry.courseTitle, t('activities', { count: entry.activities ?? 0 }), (entry.seconds ?? 0) > 0 ? t('minutes', { count: minutes }) : null].filter(Boolean).join(' · ')}
        </p>
      </div>
      <div className="num shrink-0 text-right font-display font-bold text-site-ink">
        {scored > 0 ? `${entry.correct ?? 0}/${scored}` : null}
        <span className="block text-xs font-semibold text-site-green">{t('xp', { count: format.number(entry.xp ?? 0) })}</span>
      </div>
    </li>
  );
}
