"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useFormatter, useTranslations } from "next-intl";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useId, useState } from "react";
import { api } from "@/shared/api/http";
import type { components } from "@/shared/api/schema";
import { Button } from "@/shared/ui/Button";
import {
  AlertIcon,
  ArrowRightIcon,
  ChevronDownIcon,
  CopyIcon,
  MailIcon,
} from "@/shared/ui/icons";
import { Notice } from "@/shared/ui/Notice";
import { useShellCrumb } from "@/shared/ui/shellCrumb";
import { StatusPill } from "@/shared/ui/StatusPill";
import { useErrorMessage } from "@/shared/ui/useErrorMessage";
import { useAdminSession } from "../AdminContext";
import { batchNumber } from "../CodesScreen";
import { parseRecipients } from "./recipients";
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';

type Batch = components["schemas"]["BatchView"];
type SendPlan = components["schemas"]["SendPlan"];
type SendResponse = components["schemas"]["SendBatchResponse"];
type Outcome = NonNullable<components["schemas"]["Result"]["result"]>;
/** Kết quả của một dòng: của api, hoặc của màn hình (sai định dạng, không còn mã để gán). */
type RowOutcome = Outcome | "NO_CODE";

const SAMPLE_CODE = "XXXX-XXXX-XXXX-XXXX";
/**
 * Kết quả nên đưa lại vào ô để gửi tiếp (với mã khác, hoặc sau khi sửa địa chỉ). Không gồm ALREADY_SENT: mã đó đã đi (lần bấm trước
 * mất phản hồi, hay người khác vừa gửi), gửi tiếp là phát thêm một mã trả tiền cho cùng một nhà.
 */
const RETRY: RowOutcome[] = [
  "INVALID_EMAIL",
  "NOT_FOUND",
  "NOT_AVAILABLE",
  "COOLDOWN",
  "RATE_LIMITED",
  "NO_CODE",
];
const TONE: Record<
  RowOutcome,
  "positive" | "negative" | "warning" | "neutral"
> = {
  SENT: "positive",
  INVALID_EMAIL: "negative",
  NOT_FOUND: "negative",
  NOT_AVAILABLE: "warning",
  COOLDOWN: "warning",
  RATE_LIMITED: "warning",
  ALREADY_SENT: "neutral",
  NO_CODE: "warning",
};

/** Một lần gửi: mỗi dòng hợp lệ đã gán một mã, dòng thừa không có mã, dòng sai định dạng. Giữ nguyên khi gửi lỗi để gửi lại. */
type Attempt = {
  pairs: { key: string; email: string; seq: number }[];
  leftovers: { key: string; email: string }[];
  invalid: { key: string; raw: string }[];
};
type ResultRow = {
  key: string;
  label: string;
  seq: number | null;
  outcome: RowOutcome;
};

const planKey = (batchId: string) =>
  ["admin", "code-batch", batchId, "send-plan"] as const;
const fetchPlan = (batchId: string) =>
  api.get<SendPlan>(`/api/admin/code-batches/${batchId}/send-plan`);

/**
 * Gửi mã cho phụ huynh qua email (A3, Figma V5-08; api B7). Dán danh sách email, mỗi dòng nhận một mã CHƯA GỬI LẦN NÀO của lô
 * (`send-plan`; api chỉ gửi mã chưa gửi theo danh sách, mã đã gửi trả ALREADY_SENT): một mã không tới hai nhà. Mã gán ngay lúc
 * bấm gửi từ kế hoạch mới đọc; gửi lỗi (mất phản hồi) thì giữ NGUYÊN các cặp mã–email và gửi lại đúng chúng, nên nhà đã nhận thư
 * không nhận thêm mã thứ hai. Lô đã tải Excel hay PDF thẻ in thì bắt xác nhận: mã trong file có thể đã phát tay.
 *
 * Moov không lưu địa chỉ phụ huynh: chỉ nằm trong hàng đợi thư, xoá sau khi gửi (AGENTS.md, Code Engine).
 * Khác Figma: kênh Zalo ZNS (GĐ2) và "Sao chép thủ công" chỉ hiện, chưa dùng được (Excel, PDF thẻ in có ở chi tiết lô); không tải Excel
 * lên (dán cột Excel vào ô là được); không "Gửi thư cho tôi" (sẽ tiêu một mã thật); thư không có QR và các bước hướng dẫn (mẫu thư ở api).
 */
