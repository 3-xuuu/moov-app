"use client";

import { useFormatter, useTranslations } from "next-intl";
import Link from "next/link";
import { platformUrl } from "@/shared/urls";
import { useOrigin } from "@/shared/useOrigin";
import {
  BUTTON_BASE,
  CREDIT_BUTTON,
  SECONDARY_BUTTON,
} from "@/shared/ui/Button";
import { CheckIcon, CloseIcon, LockIcon, PlusIcon } from "@/shared/ui/icons";
import { useNow } from "@/features/student/ui/hub/queries";
import { packageFor, useTopupOptions, useWallet } from "./queries";

/**
 * Trung tâm bị khoá tạo mã (Figma V5-16), ở màn Mã kích hoạt cho chủ trung tâm. Lý do `MIN_TOPUP` (chưa nạp đủ mức tối
 * thiểu): nút nạp đúng gói nhỏ nhất đủ bù phần còn thiếu; nạp xong api gỡ khoá ngay. Lý do khác do Moov đặt: chỉ liên hệ
 * Moov. Có dải đỏ ở đầu (số ngày chưa nạp, nút nạp) rồi khối giải thích với linh vật hộp quà, như Figma.
 */
export function IssuingBlocked({
  reason,
}: {
  reason: string | null | undefined;
}) {
  const t = useTranslations("centerAdmin.wallet.blocked");
  const format = useFormatter();
  const origin = useOrigin();
  const minTopup = reason === "MIN_TOPUP";
  const wallet = useWallet(minTopup);
  const options = useTopupOptions(minTopup);
  const min = wallet.data?.minTopup;
  const pkg =
    options.data && min
      ? packageFor(options.data.packages ?? [], min.shortfall ?? 0)
      : null;

  // Số ngày đã quá hạn nạp (lịch trình duyệt, đủ cho dòng thông báo; số chính xác nằm ở màn Ví). `useNow` là null lúc render ở server.
  const now = useNow();
  const overdueDays =
    min?.overdue && min.deadline && now !== null
      ? Math.max(
          0,
          Math.round(
            (now - Date.parse(`${min.deadline}T00:00:00Z`)) / 86_400_000,
          ),
        )
      : 0;
  const topUpHref = pkg
    ? `/admin/wallet/topup?credits=${pkg}`
    : "/admin/wallet/topup";

  return (
    <>
      <div
        role="status"
        className="flex flex-wrap items-center gap-x-4 gap-y-3 rounded-[var(--radius-card)] bg-pill-negative-bg px-5 py-3.5 text-sm text-pill-negative-ink"
      >
        <span aria-hidden="true">
          <LockIcon />
        </span>
        <p className="min-w-0 flex-1 basis-80">
          <b>{t("bannerTitle")}</b>{" "}
          {minTopup && overdueDays > 0
            ? t("bannerDays", {
                days: overdueDays,
                credits: format.number(min?.periodCredits ?? 0),
              })
            : t("bannerOther")}
        </p>
        {minTopup ? (
          <Link href={topUpHref} className={`${BUTTON_BASE} ${CREDIT_BUTTON}`}>
            <PlusIcon />
            {pkg ? t("topUpN", { credits: format.number(pkg) }) : t("topUp")}
          </Link>
        ) : null}
      </div>
      <section
        aria-labelledby="issuing-blocked"
        className="grid gap-6 rounded-[var(--radius-card)] border border-pill-negative-bg bg-surface p-6 sm:grid-cols-[120px_minmax(0,1fr)] lg:grid-cols-[180px_minmax(0,1fr)] lg:p-8"
      >
        {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */}
        <img
          src="/site/mascot-empty.webp"
          alt=""
          width={480}
          height={486}
          className="mx-auto hidden h-auto w-[110px] sm:block lg:w-[160px]"
        />
        <div>
          <h2 id="issuing-blocked" className="text-2xl leading-8 font-bold">
            {minTopup ? t("titleMin") : t("titleOther")}
          </h2>
          <p className="mt-2 max-w-[560px] text-sm text-muted">
            {minTopup && min && (min.periodCredits ?? 0) > 0
              ? t("bodyMin", {
                  credits: format.number(min.periodCredits ?? 0),
                  period: min.period ?? "MONTH",
                  shortfall: format.number(min.shortfall ?? 0),
                })
              : minTopup
                ? t("bodyMinShort")
                : t("bodyOther")}
          </p>
          <ul className="mt-4 flex flex-col gap-2 text-sm">
            <li className="flex items-center gap-2.5">
              <span className="text-positive">
                <CheckIcon />
              </span>
              {t("studentsKeepLearning")}
            </li>
            <li className="flex items-center gap-2.5">
              <span className="text-positive">
                <CheckIcon />
              </span>
              {t("batchesStillWork")}
            </li>
            <li className="flex items-center gap-2.5">
              <span className="text-negative">
                <CloseIcon />
              </span>
              {t("noNewBatches")}
            </li>
          </ul>
          <div className="mt-5 flex flex-wrap gap-2.5">
            {minTopup ? (
              <Link
                href={
                  pkg
                    ? `/admin/wallet/topup?credits=${pkg}`
                    : "/admin/wallet/topup"
                }
                className={`${BUTTON_BASE} ${CREDIT_BUTTON}`}
              >
                <PlusIcon />
                {pkg
                  ? t("topUpN", { credits: format.number(pkg) })
                  : t("topUp")}
              </Link>
            ) : null}
            {origin ? (
              <a
                href={platformUrl(origin, "/contact?from=educators")}
                className={`${BUTTON_BASE} ${SECONDARY_BUTTON}`}
              >
                {t("contact")}
              </a>
            ) : null}
          </div>
        </div>
      </section>
    </>
  );
}
