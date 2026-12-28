'use client';

import { useFormatter, useLocale, useTranslations } from 'next-intl';
import { useState, type FormEvent, type ReactNode } from 'react';
import { ApiError } from '@/shared/api/http';
import { countryName } from '@/shared/countries';
import { Button } from '@/shared/ui/Button';
import { FormDialog } from '@/shared/ui/FormDialog';
import { CopyIcon, ReceiptIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useInvoice, useInvoiceChange, type InvoiceArea, type InvoiceRow } from '../queries';

/** Kết quả của lần xuất hay từ chối: {@code warning} khi đã ghi mà thư không gửi được (quá hạn mức). */
type Saved = { tone: 'success' | 'warning'; text: string };
import { InvoicePill, useOrderMoney } from './shared';

export function InvoiceDetailPanel({ area, id }: { area: InvoiceArea; id: string }) {
  const t = useTranslations('invoice');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const format = useFormatter();
  const locale = useLocale();
  const money = useOrderMoney();
  const detail = useInvoice(area, id);
  const [notice, setNotice] = useState<Saved | null>(null);
  const [rejecting, setRejecting] = useState(false);
  // Phiên bản thông tin người bán ĐÃ XEM. Query tự hỏi lại (quay lại cửa sổ, có mạng lại): lấy thẳng phiên bản từ query thì bản mới lặng lẽ được gửi lên
  // và máy chủ không còn báo được INVOICE_CHANGED.
  const [seenVersion, setSeenVersion] = useState<number | null>(null);
  const currentVersion = detail.data ? (detail.data.detailsVersion ?? 0) : null;
  if (seenVersion === null && currentVersion !== null) setSeenVersion(currentVersion);

  if (detail.isPending) {
    return (
      <p role="status" className="text-sm text-muted">
        {tCommon('loading')}
      </p>
    );
  }
  // Hỏi lại mà lỗi thì giữ nguyên màn đang xem (và chữ đang gõ), chỉ báo lỗi khi chưa có gì để hiện.
  if (!detail.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(detail.error)}</Notice>
        <Button onClick={() => detail.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }

  const request: InvoiceRow = detail.data.request ?? {};
  const buyer = detail.data.buyer ?? {};
  const detailsVersion = seenVersion ?? currentVersion ?? 0;
  const changed = currentVersion !== null && currentVersion !== detailsVersion;
  const confirmChanged = () => setSeenVersion(currentVersion);
  const stamp = (iso: string | undefined) => format.dateTime(new Date(iso ?? 0), { dateStyle: 'medium', timeStyle: 'short' });
  const company = request.buyerType === 'COMPANY';
  const fields = [
    { key: 'name', label: company ? t('field.companyName') : t('field.personName'), value: buyer.name },
    { key: 'taxCode', label: !company && request.country === 'VN' ? t('field.personId') : t('field.taxCode'), value: buyer.taxCode },
    { key: 'address', label: t('field.address'), value: buyer.address },
    { key: 'email', label: t('field.email'), value: buyer.email },
    { key: 'country', label: t('field.country'), value: countryName(request.country ?? '', locale) },
    { key: 'note', label: t('field.note'), value: buyer.note },
  ].filter((field): field is { key: string; label: string; value: string } => !!field.value);

  return (
    <div className="flex max-w-[720px] flex-col gap-4">
      {notice ? <Notice tone={notice.tone}>{notice.text}</Notice> : null}

      <Card>
        <div className="flex flex-wrap items-center gap-2">
          <h2 className="num text-lg font-bold break-all">{t('order', { ref: request.orderRef ?? '' })}</h2>
          <InvoicePill status={request.status} />
        </div>
        <p className="mt-1 text-sm break-words">{request.description}</p>
        <p className="num text-sm text-muted">{t('paidAt', { date: stamp(request.paidAt) })}</p>
        <dl className="mt-3 flex flex-wrap gap-x-10 gap-y-2">
          <div>
            <dt className="text-xs text-muted">{t('paid')}</dt>
            <dd className="num text-xl font-bold">{money(request.amountMinor, request)}</dd>
          </div>
          {(request.discountMinor ?? 0) > 0 ? (
            <div>
              <dt className="text-xs text-muted">{t('discount')}</dt>
              <dd className="num text-xl font-bold">{money(request.discountMinor, request)}</dd>
            </div>
          ) : null}
        </dl>
      </Card>

      <Card title={t('buyer', { type: t(`buyerType.${request.buyerType as 'COMPANY'}`) })}>
        <CopyList fields={fields} />
        {changed ? <BuyerChanged onConfirm={confirmChanged} /> : null}
      </Card>

      {request.status === 'ISSUED' ? (
        <Card title={t('issuedTitle')}>
          <CopyList fields={[{ key: 'invoiceNo', label: t('invoiceNo'), value: request.invoiceNo ?? '' }]} />
          {request.invoiceUrl ? (
            <a href={request.invoiceUrl} target="_blank" rel="noreferrer noopener" className="inline-flex min-h-11 items-center text-sm font-medium break-all text-accent-ink hover:underline">
              {t('openInvoice')}
            </a>
          ) : null}
          <p className="num text-xs text-muted">{t('handledAt', { date: stamp(request.handledAt) })}</p>
        </Card>
      ) : null}
      {request.status === 'REJECTED' ? <Notice tone="warning">{t('rejectedNote', { reason: request.rejectReason ?? '' })}</Notice> : null}

      {/* Đổi số hay link thì dựng lại form để ô lấy giá trị mới. Trạng thái không nằm trong key: người mua sửa lại thì chữ người bán đang gõ còn nguyên. */}
      <IssueForm key={`${request.invoiceNo}:${request.invoiceUrl}`} area={area} request={request} detailsVersion={detailsVersion} changed={changed} onSaved={setNotice} />

      {request.status === 'REQUESTED' ? (
        <Button
          variant="danger"
          className="self-start"
          onClick={() => {
            setNotice(null);
            setRejecting(true);
          }}
        >
          {t('reject')}
        </Button>
      ) : null}
      {rejecting ? (
        <RejectDialog
          area={area}
          id={id}
          detailsVersion={detailsVersion}
          changed={changed}
          onConfirmChanged={confirmChanged}
          onClose={() => setRejecting(false)}
          onSaved={setNotice}
        />
      ) : null}
    </div>
  );
}

