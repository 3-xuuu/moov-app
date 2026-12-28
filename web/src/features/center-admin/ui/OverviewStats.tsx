"use client";

/* eslint-disable @next/next/no-img-element -- hành tinh tĩnh trong public, không qua image optimizer (AGENTS.md, mục Giao diện) */

import { useQuery } from "@tanstack/react-query";
import { useFormatter, useTranslations } from "next-intl";
import Link from "next/link";
import type { ReactNode } from "react";
import { api } from "@/shared/api/http";
import type { components } from "@/shared/api/schema";
import { minTopupState } from "@/shared/minTopup";
import {
  BUTTON_BASE,
  CREDIT_BUTTON,
  SECONDARY_BUTTON,
  Button,
} from "@/shared/ui/Button";
import {
  ChevronRightIcon,
  BookIcon,
  PlusIcon,
  StudentIcon,
  TicketIcon,
  UsersIcon,
  WalletIcon,
  CheckIcon,
  ReceiptIcon,
} from "@/shared/ui/icons";
import { Notice } from "@/shared/ui/Notice";
import { useErrorMessage } from "@/shared/ui/useErrorMessage";
import { planetImage, worldOfCourse } from "@/shared/worlds";
import { useAdminSession } from "./AdminContext";
import { useWallet } from "./wallet/queries";

type CenterOverview = components["schemas"]["CenterOverview"];
type Week = components["schemas"]["CenterOverviewWeek"];
type TopCourse = components["schemas"]["CenterOverviewCourse"];
type MemberPage = components["schemas"]["PageResponseMember"];
type StaffProfile = components["schemas"]["StaffProfile"];

const CARD = "rounded-[var(--radius-card)] border border-border bg-surface";

/**
 * Số liệu của trang Tổng quan (Figma V5-01): thanh nhắc nạp tối thiểu, bốn thẻ số, biểu đồ mã theo tuần, việc nhanh, khoá nhiều
 * học sinh nhất. Số mã, học sinh và khoá từ `/api/admin/overview` (giáo viên xem được); số dư và mức nạp tối thiểu từ ví, chỉ
 * OWNER nên giáo viên không thấy thẻ Credit và thanh nhắc nạp. Khác Figma: chưa có ô tìm kiếm ⌘K (api chưa có), và không có chữ
 * "chị/anh" trong lời chào (api không biết giới tính của người dùng).
 */
export function OverviewStats() {
  const t = useTranslations("centerAdmin.overview");
  const tCommon = useTranslations("common");
  const format = useFormatter();
  const errorText = useErrorMessage();
  const session = useAdminSession();
  const isOwner = session.role === "OWNER";
  const overview = useQuery({
    queryKey: ["admin", "overview"],
    queryFn: () => api.get<CenterOverview>("/api/admin/overview"),
  });
  // Cùng query key với AccountRow ở sidebar: một lần đọc cho cả hai.
  const me = useQuery({
    queryKey: ["auth", "me"],
    queryFn: () => api.get<StaffProfile>("/api/auth/me"),
  });
  const wallet = useWallet(isOwner);
  const members = useQuery({
    queryKey: ["admin", "members", "summary"],
    queryFn: () =>
      api.get<MemberPage>("/api/admin/members", { page: 0, size: 100 }),
    enabled: isOwner,
  });
  const teachers = (members.data?.items ?? []).filter(
    (m) => m.role === "TEACHER" && m.status !== "DISABLED",
  ).length;
  // Ngày, tháng và hạn nạp tính theo lịch của TRUNG TÂM (api trả `today`), không theo đồng hồ trình duyệt: số liệu cũng tính theo múi giờ đó.
  const today = overview.data?.today;

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-end justify-between gap-x-4 gap-y-3">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">
            {me.data?.fullName
              ? t("greeting", { name: me.data.fullName })
              : session.name}
          </h1>
          <p className="mt-1 text-sm text-muted">
            {today
              ? t("dateLine", {
                  date: format.dateTime(new Date(`${today}T00:00:00Z`), {
                    weekday: "long",
                    day: "2-digit",
                    month: "2-digit",
                    year: "numeric",
                    timeZone: "UTC",
                  }),
                  center: session.name,
                })
              : session.name}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Link
            href="/admin/students"
            className={`${BUTTON_BASE} ${SECONDARY_BUTTON}`}
          >
            <ReceiptIcon />
            {t("exportReport")}
          </Link>
          {isOwner ? (
            <Link
              href="/admin/codes"
              className={`${BUTTON_BASE} ${CREDIT_BUTTON}`}
            >
              <PlusIcon />
              {t("createBatch")}
            </Link>
          ) : null}
        </div>
      </div>

      {wallet.data && today ? (
        <TopupBanner wallet={wallet.data} today={today} />
      ) : null}

      {overview.isPending ? (
        <p className="text-sm text-muted">{tCommon("loading")}</p>
      ) : overview.isError ? (
        <div className="flex flex-col items-start gap-3">
          <Notice tone="error">{errorText(overview.error)}</Notice>
          <Button onClick={() => overview.refetch()}>{tCommon("retry")}</Button>
        </div>
      ) : (
        <>
          <Kpis data={overview.data} balance={wallet.data?.balance} />
          <div className="grid grid-cols-1 gap-4 lg:grid-cols-[minmax(0,1.45fr)_minmax(0,1fr)]">
            <WeeklyChart weeks={overview.data.weeks ?? []} />
            <QuickActions
              data={overview.data}
              isOwner={isOwner}
              teachers={teachers}
            />
          </div>
          <TopCourses courses={overview.data.topCourses ?? []} />
        </>
      )}
    </div>
  );
}

