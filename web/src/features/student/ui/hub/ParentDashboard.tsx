'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { FamilyPanel } from '../family/FamilyPanel';
import { PushCard } from '../../push/PushCard';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { DevicesPanel } from '../DevicesPanel';
import { ParentAi } from './ParentAi';
import { ParentCertificates } from './ParentCertificates';
import { ParentContact } from './ParentContact';
import { ParentUpgrade } from './ParentUpgrade';
import { useLock, useLockedWatcher, useParentOverview, useParentSettings, useSaveSettings, OVERVIEW_DAYS, type FamilySettings, type OverviewDays, type ParentCourse, type ParentOverview } from './parent';
import { BTN_NAVY, BTN_ORANGE, CARD, FOCUS, H2 } from './styles';

/**
 * Tổng quan của phụ huynh (Figma V4-02 máy tính, V4-03 điện thoại): vài con số lớn rồi chi tiết. Hôm nay, 7 ngày hoặc 30 ngày; số liệu
 * "thời gian học" chỉ tính lúc con đang mở bài tập (app đo). Dưới tổng quan: khoá học và hạn dùng, cài đặt cho con, thiết bị. Nhật ký AI và
 * AI Credit (V4-04) ở lát AI. Hồ sơ của các con nằm trên cùng (Nhóm 19).
 */
export function ParentDashboard({ emailHint, invite, onInviteDone }: { emailHint?: string; invite?: boolean; onInviteDone?: () => void }) {
  const t = useTranslations('student.parent');
  const lock = useLock();
  const [days, setDays] = useState<OverviewDays>(7);
  const overview = useParentOverview(days, true);

  // Phiên phụ huynh hết hạn giữa chừng (api 403 PARENT_LOCKED): đọc lại trạng thái để màn quay về ô nhập PIN, không để lỗi thô.
  const locked = useLockedWatcher(overview.error);

  return (
    <div className="mx-auto flex w-full max-w-[1200px] flex-col gap-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className={H2}>{t('dashboard.title')}</h1>
          <p className="mt-1 text-[15px] text-site-text-2">{emailHint ? t('dashboard.sub', { email: emailHint }) : t('dashboard.subNoEmail')}</p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <div role="group" aria-label={t('range')} className="flex gap-2">
            {OVERVIEW_DAYS.map((value) => (
              <button
                key={value}
                type="button"
                aria-pressed={value === days}
                onClick={() => setDays(value)}
                className={`h-11 touch-manipulation rounded-xl border-b-[3px] px-4 font-display text-[15px] font-bold ${FOCUS} ${
                  value === days ? 'border-site-cyan bg-site-cyan-soft text-site-ink' : 'border-transparent bg-white text-site-text-2 hover:bg-site-paper'
                }`}
              >
                {t(`rangeOption.${value}`)}
              </button>
            ))}
          </div>
          <button type="button" disabled={lock.isPending} onClick={() => lock.mutate()} className={`${BTN_NAVY} h-11 rounded-xl px-4 text-[15px] disabled:opacity-60`}>
            {t('lock')}
          </button>
        </div>
      </div>
      {lock.isError ? <ErrorNotice error={lock.error} /> : null}
      {/* Hồ sơ và đăng nhập của các con lên đầu: việc phụ huynh mới cần làm trước khi xem số liệu (Nhóm 19). */}
      <FamilyPanel invite={invite} onInviteDone={onInviteDone} />
      {overview.isError && !locked ? <LoadError error={overview.error} onRetry={() => overview.refetch()} /> : null}
      {overview.isPending ? <OverviewSkeleton /> : overview.data ? <OverviewBody data={overview.data} days={days} /> : null}
      <PushCard />
      <ParentUpgrade emailHint={emailHint} />
      <ParentCertificates />
      <ParentContact />
      <ParentAi />
      <Settings />
      <DevicesPanel />
    </div>
  );
}

function duration(minutes: number, t: ReturnType<typeof useTranslations>): string {
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  if (hours === 0) return t('minutes', { count: rest });
  return rest === 0 ? t('hours', { count: hours }) : t('hoursMinutes', { hours, minutes: rest });
}

/** Đổi so với kỳ trước, dạng chữ ("+20 phút so với kỳ trước"): dấu nằm trong chữ, màu chỉ nhấn thêm. */
function Delta({ value, unit, t }: { value: number; unit: string; t: ReturnType<typeof useTranslations> }) {
  if (value === 0) return <span className="text-site-muted">{t('sameAsBefore')}</span>;
  return (
    <span className={value > 0 ? 'text-site-green' : 'text-site-red-ink'}>
      {t('deltaBefore', { change: `${value > 0 ? '+' : '−'}${Math.abs(value)} ${unit}` })}
    </span>
  );
}

