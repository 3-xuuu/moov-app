'use client';

/**
 * Hoá đơn ở phía người mua: phần "cần xuất hoá đơn" trên form đặt đơn (đóng tới khi tích), và trạng thái kèm nút xin hay gửi lại ở nơi đọc đơn. Dùng chung cho
 * trang mua khoá, nạp code và Kim cương nên chỉ dùng token chung (`surface`, `control`, `accent`...).
 */
import { useMutation } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useEffect, useId, useState, type FormEvent, type ReactNode } from 'react';
import { isApiError } from '@/shared/api/http';
import { COUNTRY_CODES, countryName } from '@/shared/countries';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { invoiceErrorField, useInvoiceDraft, type BuyerType, type InvoiceBody, type InvoiceDraft, type InvoiceOptions, type InvoiceSummary, type InvoiceTextField } from '../useInvoiceDraft';

const FOCUS = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-accent';
const INPUT = 'block h-11 w-full min-w-0 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base text-ink outline-none focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative';
const BUTTON = `inline-flex min-h-11 items-center justify-center rounded-[var(--radius-control)] border border-control bg-surface px-4 py-2 text-sm font-semibold text-ink hover:bg-raised disabled:cursor-not-allowed disabled:opacity-60 ${FOCUS}`;

/** Ô tích "Tôi cần xuất hoá đơn"; ẩn hẳn khi người bán không nhận. */
export function InvoiceSection({ options, draft, error, onFix }: {
  options: InvoiceOptions | undefined;
  draft: InvoiceDraft;
  error?: unknown;
  /** Người mua vừa sửa chỗ api báo sai: nơi gọi bỏ lỗi đó (`reset` của mutation). */
  onFix?: () => void;
}) {
  const t = useTranslations('invoice.ask');
  if (!options?.available) return null;
  return (
    <div className="flex flex-col gap-3">
      <div>
        <label className="flex min-h-11 cursor-pointer items-center gap-3 text-base font-semibold">
          <input type="checkbox" checked={draft.wanted} onChange={(e) => draft.setWanted(e.target.checked)} className={`size-6 flex-none accent-primary ${FOCUS}`} />
          <span>{t('want')}</span>
        </label>
        <p className="text-sm text-muted">{t('window', { days: options.windowDays ?? 0 })}</p>
      </div>
      {draft.wanted ? <InvoiceFields draft={draft} error={error} onFix={onFix} /> : null}
    </div>
  );
}

/** Người ở Việt Nam mua với tư cách cá nhân khai "số định danh": câu lỗi dùng chung của api gọi nó là "mã số thuế" nên đổi câu. */
export function useInvoiceErrorText(draft: InvoiceDraft) {
  const t = useTranslations('invoice.ask');
  const errorText = useErrorMessage();
  return (error: unknown) =>
    draft.buyerType === 'PERSONAL' && draft.values.country === 'VN' && isApiError(error, 'INVOICE_TAX_CODE_INVALID') ? t('personalIdWrong') : errorText(error);
}

function InvoiceFields({ draft, error, onFix }: { draft: InvoiceDraft; error?: unknown; onFix?: () => void }) {
  const t = useTranslations('invoice.ask');
  const locale = useLocale();
  const errorText = useInvoiceErrorText(draft);
  const id = useId();
  const bad = invoiceErrorField(error);
  const company = draft.buyerType === 'COMPANY';
  const personalId = !company && draft.values.country === 'VN';
  // Api nói trường nào sai: đưa con trỏ tới đó (người dùng bàn phím và trình đọc màn hình không phải dò).
  useEffect(() => {
    if (bad) document.getElementById(`${id}-${bad}`)?.focus();
  }, [bad, error, id]);
  // Sửa đúng ô bị báo sai thì bỏ lỗi. Loại người mua và nước đổi luật của các ô nên cũng bỏ.
  const set = (name: InvoiceTextField, value: string) => {
    draft.set(name, value);
    if (bad && (name === bad || name === 'country')) onFix?.();
  };

  const field = (name: InvoiceTextField, label: string, extra: { required?: boolean; maxLength: number; type?: string; autoComplete?: string; inputMode?: 'email' | 'text' }) => (
    <Field id={`${id}-${name}`} label={label} error={bad === name ? (name === 'taxCode' ? errorText(error) : t('fieldError')) : null}>
      {(aria) => (
        <input {...aria} {...extra} value={draft.values[name]} onChange={(e) => set(name, e.target.value)} className={INPUT} />
      )}
    </Field>
  );

  return (
    <div className="flex flex-col gap-3">
      <fieldset className="flex flex-wrap gap-x-5 gap-y-1">
        <legend className="mb-1 text-sm font-semibold">{t('buyerType')}</legend>
        {(['PERSONAL', 'COMPANY'] as const).map((type) => (
          <label key={type} className="flex min-h-11 cursor-pointer items-center gap-2 text-base">
            <input type="radio" name={`${id}-type`} checked={draft.buyerType === type} onChange={() => { draft.setBuyerType(type); if (bad) onFix?.(); }} className={`size-5 accent-primary ${FOCUS}`} />
            {t(type === 'COMPANY' ? 'company' : 'personal')}
          </label>
        ))}
      </fieldset>
      <Field id={`${id}-country`} label={t('country')} error={bad === 'country' ? t('fieldError') : null}>
        {(aria) => (
          <select {...aria} value={draft.values.country} onChange={(e) => set('country', e.target.value)} className={INPUT}>
            {COUNTRY_CODES.map((code) => ({ code, name: countryName(code, locale) }))
              .sort((a, b) => a.name.localeCompare(b.name, locale))
              .map((c) => (
                <option key={c.code} value={c.code}>
                  {c.name}
                </option>
              ))}
          </select>
        )}
      </Field>
      {field('name', t(company ? 'companyName' : 'personName'), { required: true, maxLength: 200, autoComplete: company ? 'organization' : 'name' })}
      {field('taxCode', t(company ? 'taxCode' : personalId ? 'personalId' : 'taxCodeOptional'), { required: company, maxLength: 32, autoComplete: 'off' })}
      {field('address', t(company ? 'address' : 'addressOptional'), { required: company, maxLength: 300, autoComplete: 'street-address' })}
      {field('email', t('email'), { required: true, maxLength: 254, type: 'email', inputMode: 'email', autoComplete: 'email' })}
      {field('note', t('note'), { maxLength: 500, autoComplete: 'off' })}
    </div>
  );
}