/** Nhắc nạp mức tối thiểu (api `minTopup`), cùng cách tính trạng thái với màn Ví. Không có gì cần nhắc thì không hiện. */
function TopupBanner({
  wallet,
  today,
}: {
  wallet: NonNullable<ReturnType<typeof useWallet>["data"]>;
  today: string;
}) {
  const t = useTranslations("centerAdmin.overview.topup");
  const format = useFormatter();
  const state = minTopupState(wallet);
  if (
    state !== "short" &&
    state !== "overdueBlocked" &&
    state !== "overdueNotBlocked"
  )
    return null;
  const credits = format.number(wallet.minTopup?.shortfall ?? 0);
  const message =
    state === "short"
      ? t("short", {
          days: daysUntil(wallet.minTopup?.deadline, today),
          credits,
        })
      : t(state, { credits });
  return (
    <div
      role="status"
      className="flex flex-wrap items-center gap-x-4 gap-y-3 rounded-[var(--radius-card)] bg-pill-warning-bg px-4 py-3 text-sm text-pill-warning-ink"
    >
      <p className="min-w-0 flex-1 basis-80">{message}</p>
      <Link
        href="/admin/wallet/topup"
        className={`${BUTTON_BASE} bg-primary text-white hover:bg-black`}
      >
        {t("action")}
      </Link>
    </div>
  );
}

function Kpis({
  data,
  balance,
}: {
  data: CenterOverview;
  balance: number | undefined;
}) {
  const t = useTranslations("centerAdmin.overview.kpi");
  const format = useFormatter();
  const codes = data.codes;
  const issued = codes?.issuedThisMonth ?? 0;
  const lastIssued = codes?.issuedLastMonth ?? 0;
  // Tháng theo lịch trung tâm, từ `today` của api (dạng "2026-11-17").
  const month = Number(data.today?.slice(5, 7)) || 1;
  const lastMonth = month === 1 ? 12 : month - 1;
  const activated = codes?.activatedThisMonth ?? 0;
  const newStudents = data.students?.newLast7Days ?? 0;

  return (
    <div
      className={`grid gap-4 sm:grid-cols-2 ${balance === undefined ? "xl:grid-cols-3" : "xl:grid-cols-4"}`}
    >
      {balance !== undefined ? (
        <Kpi
          icon={<WalletIcon />}
          label={t("credit")}
          value={format.number(balance)}
        >
          <Link
            href="/admin/wallet"
            className="text-accent-ink hover:underline"
          >
            {t("creditSub")}
          </Link>
        </Kpi>
      ) : null}
      <Kpi
        icon={<TicketIcon />}
        label={t("issued", { month })}
        value={format.number(issued)}
      >
        {lastIssued > 0 ? (
          <Change current={issued} previous={lastIssued} month={lastMonth} />
        ) : (
          t("issuedNoPrevious", { month: lastMonth })
        )}
      </Kpi>
      <Kpi
        icon={<CheckIcon />}
        label={t("activated", { month })}
        value={format.number(activated)}
      >
        {/* Mã kích hoạt trong tháng gồm cả mã của lô tháng trước, nên chỉ nói "% số mã đã phát" khi con số có nghĩa (không vượt 100%). */}
        {issued === 0
          ? t("activatedNone")
          : activated > issued
            ? t("activatedMixed")
            : t("activatedSub", {
                percent: Math.round((activated / issued) * 100),
              })}
      </Kpi>
      <Kpi
        icon={<StudentIcon />}
        label={t("students")}
        value={format.number(data.students?.learning ?? 0)}
      >
        <span className={newStudents > 0 ? "text-positive" : undefined}>
          {t("studentsSub", { count: format.number(newStudents) })}
        </span>
      </Kpi>
    </div>
  );
}