function Kpi({ label, value, children, icon }: { label: string; value: string; children?: ReactNode; icon: string }) {
  return (
    <div className={`p-4 ${CARD}`}>
      <div className="flex items-center gap-2 text-sm font-semibold text-site-text-2">
        <img src={icon} alt="" width={28} height={28} className="size-7" />
        {label}
      </div>
      <p className="num mt-2 font-display text-[28px] leading-tight font-bold text-site-ink">{value}</p>
      {children ? <p className="mt-0.5 text-[13px]">{children}</p> : null}
    </div>
  );
}

function OverviewBody({ data, days }: { data: ParentOverview; days: OverviewDays }) {
  const t = useTranslations('student.parent.overview');
  const format = useFormatter();
  const total = data.totalMinutes ?? 0;
  const accuracy = data.accuracy;
  return (
    <>
      <section aria-label={t('kpis')} className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <Kpi label={t('time')} value={duration(total, t)} icon="/site/icon-vocab.webp">
          {days > 1 ? <Delta value={total - (data.previousMinutes ?? 0)} unit={t('minuteUnit')} t={t} /> : null}
        </Kpi>
        <Kpi label={t('streak')} value={t('days', { count: data.streak?.current ?? 0 })} icon="/site/badge-streak.webp">
          <span className="text-site-muted">{t('streakBest', { count: data.streak?.best ?? 0 })}</span>
        </Kpi>
        <Kpi label={t('lessons')} value={t('lessonsValue', { count: data.lessonsDone ?? 0 })} icon="/site/icon-school.webp">
          <span className="text-site-muted">{t('lessonsAll', { done: data.lessonsDoneAll ?? 0, total: data.lessonsTotal ?? 0 })}</span>
        </Kpi>
        <Kpi label={t('accuracy')} value={(accuracy?.scored ?? 0) > 0 ? `${accuracy?.percent ?? 0}%` : '—'} icon="/site/icon-star.webp">
          {(accuracy?.scored ?? 0) === 0 ? (
            <span className="text-site-muted">{t('accuracyNone')}</span>
          ) : accuracy?.previousPercent != null ? (
            <Delta value={(accuracy.percent ?? 0) - accuracy.previousPercent} unit="%" t={t} />
          ) : (
            // Kỳ trước không có bài chấm điểm thì không có gì để so: không coi là 0%.
            <span className="text-site-muted">{t('accuracyNoPrevious')}</span>
          )}
        </Kpi>
      </section>
      {days > 1 ? <MinutesChart minutes={data.minutes ?? []} days={days} /> : null}
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
        <Skills skills={data.skills ?? []} />
        <Insights strengths={data.strengths ?? []} needsWork={data.needsWork ?? []} />
      </div>
      <Courses courses={data.courses ?? []} />
      {data.badges ? (
        <p className={`flex items-center gap-3 p-4 text-[15px] text-site-text-2 ${CARD}`}>
          <img src="/site/badge-trophy.webp" alt="" width={36} height={36} className="size-9" />
          {t('badges', { opened: data.badges.opened ?? 0, total: data.badges.total ?? 0 })}
        </p>
      ) : null}
      <span className="sr-only">{format.number(total)}</span>
    </>
  );
}