export function SendCodesScreen({ batchId }: { batchId: string }) {
  const t = useTranslations("centerAdmin.codes.send");
  const tCommon = useTranslations("common");
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const listId = useId();
  const router = useRouter();
  useShellCrumb(t("crumb"));
  const [text, setText] = useState("");
  const [confirmed, setConfirmed] = useState(false);
  const [attempt, setAttempt] = useState<Attempt | null>(null);
  const [results, setResults] = useState<ResultRow[] | null>(null);
  // Dòng hợp lệ bỏ tích thì không gửi (Figma V5-08: mỗi dòng có ô tích).
  const [excluded, setExcluded] = useState<ReadonlySet<string>>(new Set());

  const batch = useQuery({
    queryKey: ["admin", "code-batch", batchId],
    queryFn: () => api.get<Batch>(`/api/admin/code-batches/${batchId}`),
  });
  const plan = useQuery({
    queryKey: planKey(batchId),
    queryFn: () => fetchPlan(batchId),
  });
  // Các lô còn mã chưa gửi, để chọn lô khác ngay trên màn này.
  const batches = useQuery({
    queryKey: ["admin", "code-batches", "send-targets"],
    queryFn: () =>
      api.get<components["schemas"]["PageResponseBatchView"]>(
        "/api/admin/code-batches",
        { size: 100 },
      ),
  });

  const send = useMutation({
    /** `previous`: lần gửi lỗi trước, gửi lại đúng nó. Không có thì gán mã mới từ kế hoạch vừa đọc (người khác có thể vừa gửi). */
    mutationFn: async ({
      previous,
      rows,
    }: {
      previous: Attempt | null;
      rows: Pick<Attempt, "invalid"> & {
        valid: { key: string; email: string }[];
      };
    }): Promise<ResultRow[]> => {
      let current = previous;
      if (!current) {
        const fresh = await queryClient.fetchQuery({
          queryKey: planKey(batchId),
          queryFn: () => fetchPlan(batchId),
          staleTime: 0,
        });
        const seqs = (fresh.codes ?? []).flatMap((code) =>
          code.seq == null ? [] : [code.seq],
        );
        current = {
          pairs: rows.valid
            .slice(0, seqs.length)
            .map((row, index) => ({ ...row, seq: seqs[index] ?? 0 })),
          leftovers: rows.valid.slice(seqs.length),
          invalid: rows.invalid,
        };
        // Giữ lại TRƯỚC khi gửi: mất phản hồi thì gửi lại đúng các cặp này.
        setAttempt(current);
      }
      const response =
        current.pairs.length > 0
          ? await api.post<SendResponse>(
              `/api/admin/code-batches/${batchId}/send`,
              {
                items: current.pairs.map(({ seq, email }) => ({ seq, email })),
              },
            )
          : { results: [] };
      const outcomes = new Map(
        (response.results ?? []).map((r) => [r.seq, r.result]),
      );
      return [
        ...current.pairs.map((row): ResultRow => ({
          key: row.key,
          label: row.email,
          seq: row.seq,
          outcome: outcomes.get(row.seq) ?? "NOT_FOUND",
        })),
        ...current.leftovers.map((row): ResultRow => ({
          key: row.key,
          label: row.email,
          seq: null,
          outcome: "NO_CODE",
        })),
        ...current.invalid.map((row): ResultRow => ({
          key: row.key,
          label: row.raw,
          seq: null,
          outcome: "INVALID_EMAIL",
        })),
      ];
    },
    onSuccess: (rows) => {
      setResults(rows);
      setAttempt(null);
    },
    // Mã vừa gửi không còn trong kế hoạch; số đếm của lô, dòng "Đã gửi" ở chi tiết lô cũng đổi.
    onSettled: () => {
      void queryClient.invalidateQueries({
        queryKey: ["admin", "code-batch", batchId],
      });
      void queryClient.invalidateQueries({
        queryKey: ["admin", "code-batches"],
      });
    },
  });

  const back = (
    <Link
      href={`/admin/codes/${batchId}`}
      className="text-sm text-muted underline-offset-2 hover:underline"
    >
      ← {t("back")}
    </Link>
  );
  if (batch.isPending)
    return <p className="text-sm text-muted">{tCommon("loading")}</p>;
  if (batch.isError) {
    return (
      <div className="flex max-w-[420px] flex-col items-start gap-3">
        {back}
        <LoadError error={batch.error} onRetry={() => batch.refetch()} />
      </div>
    );
  }

  const b = batch.data;
  const recipients = parseRecipients(text);
  const valid = recipients.flatMap((r) =>
    r.email === null || excluded.has(r.key)
      ? []
      : [{ key: r.key, email: r.email }],
  );
  const invalid = recipients.flatMap((r) =>
    r.email === null ? [{ key: r.key, raw: r.raw }] : [],
  );
  const codes = plan.data?.codes ?? [];
  const remaining = plan.data?.remaining ?? 0;
  const exportedAt = plan.data?.exportedAt;
  const assignable = Math.min(valid.length, codes.length);
  const seqOf = new Map(
    valid.slice(0, codes.length).map((r, index) => [r.key, codes[index]?.seq]),
  );
  const needsConfirm = Boolean(exportedAt) && !confirmed;

  function retry(rows: ResultRow[]) {
    setText(
      rows
        .filter((row) => RETRY.includes(row.outcome))
        .map((row) => row.label)
        .join("\n"),
    );
    setResults(null);
    send.reset();
  }

  const sendable = (batches.data?.items ?? []).filter(
    (item) => item.id === batchId || (item.counts?.unsent ?? 0) > 0,
  );

  return (
    <div>
      {back}
      <h1 className="mt-2 text-[28px] leading-9 font-semibold tracking-[-0.01em]">
        {t("title")}
      </h1>
      <p className="mt-1 text-sm text-muted">{t("subtitle")}</p>

      {/* grid-cols-[minmax(0,1fr)] cả ở điện thoại: cột `auto` co theo nội dung dài nhất (mã, dòng "Gửi từ") và làm cả trang tràn ngang. */}
      <div className="mt-6 grid grid-cols-[minmax(0,1fr)] items-start gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.05fr)]">
        <div className="flex flex-col gap-4">
          <section
            aria-labelledby="send-channel"
            className="rounded-[var(--radius-card)] border border-border bg-surface p-5"
          >
            <h2 id="send-channel" className="text-lg font-semibold">
              {t("channel")}
            </h2>
            <div className="mt-3 inline-flex flex-wrap gap-1 rounded-[10px] bg-raised p-1">
              <span
                aria-current="true"
                className="inline-flex h-10 items-center gap-2 rounded-[8px] bg-surface px-3.5 text-sm font-semibold shadow-sm"
              >
                <MailIcon />
                {t("channelEmail")}
              </span>
              <span
                aria-disabled="true"
                className="inline-flex h-10 items-center gap-2 rounded-[8px] px-3.5 text-sm font-semibold text-muted"
              >
                {t("channelZalo")}
                <span className="rounded-[5px] bg-accent px-1.5 py-0.5 text-[11px] font-bold text-white">
                  {t("phase2")}
                </span>
              </span>
              <span
                aria-disabled="true"
                className="inline-flex h-10 items-center gap-2 rounded-[8px] px-3.5 text-sm font-semibold text-muted"
              >
                <CopyIcon />
                {t("channelManual")}
              </span>
            </div>
          </section>

          <section
            aria-labelledby="send-batch"
            className="rounded-[var(--radius-card)] border border-border bg-surface p-5"
          >
            <h2 id="send-batch" className="text-lg font-semibold">
              {t("batch")}
            </h2>
            <div className="relative mt-3">
              <label htmlFor="send-batch-select" className="sr-only">
                {t("batch")}
              </label>
              <select
                id="send-batch-select"
                value={batchId}
                onChange={(event) =>
                  router.push(`/admin/codes/${event.target.value}/send`)
                }
                className="h-12 w-full appearance-none rounded-[10px] border border-control bg-surface pr-10 pl-3 text-sm outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
              >
                {(sendable.length > 0 ? sendable : [b]).map((item) => (
                  <option key={item.id} value={item.id}>
                    {batchNumber(item.number)} · {item.courseTitle} ·{" "}
                    {t("remaining", {
                      n:
                        item.id === batchId
                          ? remaining
                          : (item.counts?.unsent ?? 0),
                    })}
                  </option>
                ))}
              </select>
              <span
                aria-hidden="true"
                className="pointer-events-none absolute top-1/2 right-3 -translate-y-1/2 text-muted"
              >
                <ChevronDownIcon />
              </span>
            </div>
            {plan.isError ? (
              <div className="mt-2 flex flex-wrap items-center gap-2">
                <span className="text-[13px] text-negative">
                  {errorText(plan.error)}
                </span>
                <Button
                  className="h-8 px-2"
                  onClick={() => plan.refetch()}
                  pending={plan.isFetching}
                >
                  {tCommon("retry")}
                </Button>
              </div>
            ) : null}
          </section>

          {results ? (
            <Results
              rows={results}
              onRetry={() => retry(results)}
              onNew={() => {
                setText("");
                setResults(null);
                send.reset();
              }}
            />
          ) : (
            <section
              aria-labelledby="send-list"
              className="rounded-[var(--radius-card)] border border-border bg-surface p-5"
            >
              <h2 id="send-list" className="text-base font-semibold">
                {t("list")}
              </h2>
              <label
                htmlFor={listId}
                className="mt-3 mb-1.5 block text-sm font-medium"
              >
                {t("emails")}
              </label>
              <textarea
                id={listId}
                value={text}
                rows={6}
                // Đang có một lần gửi chưa rõ kết quả: không sửa danh sách, gửi lại phải đúng các cặp mã–email cũ.
                readOnly={attempt !== null}
                aria-describedby={`${listId}-hint`}
                onChange={(event) => setText(event.target.value)}
                placeholder={t("placeholder")}
                className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 font-mono text-base outline-none read-only:bg-raised placeholder:font-body placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track"
              />
              <p id={`${listId}-hint`} className="mt-1.5 text-xs text-muted">
                {t("emailsHint")}
              </p>

              {recipients.length > 0 ? (
                <ul
                  aria-label={t("preview.rows")}
                  className="mt-4 max-h-[420px] divide-y divide-rule overflow-y-auto rounded-[var(--radius-control)] border border-border"
                >
                  {recipients.map((r) => {
                    const seq = attempt
                      ? attempt.pairs.find((p) => p.key === r.key)?.seq
                      : seqOf.get(r.key);
                    return (
                      <li
                        key={r.key}
                        className="flex items-center gap-3 px-3 py-2.5 text-sm"
                      >
                        <input
                          type="checkbox"
                          aria-label={r.email ?? r.raw}
                          checked={r.email !== null && !excluded.has(r.key)}
                          disabled={r.email === null || attempt !== null}
                          onChange={(event) => {
                            const next = new Set(excluded);
                            if (event.target.checked) next.delete(r.key);
                            else next.add(r.key);
                            setExcluded(next);
                          }}
                          className="size-[18px] shrink-0 accent-[var(--primary)]"
                        />
                        <span
                          className={`min-w-0 flex-1 truncate ${r.email ? "" : "text-muted"}`}
                        >
                          {r.email ?? r.raw}
                        </span>
                        {r.email === null ? (
                          <StatusPill tone="negative">
                            {t("invalid")}
                          </StatusPill>
                        ) : excluded.has(r.key) ? (
                          <StatusPill tone="neutral">{t("skipped")}</StatusPill>
                        ) : seq != null ? (
                          <StatusPill tone="accent">
                            <span aria-hidden="true">{t("oneCode")}</span>
                            <span className="sr-only">
                              {t("codeNumber", { seq })}
                            </span>
                          </StatusPill>
                        ) : (
                          <StatusPill tone="warning">{t("noCode")}</StatusPill>
                        )}
                      </li>
                    );
                  })}
                </ul>
              ) : null}
              <div className="mt-3 flex flex-col gap-2">
                {/* Không dùng tone lỗi: role=alert sẽ đọc lại mỗi lần gõ. */}
                {invalid.length > 0 ? (
                  <p className="flex items-start gap-2.5 rounded-[var(--radius-control)] border border-[color-mix(in_srgb,var(--negative)_30%,white)] bg-pill-negative-bg px-3.5 py-3 text-sm text-pill-negative-ink">
                    <span aria-hidden="true" className="mt-0.5 shrink-0">
                      <AlertIcon />
                    </span>
                    <span>
                      {t("invalidNotice", {
                        n: invalid.length,
                        list: invalid.map((r) => r.raw).join(", "),
                      })}
                    </span>
                  </p>
                ) : null}
                {valid.length > codes.length && plan.isSuccess ? (
                  <Notice tone="warning">
                    {codes.length < remaining
                      ? t("roundNotice", { n: plan.data.limit ?? codes.length })
                      : t("noCodeNotice", { n: valid.length - codes.length })}
                  </Notice>
                ) : null}
              </div>
            </section>
          )}
          <p className="text-xs text-muted">{t("privacy")}</p>
        </div>

        <div className="flex flex-col gap-4 lg:sticky lg:top-6">
          <EmailPreview
            code={codes[0]?.code ?? SAMPLE_CODE}
            course={b.courseTitle ?? ""}
          />
          {exportedAt && !results ? (
            <div className="rounded-[var(--radius-card)] bg-pill-warning-bg px-4 py-3 text-sm text-pill-warning-ink">
              <p>
                {t("exported", {
                  date: format.dateTime(new Date(exportedAt), {
                    day: "2-digit",
                    month: "2-digit",
                    year: "numeric",
                  }),
                })}
              </p>
              <label className="mt-2 flex items-start gap-2 font-medium">
                <input
                  type="checkbox"
                  checked={confirmed}
                  onChange={(event) => setConfirmed(event.target.checked)}
                  className="mt-0.5 size-4 shrink-0 accent-[var(--primary)]"
                />
                {t("exportedConfirm")}
              </label>
            </div>
          ) : null}
          {send.isError ? (
            <ErrorNotice error={send.error}>{attempt ? t('retryHint') : null}</ErrorNotice>
          ) : null}
          {results ? null : attempt && send.isError ? (
            <div className="flex flex-wrap justify-end gap-2">
              <Button
                onClick={() => {
                  // Bỏ lần gửi chưa rõ kết quả: mã đã đi (nếu có) sẽ không còn trong kế hoạch, gửi lại là mã khác.
                  setAttempt(null);
                  send.reset();
                }}
              >
                {t("discard")}
              </Button>
              <Button
                variant="primary"
                className="h-11"
                pending={send.isPending}
                onClick={() =>
                  send.mutate({ previous: attempt, rows: { valid, invalid } })
                }
              >
                {t("resubmit")}
              </Button>
            </div>
          ) : (
            <div className="flex flex-col items-end gap-2">
              <Button
                variant="primary"
                className="h-11"
                pending={send.isPending}
                disabled={assignable === 0 || needsConfirm}
                onClick={() =>
                  send.mutate({ previous: null, rows: { valid, invalid } })
                }
              >
                {t("submit", { n: assignable })}
                <ArrowRightIcon />
              </Button>
              <p className="text-right text-xs text-muted">{t("queueNote")}</p>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

/** Kết quả từng dòng sau khi gửi (cả dòng sai định dạng); dòng chưa gửi được đưa lại vào ô để sửa và gửi tiếp. */
function Results({
  rows,
  onRetry,
  onNew,
}: {
  rows: ResultRow[];
  onRetry: () => void;
  onNew: () => void;
}) {
  const t = useTranslations("centerAdmin.codes.send");
  const sentCount = rows.filter((row) => row.outcome === "SENT").length;
  const alreadyCount = rows.filter(
    (row) => row.outcome === "ALREADY_SENT",
  ).length;
  const retryCount = rows.filter((row) => RETRY.includes(row.outcome)).length;
  return (
    <section
      aria-labelledby="send-results"
      className="rounded-[var(--radius-card)] border border-border bg-surface p-5"
    >
      <h2 id="send-results" className="text-base font-semibold">
        {t("results")}
      </h2>
      <div className="mt-3 flex flex-col gap-2">
        <Notice tone={sentCount === rows.length ? "success" : "warning"}>
          {t("summary", { sent: sentCount, total: rows.length })}
        </Notice>
        {alreadyCount > 0 ? (
          <Notice tone="info">{t("alreadyNotice", { n: alreadyCount })}</Notice>
        ) : null}
      </div>
      <ul
        aria-label={t("results")}
        className="mt-4 max-h-[420px] divide-y divide-rule overflow-y-auto rounded-[var(--radius-control)] border border-border"
      >
        {rows.map((row) => (
          <li
            key={row.key}
            className="flex items-center justify-between gap-3 px-3 py-2.5 text-sm"
          >
            <span className="min-w-0">
              <span className="block truncate">{row.label}</span>
              {row.seq != null ? (
                <span className="num block text-xs text-muted">
                  {t("codeNumber", { seq: row.seq })}
                </span>
              ) : null}
            </span>
            <StatusPill tone={TONE[row.outcome]}>
              {t(`outcome.${row.outcome}`)}
            </StatusPill>
          </li>
        ))}
      </ul>
      <div className="mt-4 flex flex-wrap gap-2">
        {retryCount > 0 ? (
          <Button variant="primary" onClick={onRetry}>
            {t("retry", { n: retryCount })}
          </Button>
        ) : null}
        <Button onClick={onNew}>{t("newList")}</Button>
      </div>
    </section>
  );
}

/** Thư phụ huynh nhận, đúng mẫu `activation-code` của api (`EmailTemplates`): tiêu đề không có tên trung tâm (chống giả mạo). */
function EmailPreview({ code, course }: { code: string; course: string }) {
  const t = useTranslations("centerAdmin.codes.send.preview");
  const { name } = useAdminSession();
  return (
    <section
      aria-labelledby="send-preview"
      className="overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface"
    >
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 border-b border-rule bg-raised/50 px-5 py-3">
        <h2 id="send-preview" className="text-sm font-semibold">
          {t("title")}
        </h2>
        <p className="min-w-0 truncate text-[13px] text-muted">
          {t("from", { name, email: "no-reply@moovpark.com" })}
        </p>
      </div>
      <div className="px-6 py-5 text-sm leading-6">
        <div className="flex items-center gap-3 border-b border-rule pb-4">
          <span
            aria-hidden="true"
            className="grid size-11 flex-none place-items-center rounded-[10px] bg-site-orange text-lg font-bold text-site-night"
          >
            {name.trim().charAt(0).toUpperCase()}
          </span>
          <span className="min-w-0">
            <span className="block truncate text-base font-semibold">
              {name}
            </span>
            <span className="block text-[13px] text-muted">
              {t("subjectLabel")}: {t("subject")}
            </span>
          </span>
        </div>
        <p className="mt-4">{t("greeting")}</p>
        <p className="mt-2">
          {t.rich("intro", {
            center: name,
            course,
            b: (chunks) => <b>{chunks}</b>,
          })}
        </p>
        <div className="mt-4 rounded-[10px] border border-site-orange-line bg-site-orange-soft p-4">
          <p className="text-xs font-semibold text-site-orange-ink">
            {t("codeLabel")}
          </p>
          <p className="num mt-1 font-mono text-[22px] leading-8 font-bold tracking-[0.1em] break-all">
            {code}
          </p>
        </div>
        <span
          className="mt-4 inline-flex h-11 items-center rounded-[8px] bg-site-orange px-5 font-semibold text-site-night shadow-[0_2px_0_var(--site-orange-edge)]"
          aria-hidden="true"
        >
          {t("button")}
        </span>
        <p className="mt-4 text-[13px] text-muted">{t("footer")}</p>
      </div>
      <p className="border-t border-rule px-6 py-3 text-xs text-muted">
        {t("languageNote")}
      </p>
    </section>
  );
}