function Kpi({
  icon,
  label,
  value,
  children,
}: {
  icon: ReactNode;
  label: string;
  value: string;
  children: ReactNode;
}) {
  return (
    <section className={`${CARD} p-5`}>
      <h2 className="flex items-center gap-2.5 text-sm text-muted">
        <span className="grid size-7 flex-none place-items-center rounded-[6px] bg-accent-soft text-accent-ink">
          {icon}
        </span>
        {label}
      </h2>
      <p className="num mt-3 text-[28px] leading-9 font-bold tracking-[-0.01em]">
        {value}
      </p>
      <p className="mt-1 text-[13px] text-muted">{children}</p>
    </section>
  );
}

/** Dấu nằm trong chữ (+15%, −8%), màu chỉ nhấn thêm (như bên Moov admin). */
function Change({
  current,
  previous,
  month,
}: {
  current: number;
  previous: number;
  month: number;
}) {
  const t = useTranslations("centerAdmin.overview.kpi");
  const change = Math.round(((current - previous) / previous) * 100);
  const sign = change > 0 ? "+" : change < 0 ? "−" : "±";
  return (
    <span
      className={
        change > 0 ? "text-positive" : change < 0 ? "text-negative" : undefined
      }
    >
      {t("issuedChange", { change: `${sign}${Math.abs(change)}`, month })}
    </span>
  );
}

/**
 * Cột mã phát (nhạt) và kích hoạt (đậm) mười tuần; kích hoạt của tuần này màu cam (Figma). Mỗi cột có nhãn số ngay trên đầu, nên
 * không cần rê chuột; một bảng ẩn cho trình đọc màn hình đọc đủ số.
 */