function MinutesChart({ minutes, days }: { minutes: { day?: string; minutes?: number }[]; days: OverviewDays }) {
  const t = useTranslations('student.parent.overview');
  const format = useFormatter();
  const max = Math.max(1, ...minutes.map((entry) => entry.minutes ?? 0));
  return (
    <section aria-labelledby="minutes-title" className={`p-5 ${CARD}`}>
      <h2 id="minutes-title" className="font-display text-lg font-bold text-site-ink">
        {t('chart')}
      </h2>
      <p className="text-[13px] text-site-muted">{t('chartHint')}</p>
      <div aria-hidden="true" className="mt-4 flex h-44 items-end gap-1.5 border-b-2 border-site-lift sm:gap-3">
        {minutes.map((entry) => {
          const value = entry.minutes ?? 0;
          return (
            <div key={entry.day} className="flex h-full min-w-0 flex-1 flex-col items-center justify-end gap-1">
              {days === 7 ? <span className="num text-xs text-site-muted">{value}</span> : null}
              <span className="w-full max-w-10 rounded-t-md bg-site-cyan" style={{ height: value > 0 ? `max(${(value / max) * 85}%, 3px)` : '2px' }} />
            </div>
          );
        })}
      </div>
      <div aria-hidden="true" className="mt-1.5 flex gap-1.5 sm:gap-3">
        {minutes.map((entry) => (
          <span key={entry.day} className="min-w-0 flex-1 truncate text-center text-[11px] text-site-muted sm:text-xs">
            {entry.day ? (days === 7 ? format.dateTime(new Date(`${entry.day}T00:00:00Z`), { weekday: 'short', timeZone: 'UTC' }) : new Date(`${entry.day}T00:00:00Z`).getUTCDate()) : ''}
          </span>
        ))}
      </div>
      {/* Bọc div: `sr-only` trên chính <table> không thu nhỏ được bảng, làm giãn ngang trang trên điện thoại. */}
      <div className="sr-only">
        <table>
          <caption>{t('chart')}</caption>
          <tbody>
            {minutes.map((entry) => (
              <tr key={entry.day}>
                <th scope="row">{entry.day}</th>
                <td>{t('minutes', { count: entry.minutes ?? 0 })}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}

function Skills({ skills }: { skills: { name?: string; percent?: number; exams?: number }[] }) {
  const t = useTranslations('student.parent.overview');
  return (
    <section aria-labelledby="skills-title" className={`p-5 ${CARD}`}>
      <h2 id="skills-title" className="font-display text-lg font-bold text-site-ink">
        {t('skills')}
      </h2>
      <p className="text-[13px] text-site-muted">{t('skillsHint')}</p>
      {skills.length === 0 ? (
        <p className="mt-4 text-[15px] text-site-text-2">{t('skillsNone')}</p>
      ) : (
        <ul className="mt-4 grid grid-cols-1 gap-3">
          {skills.map((skill) => (
            <li key={skill.name}>
              <div className="flex items-baseline justify-between text-[15px]">
                <span className="font-semibold text-site-ink">{skill.name}</span>
                <span className="num font-display font-bold text-site-text-2">{skill.percent ?? 0}%</span>
              </div>
              <div className="mt-1">
                <ProgressBar done={skill.percent ?? 0} total={100} label={skill.name ?? ''} trackClass="h-3 bg-site-lift" fillClass="bg-site-navy" />
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function Insights({ strengths, needsWork }: { strengths: { lessonId?: string; lessonTitle?: string; courseTitle?: string; percent?: number }[]; needsWork: { lessonId?: string; lessonTitle?: string; courseTitle?: string; percent?: number }[] }) {
  const t = useTranslations('student.parent.overview');
  const list = (items: typeof strengths, tone: string) =>
    items.length === 0 ? (
      <p className="text-[15px] text-site-text-2">{t('insightsNone')}</p>
    ) : (
      <ul className="grid grid-cols-1 gap-2">
        {items.map((item) => (
          <li key={item.lessonId} className="flex items-center justify-between gap-3 rounded-xl bg-site-paper px-3 py-2 text-[15px]">
            <span className="min-w-0">
              <span className="block truncate font-semibold text-site-ink">{item.lessonTitle}</span>
              <span className="block truncate text-[13px] text-site-muted">{item.courseTitle}</span>
            </span>
            <span className={`num font-display font-bold ${tone}`}>{item.percent ?? 0}%</span>
          </li>
        ))}
      </ul>
    );
  return (
    <section aria-label={t('insights')} className={`grid gap-4 p-5 ${CARD}`}>
      <div>
        <h2 className="mb-2 font-display text-lg font-bold text-site-ink">{t('strengths')}</h2>
        {list(strengths, 'text-site-green')}
      </div>
      <div>
        <h2 className="mb-2 font-display text-lg font-bold text-site-ink">{t('needsWork')}</h2>
        {list(needsWork, 'text-site-orange-ink')}
      </div>
    </section>
  );
}

function Courses({ courses }: { courses: ParentCourse[] }) {
  const t = useTranslations('student.parent.overview');
  const tOverview = useTranslations('student.courseOverview');
  return (
    <section aria-labelledby="courses-title" className={`p-5 ${CARD}`}>
      <h2 id="courses-title" className="font-display text-lg font-bold text-site-ink">
        {t('courses')}
      </h2>
      {courses.length === 0 ? (
        <p className="mt-3 text-[15px] text-site-text-2">{t('coursesNone')}</p>
      ) : (
        <ul className="mt-3 grid grid-cols-1 gap-3">
          {courses.map((course) => {
            const world = worldOfCourse(course.courseId ?? '', course.world);
            const urgent = !course.expired && (course.daysLeft ?? 99) <= 14;
            return (
              <li key={course.courseId} className="flex items-center gap-3 rounded-2xl border-2 border-site-lift p-3">
                <img src={planetImage(world)} alt="" width={48} height={48} className="size-12 shrink-0" />
                <div className="min-w-0 flex-1">
                  <p className="truncate font-display font-bold text-site-ink">{course.title ?? t('removedCourse')}</p>
                  <div className="mt-1.5 flex items-center gap-3">
                    <ProgressBar done={course.lessonsDone ?? 0} total={Math.max(1, course.lessonsTotal ?? 0)} label={course.title ?? ''} trackClass="h-2.5 bg-site-lift" fillClass="bg-site-green" />
                    <span className="num shrink-0 text-[13px] font-bold text-site-text-2">{t('lessonsCount', { done: course.lessonsDone ?? 0, total: course.lessonsTotal ?? 0 })}</span>
                  </div>
                  {course.courseId && !course.expired ? (
                    <Link href={`/courses/${course.courseId}/overview?from=parent`} className={`inline-flex min-h-11 items-center rounded-lg text-sm font-bold text-site-navy underline ${FOCUS}`}>
                      {tOverview('parentLink')}
                    </Link>
                  ) : null}
                </div>
                <span className={`shrink-0 rounded-full px-3 py-1 text-sm font-bold ${course.expired ? 'bg-pill-negative-bg text-pill-negative-ink' : urgent ? 'bg-site-orange-soft text-site-orange-ink' : 'bg-site-paper text-site-text-2'}`}>
                  {course.expired ? t('expired') : t('daysLeft', { count: course.daysLeft ?? 0 })}
                </span>
              </li>
            );
          })}
        </ul>
      )}
      <p className="mt-3 text-[13px] text-site-muted">
        {t('renewHint')}{' '}
        <Link href="/activate" className={`font-bold text-site-navy underline ${FOCUS}`}>
          {t('renewAction')}
        </Link>
      </p>
    </section>
  );
}

function OverviewSkeleton() {
  return (
    <div aria-hidden="true" className="grid grid-cols-1 gap-5">
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        {[0, 1, 2, 3].map((index) => (
          <div key={index} className="h-28 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />
        ))}
      </div>
      <div className="h-56 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />
    </div>
  );
}

/** Giá trị đã lưu ngoài danh sách (đặt từ nơi khác, api nhận 10 đến 720 phút và mọi giờ HH:mm) vẫn phải có trong ô chọn: không thì ô hiện "không giới hạn" mà lần lưu sau gửi lại giá trị cũ. */
function withSaved(options: number[], value: number | null | undefined): number[] {
  return value && !options.includes(value) ? [...options, value].sort((a, b) => a - b) : options;
}
function withSavedText(options: string[], value: string | null | undefined): string[] {
  return value && !options.includes(value) ? [...options, value].sort() : options;
}

const LIMITS = [30, 45, 60, 90, 120];
const CURFEWS = ['19:00', '19:30', '20:00', '20:30', '21:00', '21:30', '22:00'];

/**
 * Cài đặt cho con (V4-05): giới hạn phút mỗi ngày, giờ ngừng học, ẩn khỏi bảng xếp hạng, cho dùng trợ lý AI, báo cáo tuần qua email.
 * Giới hạn là biện pháp nhắc nhở (thời gian do app đo), chặn MỞ bài chứ không chặn nộp bài đang làm. Lưu thay cả bộ cài đặt (api PUT).
 */
function Settings() {
  const settings = useParentSettings(true);
  const locked = useLockedWatcher(settings.error);
  if (settings.isPending) return <div aria-hidden="true" className="h-64 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />;
  if (settings.isError) return locked ? null : <LoadError error={settings.error} onRetry={() => settings.refetch()} />;
  // Không đặt `key` theo dữ liệu: lưu xong cache đổi, form dựng lại sẽ mất dòng "Đã lưu". Form giữ nháp của chính nó (đã bằng bản lưu).
  return <SettingsForm saved={settings.data} />;
}

function SettingsForm({ saved }: { saved: FamilySettings }) {
  const t = useTranslations('student.parent.settings');
  const errorText = useErrorMessage();
  const save = useSaveSettings();
  const saveLocked = useLockedWatcher(save.error);
  const [limit, setLimit] = useState<string>(saved.dailyLimitMinutes ? String(saved.dailyLimitMinutes) : '');
  const [curfew, setCurfew] = useState<string>(saved.curfewFrom ?? '');
  const [hidden, setHidden] = useState(saved.leaderboardHidden ?? false);
  const [ai, setAi] = useState(saved.aiEnabled ?? true);
  const [report, setReport] = useState(saved.weeklyReport ?? false);
  const [sensors, setSensors] = useState(saved.sensorsEnabled ?? false);

  // Sửa thêm sau khi lưu thì "Đã lưu" không còn đúng.
  const edit = <T,>(setter: (value: T) => void) => (value: T) => {
    save.reset();
    setter(value);
  };
  const select = `h-11 rounded-xl border-2 border-site-lift bg-white px-3 text-base text-site-ink ${FOCUS}`;
  const toggle = (checked: boolean, onChange: (value: boolean) => void, label: string, hint: string) => (
    <label className="flex cursor-pointer items-start gap-3 rounded-2xl border-2 border-site-lift p-3.5 has-focus-visible:outline-3 has-focus-visible:outline-offset-2 has-focus-visible:outline-site-navy">
      <input type="checkbox" checked={checked} onChange={(event) => onChange(event.target.checked)} className="mt-1 size-5 shrink-0 accent-[var(--site-navy)]" />
      <span>
        <span className="block font-display font-bold text-site-ink">{label}</span>
        <span className="block text-sm text-site-text-2">{hint}</span>
      </span>
    </label>
  );

  return (
    <form
      aria-labelledby="settings-title"
      onSubmit={(event) => {
        event.preventDefault();
        save.mutate({ dailyLimitMinutes: limit ? Number(limit) : null, curfewFrom: curfew || null, leaderboardHidden: hidden, aiEnabled: ai, weeklyReport: report, sensorsEnabled: sensors });
      }}
      className={`grid gap-4 p-5 ${CARD}`}
    >
      <h2 id="settings-title" className="font-display text-lg font-bold text-site-ink">
        {t('title')}
      </h2>
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <label className="grid grid-cols-1 gap-1.5">
          <span className="font-display font-bold text-site-ink">{t('limit')}</span>
          <select value={limit} onChange={(event) => edit(setLimit)(event.target.value)} className={select}>
            <option value="">{t('limitNone')}</option>
            {withSaved(LIMITS, saved.dailyLimitMinutes).map((minutes) => (
              <option key={minutes} value={minutes}>
                {t('limitOption', { count: minutes })}
              </option>
            ))}
          </select>
          <span className="text-sm text-site-text-2">{t('limitHint')}</span>
        </label>
        <label className="grid grid-cols-1 gap-1.5">
          <span className="font-display font-bold text-site-ink">{t('curfew')}</span>
          <select value={curfew} onChange={(event) => edit(setCurfew)(event.target.value)} className={select}>
            <option value="">{t('curfewNone')}</option>
            {withSavedText(CURFEWS, saved.curfewFrom).map((time) => (
              <option key={time} value={time}>
                {t('curfewOption', { time })}
              </option>
            ))}
          </select>
          <span className="text-sm text-site-text-2">{t('curfewHint')}</span>
        </label>
      </div>
      <div className="grid grid-cols-1 gap-3">
        {toggle(ai, edit(setAi), t('ai'), t('aiHint'))}
        {toggle(hidden, edit(setHidden), t('hidden'), t('hiddenHint'))}
        {toggle(report, edit(setReport), t('report'), t('reportHint', { email: saved.emailHint ?? '' }))}
        {toggle(sensors, edit(setSensors), t('sensors'), t('sensorsHint'))}
      </div>
      {save.isError && !saveLocked ? (
        <p role="alert" className="text-sm text-site-red-ink">
          {errorText(save.error)}
        </p>
      ) : null}
      <div className="flex items-center gap-3">
        <button type="submit" disabled={save.isPending} className={`${BTN_ORANGE} disabled:opacity-60`}>
          {t('save')}
        </button>
        {save.isSuccess ? (
          <p role="status" className="font-display font-bold text-site-green">
            {t('saved')}
          </p>
        ) : null}
      </div>
    </form>
  );
}