function Card({ title, children }: { title?: string; children: ReactNode }) {
  return (
    <section className="rounded-[var(--radius-card)] border border-control bg-surface px-4 py-4">
      {title ? <h2 className="mb-2 text-base font-semibold">{title}</h2> : null}
      {children}
    </section>
  );
}

/** Người mua sửa thông tin trong lúc người bán đang xem: phải xem lại và bấm xác nhận thì mới ghi hay từ chối được. */
function BuyerChanged({ onConfirm }: { onConfirm: () => void }) {
  const t = useTranslations('invoice');
  return (
    <div className="mt-3 flex flex-col items-start gap-2">
      <Notice tone="warning">{t('changed.notice')}</Notice>
      <Button onClick={onConfirm}>{t('changed.confirm')}</Button>
    </div>
  );
}

/** Lỗi của lần gửi vừa rồi; INVOICE_CHANGED đã có khung xác nhận nói thay, và hết nghĩa sau khi người bán xác nhận bản mới. */
function staleError(error: unknown, sentVersion: number | undefined, changed: boolean, detailsVersion: number): boolean {
  return error instanceof ApiError && error.code === 'INVOICE_CHANGED' && (changed || sentVersion !== detailsVersion);
}

/** Mỗi trường một nút chép, để gõ lại vào phần mềm hoá đơn không sai chữ nào. */
function CopyList({ fields }: { fields: { key: string; label: string; value: string }[] }) {
  const t = useTranslations('invoice');
  const [copied, setCopied] = useState<string | null>(null);
  return (
    <dl className="flex flex-col divide-y divide-rule">
      {fields.map((field) => (
        <div key={field.key} className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 py-2">
          <div className="min-w-0 flex-1 basis-48">
            <dt className="text-xs text-muted">{field.label}</dt>
            <dd className="text-[15px] break-words whitespace-pre-line">{field.value}</dd>
          </div>
          <dd>
            <Button aria-label={t('copyField', { field: field.label })} onClick={() => void navigator.clipboard?.writeText(field.value).then(() => setCopied(field.key))}>
              <CopyIcon />
              <span aria-live="polite">{copied === field.key ? t('copied') : t('copy')}</span>
            </Button>
          </dd>
        </div>
      ))}
    </dl>
  );
}