function WeeklyChart({ weeks }: { weeks: Week[] }) {
  const t = useTranslations("centerAdmin.overview.chart");
  const max = Math.max(
    1,
    ...weeks.map((w) => Math.max(w.issued ?? 0, w.activated ?? 0)),
  );
  const empty = weeks.every(
    (w) => (w.issued ?? 0) === 0 && (w.activated ?? 0) === 0,
  );
  const height = (value: number) =>
    value > 0 ? `max(${(value / max) * 85}%, 3px)` : "1px";

  return (
    <section className={`${CARD} p-5`} aria-labelledby="overview-chart">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <h2 id="overview-chart" className="text-base font-semibold">
          {t("title")}
        </h2>
        <p
          aria-hidden="true"
          className="flex items-center gap-4 text-[13px] text-muted"
        >
          <span className="flex items-center gap-1.5">
            <i className="size-2.5 rounded-[3px] bg-accent-track" />
            {t("issued")}
          </span>
          <span className="flex items-center gap-1.5">
            <i className="size-2.5 rounded-[3px] bg-accent" />
            {t("activated")}
          </span>
        </p>
      </div>
      {empty ? (
        <p className="mt-6 text-sm text-muted">
          {t("empty", { weeks: weeks.length })}
        </p>
      ) : (
        <>
          <div
            aria-hidden="true"
            className="mt-5 flex h-[220px] items-end gap-1 border-b border-rule sm:gap-3"
          >
            {weeks.map((w, i) => (
              <div
                key={w.weekStart}
                className="flex h-full min-w-0 flex-1 items-end justify-center gap-0.5"
              >
                <Bar
                  value={w.issued ?? 0}
                  height={height(w.issued ?? 0)}
                  className="bg-accent-track"
                />
                <Bar
                  value={w.activated ?? 0}
                  height={height(w.activated ?? 0)}
                  className={
                    i === weeks.length - 1 ? "bg-site-orange" : "bg-accent"
                  }
                />
              </div>
            ))}
          </div>
          <div aria-hidden="true" className="mt-2 flex gap-1 sm:gap-3">
            {weeks.map((w) => (
              <span
                key={w.weekStart}
                className="num min-w-0 flex-1 text-center text-[11px] text-muted sm:text-xs"
              >
                {t("weekShort", { week: isoWeek(w.weekStart) })}
              </span>
            ))}
          </div>
          {/* Bọc div: `sr-only` trên chính <table> không ẩn được <caption>. */}
          <div className="sr-only">
            <table>
              <caption>{t("title")}</caption>
              <thead>
                <tr>
                  <th scope="col">{t("week")}</th>
                  <th scope="col">{t("issued")}</th>
                  <th scope="col">{t("activated")}</th>
                </tr>
              </thead>
              <tbody>
                {weeks.map((w) => (
                  <tr key={w.weekStart}>
                    <th scope="row">
                      {t("weekShort", { week: isoWeek(w.weekStart) })}
                    </th>
                    <td>{w.issued ?? 0}</td>
                    <td>{w.activated ?? 0}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </section>
  );
}

function Bar({
  value,
  height,
  className,
}: {
  value: number;
  height: string;
  className: string;
}) {
  return (
    <div className="flex h-full w-full max-w-[18px] flex-col items-center justify-end gap-1">
      <span className="num text-[10px] leading-none text-muted">
        {value > 0 ? value : ""}
      </span>
      <span
        className={`w-full rounded-t-[4px] ${className}`}
        style={{ height }}
      />
    </div>
  );
}

function QuickActions({
  data,
  isOwner,
  teachers,
}: {
  data: CenterOverview;
  isOwner: boolean;
  teachers: number;
}) {
  const t = useTranslations("centerAdmin.overview.quick");
  const unsent = data.codes?.unsent ?? 0;
  const unpublished = data.unpublishedCourses ?? 0;
  const items = [
    isOwner
      ? {
          href: "/admin/codes",
          icon: <TicketIcon />,
          title: t("createBatch"),
          hint: t("createBatchHint"),
        }
      : null,
    {
      href: "/admin/codes",
      icon: <ReceiptIcon />,
      title: t("sendCodes"),
      hint:
        unsent > 0 ? t("sendCodesHint", { count: unsent }) : t("sendCodesNone"),
    },
    {
      href: "/admin/courses",
      icon: <BookIcon />,
      title: t("studio"),
      hint:
        unpublished > 0
          ? t("studioHint", { count: unpublished })
          : t("studioNone"),
    },
    isOwner
      ? {
          href: "/admin/teachers",
          icon: <UsersIcon />,
          title: t("teachers"),
          hint: t("teachersHint", { count: teachers }),
        }
      : null,
  ].filter((item) => item !== null);

  return (
    <section className={`${CARD} p-5`} aria-labelledby="overview-quick">
      <h2 id="overview-quick" className="text-base font-semibold">
        {t("title")}
      </h2>
      <ul className="mt-3 divide-y divide-rule">
        {items.map((item) => (
          <li key={item.title}>
            <Link
              href={item.href}
              className="-mx-2 flex items-center gap-3 rounded-[var(--radius-control)] px-2 py-3 hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent"
            >
              <span className="grid size-9 flex-none place-items-center rounded-[8px] bg-accent-soft text-accent-ink">
                {item.icon}
              </span>
              <span className="min-w-0 flex-1">
                <span className="block font-medium">{item.title}</span>
                <span className="block text-[13px] text-muted">
                  {item.hint}
                </span>
              </span>
              <span aria-hidden="true" className="text-muted">
                <ChevronRightIcon />
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}

function TopCourses({ courses }: { courses: TopCourse[] }) {
  const t = useTranslations("centerAdmin.overview.courses");
  const tWorlds = useTranslations("student.worlds");
  const format = useFormatter();

  return (
    <section className={CARD} aria-labelledby="overview-courses">
      <div className="flex items-baseline justify-between gap-4 px-5 pt-5 pb-3">
        <h2 id="overview-courses" className="text-base font-semibold">
          {t("title")}
        </h2>
        <Link
          href="/admin/courses"
          className="inline-flex items-center gap-1 text-sm font-medium text-accent-ink hover:underline"
        >
          {t("viewAll")}
          <ChevronRightIcon />
        </Link>
      </div>
      {courses.length === 0 ? (
        <p className="px-5 pb-5 text-sm text-muted">{t("empty")}</p>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[520px] text-left text-sm">
            <thead>
              <tr className="border-y border-rule text-[13px] text-muted">
                <th scope="col" className="px-5 py-2.5 font-medium">
                  {t("course")}
                </th>
                <th scope="col" className="px-3 py-2.5 text-right font-medium">
                  {t("students")}
                </th>
                <th scope="col" className="w-[40%] px-5 py-2.5 font-medium">
                  {t("progress")}
                </th>
              </tr>
            </thead>
            <tbody>
              {courses.map((course) => {
                const world = worldOfCourse(
                  course.courseId ?? "",
                  course.world,
                );
                const percent =
                  course.averageProgress === undefined
                    ? null
                    : Math.round(course.averageProgress * 100);
                return (
                  <tr
                    key={course.courseId}
                    className="border-b border-rule last:border-b-0"
                  >
                    <td className="px-5 py-3">
                      <div className="flex items-center gap-3">
                        <img
                          src={planetImage(world)}
                          alt=""
                          width={40}
                          height={40}
                          className="size-10 flex-none object-contain"
                        />
                        <div className="min-w-0">
                          <p className="truncate font-medium">{course.title}</p>
                          <p className="truncate text-[13px] text-muted">
                            {tWorlds(world.slug)}
                          </p>
                        </div>
                      </div>
                    </td>
                    <td className="num px-3 py-3 text-right">
                      {format.number(course.students ?? 0)}
                    </td>
                    <td className="px-5 py-3">
                      {percent === null ? (
                        <span className="text-[13px] text-muted">
                          {t("noLessons")}
                        </span>
                      ) : (
                        <div className="flex items-center gap-3">
                          <div
                            role="progressbar"
                            aria-valuenow={percent}
                            aria-valuemin={0}
                            aria-valuemax={100}
                            aria-label={`${course.title}: ${t("progress")}`}
                            className="h-1.5 flex-1 overflow-hidden rounded-full bg-accent-track"
                          >
                            <div
                              className="h-full rounded-full bg-positive"
                              style={{ width: `${percent}%` }}
                            />
                          </div>
                          <span className="num w-10 text-right font-medium">
                            {percent}%
                          </span>
                        </div>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}

/** Số ngày từ hôm nay (lịch trung tâm, "2026-11-17") tới hạn `LocalDate` "2026-12-01", không âm. Đọc theo UTC để không lệch một ngày. */
function daysUntil(deadline: string | undefined, today: string): number {
  const to = /^(\d{4})-(\d{2})-(\d{2})$/.exec(deadline ?? "");
  const from = /^(\d{4})-(\d{2})-(\d{2})$/.exec(today);
  if (!to || !from) return 0;
  const days =
    (Date.UTC(Number(to[1]), Number(to[2]) - 1, Number(to[3])) -
      Date.UTC(Number(from[1]), Number(from[2]) - 1, Number(from[3]))) /
    86_400_000;
  return Math.max(0, Math.round(days));
}

/** Số tuần ISO của một ngày thứ Hai `LocalDate` ("2026-11-09" là T46), tính theo UTC. */
function isoWeek(date: string | undefined): number {
  const match = date ? /^(\d{4})-(\d{2})-(\d{2})$/.exec(date) : null;
  if (!match) return 0;
  const thursday = new Date(
    Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])),
  );
  // Thứ Năm của tuần quyết định tuần ISO thuộc năm nào; thứ Hai + 3 ngày là thứ Năm.
  thursday.setUTCDate(thursday.getUTCDate() + 3);
  const newYear = Date.UTC(thursday.getUTCFullYear(), 0, 1);
  return Math.floor((thursday.getTime() - newYear) / (7 * 86_400_000)) + 1;
}
