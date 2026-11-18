'use client';

import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient, type InfiniteData } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useId, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { BUTTON_BASE, Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { DownloadButton } from '@/shared/ui/DownloadButton';
import { AlertIcon, CloseIcon, DownloadIcon, MailIcon, PrinterIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useDebounced } from '@/shared/useDebounced';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from './AdminContext';
import { batchNumber } from './CodesScreen';
import { useIssueOptions } from './issueOptions';

type Batch = components['schemas']['BatchView'];
type CodePage = components['schemas']['PageResponseCodeView'];
type Code = components['schemas']['CodeView'];
type Cancelled = components['schemas']['Cancelled'];
type SendResult = components['schemas']['Result'];

const PAGE_SIZE = 100;
/** Màu nhãn trạng thái mã khớp thanh tình trạng ở danh sách (Figma V5-07): đang học xanh lá, chưa dùng xanh dương, hết hạn đỏ, huỷ xám. */
const TONES = { AVAILABLE: 'accent', ACTIVATED: 'positive', CANCELLED: 'neutral', EXPIRED: 'negative' } as const;
const DOTS = { learning: 'bg-positive', unused: 'bg-accent', expired: 'bg-negative', cancelled: 'bg-control' } as const;
const TABS = ['ALL', 'AVAILABLE', 'ACTIVATED', 'EXPIRED', 'CANCELLED'] as const;
type Tab = (typeof TABS)[number];

/**
 * Một lô mã (Figma V5-07): thông tin lô, bốn thẻ số, tải Excel và PDF thẻ in, gửi mã cho phụ huynh (cả danh sách ở màn riêng, hoặc
 * từng mã ngay trong bảng; A3), danh sách mã có học sinh (dạng che), ngày kích hoạt và hạn học, lọc theo trạng thái và tìm theo mã;
 * huỷ mã chưa dùng (chỉ chủ trung tâm) qua hộp xác nhận nói rõ credit hoàn lại.
 */
export function CodeBatchScreen({ batchId }: { batchId: string }) {
  const tDetail = useTranslations('centerAdmin.codes.detail');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const isOwner = useAdminSession().role === 'OWNER';
  const [notice, setNotice] = useState<string | null>(null);
  const [tab, setTab] = useState<Tab>('ALL');
  const [search, setSearch] = useState('');
  const searchId = useId();
  const q = useDebounced(search.trim(), 300);
  const batch = useQuery({ queryKey: ['admin', 'code-batch', batchId], queryFn: () => api.get<Batch>(`/api/admin/code-batches/${batchId}`) });
  useShellCrumb(batch.data ? tDetail('crumb', { number: batchNumber(batch.data.number) }) : null);

  const codesKey = ['admin', 'code-batch', batchId, 'codes'] as const;
  const codes = useInfiniteQuery({
    queryKey: [...codesKey, tab, q],
    queryFn: ({ pageParam }) =>
      api.get<CodePage>(`/api/admin/code-batches/${batchId}/codes`, { page: pageParam, size: PAGE_SIZE, status: tab === 'ALL' ? undefined : tab, q: q || undefined }),
    initialPageParam: 0,
    getNextPageParam: (last) => (((last.page ?? 0) + 1) * PAGE_SIZE < (last.total ?? 0) ? (last.page ?? 0) + 1 : undefined),
    // Đổi tab hay gõ tìm: giữ bảng cũ trên màn tới khi bảng mới về (không nháy trống, không nhảy cuộn).
    placeholderData: keepPreviousData,
  });
  const rows: Code[] = codes.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const total = codes.data?.pages[0]?.total ?? 0;
  // Số dư để nói "1.240 thành 1.241" trong hộp huỷ mã (chỉ chủ trung tâm đọc được).
  const options = useIssueOptions(isOwner);
  const [cancelling, setCancelling] = useState<Code | null>(null);

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batch', batchId] });
    void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batches'] });
  };
  const cancel = useMutation({
    mutationFn: (code: Code) => api.post<Cancelled>(`/api/admin/codes/${code.id}/cancel`),
    onSuccess: (result) => {
      setCancelling(null);
      setNotice(tDetail('cancelledNotice', { credit: result.refundedCredits ?? 0 }));
      void queryClient.invalidateQueries({ queryKey: codesKey });
      void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batches', 'options'] });
      refresh();
    },
  });
  // Đóng hộp huỷ và xoá lỗi cũ khi mở lại.
  useEffect(() => {
    if (cancelling === null) cancel.reset();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- chỉ theo `cancelling`; `cancel` là đối tượng mới mỗi lần render
  }, [cancelling]);

  if (batch.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (batch.isError) {
    return (
      <div className="flex max-w-[420px] flex-col items-start gap-3">
        <Notice tone="error">{errorText(batch.error)}</Notice>
        <Button onClick={() => batch.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }

  const b = batch.data;
  const counts = b.counts;
  const per = b.creditPerCode ?? 0;
  const date = (iso: string | undefined) => (iso ? format.dateTime(new Date(iso), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—');
  const term = b.expiresAt ? tDetail('termIssue', { n: b.durationMonths ?? 0, date: date(b.expiresAt) }) : tDetail('term', { n: b.durationMonths ?? 0 });
  const tabCount = (value: Tab): number =>
    value === 'ALL'
      ? (b.quantity ?? 0)
      : value === 'AVAILABLE'
        ? (counts?.available ?? 0)
        : value === 'ACTIVATED'
          ? (counts?.activated ?? 0)
          : value === 'EXPIRED'
            ? (counts?.expired ?? 0)
            : (counts?.cancelled ?? 0);
  const balance = options.data?.creditBalance;

  return (
    <div>
      <Link href="/admin/codes" className="inline-flex items-center gap-1 text-sm font-semibold text-accent-ink hover:underline">
        ← {tDetail('back')}
      </Link>
      <div className="mt-2 flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="min-w-0 flex-1 basis-[420px]">
          <h1 className="text-[28px] leading-9 font-semibold tracking-[-0.01em]">{tDetail('title', { number: batchNumber(b.number), course: b.courseTitle ?? '' })}</h1>
          <p className="mt-1 text-sm text-muted">
            {b.createdByName
              ? tDetail('meta', { date: date(b.createdAt), name: b.createdByName, quantity: b.quantity ?? 0, term, per })
              : tDetail('metaNoName', { date: date(b.createdAt), quantity: b.quantity ?? 0, term, per })}
            {b.label ? ` · ${b.label}` : ''}
          </p>
        </div>
        <div className="flex flex-wrap items-start gap-2">
          <DownloadButton path={`/api/admin/code-batches/${batchId}/export.xlsx`} label={tDetail('excel')} pendingLabel={tDetail('downloading')} icon={<DownloadIcon />} />
          {/* Mở trang Thẻ in (xem trước và tuỳ chọn, Figma V5-09); tải PDF làm ở đó. */}
          <Link href={`/admin/codes/${batchId}/print`} className={`${BUTTON_BASE} ${SECONDARY_BUTTON}`}>
            <PrinterIcon />
            {tDetail('pdf', { count: counts?.available ?? 0 })}
          </Link>
          {/* Còn mã chưa gửi lần nào (lô chưa quá hạn) mới có gì để gửi cho phụ huynh mới. */}
          {(counts?.unsent ?? 0) > 0 ? (
            <Link href={`/admin/codes/${batchId}/send`} className={`${BUTTON_BASE} bg-primary text-white hover:bg-black`}>
              <MailIcon />
              {tDetail('sendEmailShort')}
            </Link>
          ) : null}
        </div>
      </div>
      <p className="mt-2 text-xs text-muted">{tDetail('secretNote')}</p>

      <div className="mt-5 grid grid-cols-2 gap-4 lg:grid-cols-4">
        <Stat dot={DOTS.learning} label={tDetail('stat.learning')} value={counts?.activated ?? 0} />
        <Stat dot={DOTS.unused} label={tDetail('stat.unused')} value={counts?.available ?? 0} />
        <Stat dot={DOTS.expired} label={tDetail('stat.expired')} value={counts?.expired ?? 0} />
        <Stat dot={DOTS.cancelled} label={tDetail('stat.cancelled', { credit: format.number((counts?.cancelled ?? 0) * per) })} value={counts?.cancelled ?? 0} />
      </div>

      <div className="mt-5 rounded-[var(--radius-card)] border border-border bg-surface">
        <div className="flex flex-wrap items-center gap-3 p-4">
          <div className="min-w-[200px] flex-1 basis-60 lg:max-w-[280px]">
            <label htmlFor={searchId} className="sr-only">
              {tDetail('searchCode')}
            </label>
            <input
              id={searchId}
              type="search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder={tDetail('searchCode')}
              className="h-10 w-full rounded-[10px] border border-control bg-surface px-3 text-base placeholder:text-muted focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent sm:text-sm"
            />
          </div>
          <div role="group" aria-label={tDetail('filterStatus')} className="flex min-w-0 flex-wrap gap-2">
            {TABS.map((value) => (
              <button
                key={value}
                type="button"
                aria-pressed={tab === value}
                onClick={() => setTab(value)}
                className={`inline-flex h-9 items-center gap-2 rounded-full border px-3.5 text-[13px] font-semibold whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                  tab === value ? 'border-primary bg-primary text-white' : 'border-control bg-surface text-ink hover:bg-raised'
                }`}
              >
                {tDetail(`tab.${value}`)}
                <span className="num font-bold">{tabCount(value)}</span>
              </button>
            ))}
          </div>
        </div>

        {notice ? (
          <div className="px-4 pb-3">
            <Notice tone="success">{notice}</Notice>
          </div>
        ) : null}
        {codes.isError ? (
          <div className="px-4 pb-3">
            <Notice tone="error">{errorText(codes.error)}</Notice>
          </div>
        ) : null}
        {codes.isSuccess && rows.length === 0 ? (
          <p className="border-t border-rule px-4 py-6 text-sm text-muted">{tDetail('noCodes')}</p>
        ) : (
          <div className="overflow-x-auto border-t border-rule">
            <table className="w-full min-w-[900px] border-collapse text-left text-sm">
              <thead>
                <tr className="h-11 border-b border-rule">
                  <th scope="col" className={`${TH} pl-5`}>{tDetail('code')}</th>
                  <th scope="col" className={TH}>{tDetail('status')}</th>
                  <th scope="col" className={TH}>{tDetail('student')}</th>
                  <th scope="col" className={TH}>{tDetail('activatedOn')}</th>
                  <th scope="col" className={TH}>{tDetail('expiresOn')}</th>
                  <th scope="col" className={`${TH} pr-5 text-right`}>{tDetail('actions')}</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((code) => (
                  <CodeRow
                    key={code.id}
                    code={code}
                    refundCredits={per}
                    canCancel={isOwner}
                    onAskCancel={() => setCancelling(code)}
                    onSent={(sent) => {
                      setNotice(tDetail('sentNotice', { seq: sent.seq ?? 0 }));
                      // Chỉ sửa đúng dòng vừa gửi trong các trang đã tải (không tải lại cả danh sách mã), rồi đọc lại số đếm của lô.
                      queryClient.setQueriesData<InfiniteData<CodePage>>({ queryKey: codesKey }, (old) =>
                        old ? { ...old, pages: old.pages.map((page) => ({ ...page, items: (page.items ?? []).map((item) => (item.id === sent.id ? { ...item, sentAt: sent.sentAt, sentCount: sent.sentCount } : item)) })) } : old,
                      );
                      void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batch', batchId], exact: true });
                      void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batch', batchId, 'send-plan'] });
                      void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batches'] });
                    }}
                  />
                ))}
              </tbody>
            </table>
          </div>
        )}
        {codes.hasNextPage ? (
          <div className="flex items-center justify-between border-t border-rule p-4">
            <span className="num text-sm text-muted">{tDetail('shown', { shown: rows.length, total })}</span>
            <Button onClick={() => codes.fetchNextPage()} pending={codes.isFetchingNextPage}>
              {tDetail('loadMore')}
            </Button>
          </div>
        ) : null}
      </div>

      {cancelling ? (
        <ConfirmDialog
          title={tDetail('cancelTitle')}
          icon={<AlertIcon />}
          subtitle={cancelling.code}
          confirmIcon={<CloseIcon />}
          confirmLabel={tDetail('cancelConfirm', { credit: per })}
          cancelLabel={tDetail('keepCode')}
          pending={cancel.isPending}
          error={cancel.isError ? errorText(cancel.error) : null}
          hint={tDetail('cancelHint')}
          onConfirm={() => cancel.mutate(cancelling)}
          onCancel={() => setCancelling(null)}
        >
          <p>
            {tDetail('cancelBody')}{' '}
            {balance === undefined
              ? tDetail('cancelRefund', { credit: per })
              : tDetail('cancelRefundBalance', { credit: per, from: format.number(balance), to: format.number(balance + per) })}{' '}
            {tDetail('cancelUndo')}
          </p>
        </ConfirmDialog>
      ) : null}
    </div>
  );
}

function Stat({ dot, label, value }: { dot: string; label: string; value: number }) {
  const format = useFormatter();
  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <p className="flex items-center gap-2 text-sm text-muted">
        <i aria-hidden="true" className={`size-2.5 rounded-full ${dot}`} />
        {label}
      </p>
      <p className="num mt-2 text-4xl leading-10 font-bold">{format.number(value)}</p>
    </section>
  );
}

const TH = 'px-3 text-[11px] font-bold tracking-[0.06em] text-muted uppercase';

type RowProps = { code: Code; refundCredits: number; canCancel: boolean; onAskCancel: () => void; onSent: (sent: Code) => void };

function CodeRow({ code, refundCredits, canCancel, onAskCancel, onSent }: RowProps) {
  const tDetail = useTranslations('centerAdmin.codes.detail');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [sending, setSending] = useState(false);
  const [email, setEmail] = useState('');
  const status = (code.status ?? 'AVAILABLE') as keyof typeof TONES;
  const date = (iso: string | undefined) => (iso ? format.dateTime(new Date(iso), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—');
  // Mã hết hạn (lô tính từ ngày cấp) vẫn là AVAILABLE trong DB nên huỷ được để lấy lại credit; mã đã có học sinh nhập thì không.
  // `activatedAt` (không phải `student`, chỉ để hiển thị) cho biết mã đã có người dùng hay chưa.
  const cancellable = status === 'AVAILABLE' || (status === 'EXPIRED' && !code.activatedAt);
  // Chỉ mã còn dùng được mới gửi được (api: CODE_NOT_SENDABLE). TEACHER cũng gửi được (B7).
  const sendable = status === 'AVAILABLE';
  const sentCount = code.sentCount ?? 0;

  const send = useMutation({
    mutationFn: (to: string) => api.post<SendResult>(`/api/admin/codes/${code.id}/send`, { email: to }),
    onSuccess: () => {
      setSending(false);
      setEmail('');
      // Api chỉ trả kết quả (không trả dòng mã): dựng dòng mới tại chỗ, ngày gửi lấy giờ máy cho tới lần tải lại sau.
      onSent({ ...code, sentAt: new Date().toISOString(), sentCount: sentCount + 1 });
    },
  });

  return (
    <>
      <tr className="border-b border-rule align-middle last:border-b-0">
        <td className="pl-5 py-3">
          <span className="num font-mono text-[15px] font-bold tracking-wide whitespace-nowrap">{code.code}</span>
          <span className="sr-only"> {tDetail('number')} {code.seq}</span>
        </td>
        <td className="px-3 py-3">
          <StatusPill tone={TONES[status] ?? 'neutral'}>{tDetail(`tab.${status}`)}</StatusPill>
          {code.sentAt ? (
            <span className="num mt-0.5 block text-xs text-muted">{tDetail('sentAt', { date: date(code.sentAt), n: sentCount })}</span>
          ) : null}
        </td>
        <td className="num px-3 py-3 whitespace-nowrap">{code.student ?? '—'}</td>
        <td className="num px-3 py-3 whitespace-nowrap text-muted">{date(code.activatedAt)}</td>
        <td className="num px-3 py-3 whitespace-nowrap text-muted">{date(code.accessEnd)}</td>
        <td className="pr-5 py-3 text-right">
          {sending ? null : (
            <span className="inline-flex flex-wrap items-center justify-end gap-x-1 gap-y-1">
              {sendable ? (
                <Button
                  variant="ghost"
                  className="h-9 px-2"
                  aria-label={tDetail(sentCount > 0 ? 'resendLabel' : 'sendLabel', { seq: code.seq ?? 0 })}
                  onClick={() => {
                    send.reset();
                    setSending(true);
                  }}
                >
                  {sentCount > 0 ? tDetail('resend') : tDetail('send')}
                </Button>
              ) : null}
              {cancellable && canCancel ? (
                <button
                  type="button"
                  aria-label={tDetail('cancelLabel', { seq: code.seq ?? 0 })}
                  onClick={onAskCancel}
                  className="inline-flex h-9 items-center gap-1.5 rounded-[var(--radius-control)] border border-[color-mix(in_srgb,var(--negative)_35%,white)] bg-pill-negative-bg px-3 text-[13px] font-semibold text-negative hover:brightness-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-negative"
                >
                  <CloseIcon />
                  {tDetail('cancelRefundShort', { credit: refundCredits })}
                </button>
              ) : status === 'CANCELLED' ? (
                <span className="text-[13px] text-muted">{tDetail('refunded', { credit: refundCredits })}</span>
              ) : !cancellable ? (
                <span className="text-[13px] text-muted">{tDetail('cannotCancel')}</span>
              ) : null}
            </span>
          )}
        </td>
      </tr>
      {sending ? (
        <tr>
          <td colSpan={6} className="px-4 pb-3">
            <form
              className="flex flex-wrap items-end gap-3 rounded-[var(--radius-card)] bg-raised px-4 py-3 text-sm"
              onSubmit={(event) => {
                event.preventDefault();
                if (email.trim()) send.mutate(email.trim());
              }}
            >
              <div className="min-w-0 flex-1 basis-56">
                <TextField label={tDetail('sendEmail', { seq: code.seq ?? 0 })} type="email" autoComplete="off" required maxLength={254} value={email} onChange={(event) => setEmail(event.target.value)} />
              </div>
              <span className="flex gap-2">
                <Button type="submit" variant="primary" pending={send.isPending}>
                  {tDetail('sendSubmit')}
                </Button>
                <Button variant="ghost" onClick={() => setSending(false)}>
                  {tDetail('keep')}
                </Button>
              </span>
              {sentCount > 0 ? <span className="w-full text-xs text-muted">{tDetail('resendHint')}</span> : null}
              {send.isError ? (
                <span className="w-full text-negative" role="alert">
                  {errorText(send.error)}
                </span>
              ) : null}
            </form>
          </td>
        </tr>
      ) : null}
    </>
  );
}