type Aria = { id: string; 'aria-invalid'?: true; 'aria-describedby'?: string };

function Field({ id, label, error, children }: { id: string; label: string; error: string | null; children: (aria: Aria) => ReactNode }) {
  return (
    <div>
      <label htmlFor={id} className="mb-1 block text-sm font-semibold">
        {label}
      </label>
      {children({ id, 'aria-invalid': error ? true : undefined, 'aria-describedby': error ? `${id}-error` : undefined })}
      {error ? (
        <p id={`${id}-error`} role="alert" className="mt-1 text-sm font-semibold text-negative">
          {error}
        </p>
      ) : null}
    </div>
  );
}

/** Link do người bán gõ: chỉ mở https, ở tab mới, và nói rõ máy chủ nào. */
function InvoiceLink({ url }: { url: string }) {
  const t = useTranslations('invoice.ask');
  let host: string | null = null;
  try {
    const parsed = new URL(url);
    host = parsed.protocol === 'https:' ? parsed.host : null;
  } catch {
    host = null;
  }
  if (!host) return null;
  return (
    <a href={url} target="_blank" rel="noopener noreferrer" className={`inline-flex min-h-11 items-center font-semibold break-all text-accent underline underline-offset-2 ${FOCUS}`}>
      {t('open', { host })}
    </a>
  );
}

/**
 * Trạng thái hoá đơn của một đơn đã đặt.
 *
 * @param save gửi thông tin (PUT của loại đơn này); xong thì `onSaved` để nơi gọi đọc lại đơn
 */
export function InvoiceStatusBlock({ summary, save, onSaved, defaultType, plain = false }: {
  summary: InvoiceSummary | undefined;
  save: (body: InvoiceBody) => Promise<InvoiceSummary>;
  onSaved: () => void;
  defaultType?: BuyerType;
  /** Trong một dòng danh sách: không khung, không tiêu đề. */
  plain?: boolean;
}) {
  const t = useTranslations('invoice.ask');
  const [open, setOpen] = useState(false);
  const [sent, setSent] = useState(false);
  if (!summary || (!summary.status && !summary.canRequest)) return null;

  const body = (
    <>
      {summary.status === 'REQUESTED' ? <p className="text-sm">{t('requested')}</p> : null}
      {summary.status === 'REJECTED' ? <p className="text-sm break-words">{t('rejected', { reason: summary.rejectReason ?? '' })}</p> : null}
      {summary.status === 'ISSUED' ? (
        <div className="text-sm">
          <p className="num font-semibold break-all">{t('issued', { number: summary.invoiceNo ?? '' })}</p>
          {summary.invoiceUrl ? <InvoiceLink url={summary.invoiceUrl} /> : null}
        </div>
      ) : null}
      {sent && !open ? (
        <p role="status" className="text-sm font-semibold text-pill-positive-ink">
          {t('sent')}
        </p>
      ) : null}
      {summary.canRequest ? (
        <button type="button" aria-expanded={open} onClick={() => { setOpen(!open); setSent(false); }} className={`${BUTTON} self-start`}>
          {t(summary.status ? 'sendAgain' : 'request')}
        </button>
      ) : null}
      {open && summary.canRequest ? (
        <InvoiceForm
          defaultType={defaultType}
          save={save}
          onSaved={() => {
            setOpen(false);
            setSent(true);
            onSaved();
          }}
        />
      ) : null}
    </>
  );

  if (plain) return <div className="flex flex-col gap-1.5">{body}</div>;
  return (
    <section aria-label={t('title')} className="flex flex-col gap-2 rounded-[var(--radius-card)] border border-control bg-surface p-4">
      <h2 className="text-base font-bold">{t('title')}</h2>
      {body}
    </section>
  );
}

function InvoiceForm({ defaultType, save, onSaved }: { defaultType?: BuyerType; save: (body: InvoiceBody) => Promise<InvoiceSummary>; onSaved: () => void }) {
  const t = useTranslations('invoice.ask');
  const draft = useInvoiceDraft(defaultType);
  const errorText = useInvoiceErrorText(draft);
  // gcTime 0: thông tin người mua không ở lại trong bộ nhớ đệm sau khi rời form.
  const send = useMutation({ mutationFn: save, onSuccess: onSaved, gcTime: 0 });
  const submit = (event: FormEvent) => {
    event.preventDefault();
    // Form này nằm trong danh sách hay trang đơn, không lồng trong form đặt đơn.
    send.mutate(draft.body());
  };
  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-3 pt-1">
      <InvoiceFields draft={draft} error={send.error} onFix={send.reset} />
      {send.isError && !invoiceErrorField(send.error) ? (
        <p role="alert" className="text-sm font-semibold text-negative">
          {errorText(send.error)}
        </p>
      ) : null}
      <button type="submit" disabled={send.isPending} aria-busy={send.isPending || undefined} className={`${BUTTON} self-start`}>
        {t('send')}
      </button>
    </form>
  );
}