/** Ghi số hoá đơn đã xuất ở phần mềm của người bán; yêu cầu đã xuất thì đây là chỗ sửa số gõ nhầm. */
function IssueForm({
  area,
  request,
  detailsVersion,
  changed,
  onSaved,
}: {
  area: InvoiceArea;
  request: InvoiceRow;
  detailsVersion: number;
  changed: boolean;
  onSaved: (notice: Saved | null) => void;
}) {
  const t = useTranslations('invoice');
  const errorText = useErrorMessage();
  const change = useInvoiceChange(area);
  const [invoiceNo, setInvoiceNo] = useState(request.invoiceNo ?? '');
  const [invoiceUrl, setInvoiceUrl] = useState(request.invoiceUrl ?? '');
  const issued = request.status === 'ISSUED';
  const unchanged = issued && invoiceNo.trim() === (request.invoiceNo ?? '') && invoiceUrl.trim() === (request.invoiceUrl ?? '');
  const badField = change.error instanceof ApiError ? change.error.details.field : undefined;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (changed) return;
    onSaved(null);
    change.mutate(
      { kind: 'issue', id: request.id ?? '', body: { detailsVersion, invoiceNo: invoiceNo.trim(), invoiceUrl: invoiceUrl.trim() || undefined } },
      {
        onSuccess: (saved) =>
          onSaved(
            saved.buyerNotified === false
              ? { tone: 'warning', text: t('notice.notMailed') }
              : { tone: 'success', text: issued ? t('notice.corrected') : t('notice.issued') },
          ),
      },
    );
  }

  return (
    <Card title={issued ? t('correctTitle') : t('issueTitle')}>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <p className="text-sm text-muted">{t('issueNote')}</p>
        <TextField
          required
          label={t('invoiceNo')}
          hint={t('invoiceNoHint')}
          value={invoiceNo}
          onChange={(e) => setInvoiceNo(e.target.value)}
          pattern="\s*[A-Za-z0-9\/\-]{1,32}\s*"
          autoComplete="off"
          error={badField === 'invoiceNo' ? t('fieldError') : undefined}
        />
        <TextField
          type="url"
          label={t('invoiceUrl')}
          hint={area === 'moov' ? t('urlHint.moov') : t('urlHint.center')}
          value={invoiceUrl}
          onChange={(e) => setInvoiceUrl(e.target.value)}
          pattern="\s*https://.*"
          maxLength={500}
          autoComplete="off"
          error={badField === 'invoiceUrl' ? t('fieldError') : undefined}
        />
        {change.isError && !staleError(change.error, change.variables?.body.detailsVersion, changed, detailsVersion) ? <Notice tone="error">{errorText(change.error)}</Notice> : null}
        <Button type="submit" variant="primary" className="self-start" pending={change.isPending} disabled={unchanged || changed}>
          <ReceiptIcon />
          {issued ? t('saveCorrection') : t('issue')}
        </Button>
      </form>
    </Card>
  );
}

function RejectDialog({
  area,
  id,
  detailsVersion,
  changed,
  onConfirmChanged,
  onClose,
  onSaved,
}: {
  area: InvoiceArea;
  id: string;
  detailsVersion: number;
  changed: boolean;
  onConfirmChanged: () => void;
  onClose: () => void;
  onSaved: (notice: Saved) => void;
}) {
  const t = useTranslations('invoice');
  const errorText = useErrorMessage();
  const change = useInvoiceChange(area);
  return (
    <FormDialog
      title={t('rejectTitle')}
      description={t('rejectBody')}
      submitLabel={t('rejectConfirm')}
      cancelLabel={t('cancel')}
      pending={change.isPending}
      error={change.isError && !staleError(change.error, change.variables?.body.detailsVersion, changed, detailsVersion) ? errorText(change.error) : null}
      submitDisabled={changed}
      onCancel={onClose}
      onSubmit={(data) =>
        change.mutate(
          { kind: 'reject', id, body: { detailsVersion, reason: String(data.get('reason') ?? '').trim() } },
          {
            onSuccess: (saved) => {
              onSaved(saved.buyerNotified === false ? { tone: 'warning', text: t('notice.notMailed') } : { tone: 'success', text: t('notice.rejected') });
              onClose();
            },
          },
        )
      }
    >
      <TextField autoFocus required name="reason" label={t('reason')} hint={t('reasonHint')} maxLength={200} />
      {/* Hộp thoại che trang chi tiết: nút xác nhận phải có ở đây nữa. */}
      {changed ? <BuyerChanged onConfirm={onConfirmChanged} /> : null}
    </FormDialog>
  );
}
