'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import type { Transfer } from './buyApi';

/**
 * Chuyển khoản VietQR (Figma V6-03): mã QR vẽ ở máy từ chuỗi do api dựng (`qrPayload`), cùng số tiền, số tài khoản và nội dung để chép tay khi
 * không quét được. Chữ trong mã QR không đi đâu khác; nội dung chuyển khoản là mã đơn nên người bán đối chiếu được với sao kê.
 */
export function TransferCard({ transfer }: { transfer: Transfer }) {
  const t = useTranslations('buy.order');
  const format = useFormatter();
  const [qr, setQr] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    if (!transfer.qrPayload) return;
    // Mức sửa lỗi M, lề 2 module: quét ổn định từ màn hình điện thoại.
    QRCode.toDataURL(transfer.qrPayload, { errorCorrectionLevel: 'M', margin: 2, width: 480, color: { dark: '#0f172a', light: '#ffffff' } })
      .then((url) => alive && setQr(url))
      .catch(() => alive && setQr(null));
    return () => {
      alive = false;
    };
  }, [transfer.qrPayload]);

  const amount = format.number(transfer.amountVnd ?? 0, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
  return (
    <div className="flex flex-col gap-5">
      <div className="mx-auto w-full max-w-[280px] rounded-[var(--radius-card)] bg-white p-3">
        {qr ? (
          // eslint-disable-next-line @next/next/no-img-element -- data URL do máy tự vẽ
          <img src={qr} alt={t('qrAlt')} width={480} height={480} className="block h-auto w-full" />
        ) : (
          <div className="aspect-square w-full animate-pulse rounded bg-site-paper-2" aria-hidden="true" />
        )}
      </div>
      <p className="text-center font-display text-sm font-semibold text-site-text-2">
        {transfer.bankName} · {transfer.accountName}
      </p>
      <dl className="flex flex-col gap-2">
        <Row label={t('amount')} value={amount} copyValue={String(transfer.amountVnd ?? '')} />
        <Row label={t('bank')} value={transfer.bankName ?? ''} />
        <Row label={t('accountNumber')} value={transfer.accountNumber ?? ''} copyValue={transfer.accountNumber} />
        <Row label={t('accountName')} value={transfer.accountName ?? ''} />
        <Row label={t('content')} value={transfer.content ?? ''} copyValue={transfer.content} />
      </dl>
    </div>
  );
}

function Row({ label, value, copyValue }: { label: string; value: string; copyValue?: string }) {
  return (
    <div className="flex min-h-12 items-center gap-3 rounded-2xl bg-site-paper-2 px-4 py-2">
      <dt className="w-28 flex-none text-sm text-site-muted">{label}</dt>
      <dd className="num min-w-0 flex-1 text-base font-bold break-words text-site-text">{value}</dd>
      {copyValue ? <CopyButton value={copyValue} /> : null}
    </div>
  );
}

export function CopyButton({ value, label }: { value: string; label?: string }) {
  const t = useTranslations('buy.order');
  const [done, setDone] = useState(false);
  return (
    <button
      type="button"
      onClick={() => {
        void navigator.clipboard
          ?.writeText(value)
          .then(() => {
            setDone(true);
            window.setTimeout(() => setDone(false), 1800);
          })
          .catch(() => undefined);
      }}
      className="inline-flex h-11 min-w-11 flex-none items-center justify-center rounded-xl px-3 text-sm font-semibold text-site-navy hover:bg-white focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
    >
      <span role="status">{done ? t('copied') : (label ?? t('copy'))}</span>
    </button>
  );
}
