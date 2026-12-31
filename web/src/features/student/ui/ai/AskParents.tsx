'use client';

/* eslint-disable @next/next/no-img-element -- mã QR là data URL sinh ở máy, không qua image optimizer */
import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useNeedsParentEmail } from '../child/ParentEmail';
import { BTN_NAVY } from '../hub/styles';
import { useAiCredit, useCreatePayLink } from './ai';

/** Mã QR của một link, vẽ ở MÁY em (thư viện `qrcode`, tải khi cần): link trả tiền chứa token nên không gửi tới dịch vụ ngoài nào để tạo ảnh. */
function useQr(url: string | undefined, enabled: boolean) {
  return useQuery({
    queryKey: ['student', 'ai', 'qr', url],
    queryFn: async () => (await import('qrcode')).toDataURL(url ?? '', { margin: 1, width: 240, errorCorrectionLevel: 'M' }),
    enabled: enabled && !!url,
    staleTime: Infinity,
  });
}

/**
 * "Xin bố mẹ" (Figma V2-09): em không tự nạp Kim cương được (tiền là của bố mẹ). Tạo link trả tiền cho gói nhỏ nhất rồi cho em chuyển cho bố mẹ ba cách: "Gửi cho bố mẹ" (`navigator.share`: trên điện thoại hiện
 * Zalo, Messenger...; máy không hỗ trợ thì chép link), "Hiện mã QR" (bố mẹ quét bằng máy khác), hoặc sao chép. Nếu phụ huynh có email thì api gửi luôn link đó.
 */
export function AskParents({ label, buttonClassName = `${BTN_NAVY} mt-3 h-11 rounded-xl text-[15px] disabled:opacity-60`, onNavigate }: { label?: ReactNode; buttonClassName?: string; onNavigate?: () => void } = {}) {
  const t = useTranslations('student.ai');
  const tEmail = useTranslations('student.child.parentEmail');
  const needsEmail = useNeedsParentEmail();
  const errorText = useErrorMessage();
  const credit = useAiCredit();
  const create = useCreatePayLink();
  const [copied, setCopied] = useState(false);
  const [showQr, setShowQr] = useState(false);
  const pack = [...(credit.data?.packs ?? [])].sort((a, b) => (a.credits ?? 0) - (b.credits ?? 0))[0];
  const url = create.data?.url;
  const qr = useQr(url, showQr);

  function copy() {
    void navigator.clipboard?.writeText(url ?? '').then(() => setCopied(true), () => setCopied(false));
  }

  async function share() {
    if (!url) return;
    if (typeof navigator.share === 'function') {
      try {
        await navigator.share({ title: t('noCredit.shareTitle'), text: t('noCredit.shareText'), url });
        return;
      } catch (error) {
        // Em đóng bảng chia sẻ: không làm gì. Lỗi khác thì rơi xuống sao chép.
        if (error instanceof DOMException && error.name === 'AbortError') return;
      }
    }
    copy();
  }

  if (!url) {
    return (
      <>
        <button type="button" disabled={!pack?.credits || create.isPending} onClick={() => (pack?.credits ? create.mutate(pack.credits) : undefined)} className={buttonClassName}>
          {label ?? t('noCredit.ask')}
        </button>
        {create.isError ? (
          <p role="alert" className="mt-2 text-sm text-site-red-ink">
            {errorText(create.error)}
          </p>
        ) : null}
      </>
    );
  }
  return (
    <div className="mt-3 grid grid-cols-1 gap-2">
      {create.data?.emailed ? <p className="text-sm text-site-green">{t('noCredit.emailed')}</p> : null}
      {/* Chưa có email bố mẹ nên link không tự gửi được: mời thêm ở màn Em. */}
      {create.data && !create.data.emailed && needsEmail ? (
        <p className="text-sm text-site-text-2">
          {tEmail('noCredit')}{' '}
          <Link href="/me" onClick={onNavigate} className="inline-block py-3 font-semibold text-site-navy underline underline-offset-4">
            {tEmail('open')}
          </Link>
        </p>
      ) : null}
      <input readOnly value={url} aria-label={t('noCredit.link')} onFocus={(event) => event.currentTarget.select()} className="h-11 w-full rounded-xl border-2 border-site-lift bg-site-paper-2 px-3 text-sm text-site-ink" />
      <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
        <button type="button" onClick={() => void share()} className={`${BTN_NAVY} h-11 rounded-xl text-[15px]`}>
          {t('noCredit.share')}
        </button>
        <button type="button" aria-pressed={showQr} onClick={() => setShowQr((value) => !value)} className={`${BTN_NAVY} h-11 rounded-xl text-[15px]`}>
          {t('noCredit.qr')}
        </button>
        <button type="button" onClick={copy} className={`${BTN_NAVY} h-11 rounded-xl text-[15px]`}>
          {copied ? t('noCredit.copied') : t('noCredit.copy')}
        </button>
      </div>
      {showQr ? (
        <div className="grid justify-items-center gap-1 rounded-xl bg-white p-2">
          {qr.isError ? <p role="alert" className="max-w-60 text-center text-sm text-site-red-ink">{t('noCredit.qrError')}</p> : qr.data ? <img src={qr.data} alt={t('noCredit.qrAlt')} width={240} height={240} className="size-60" /> : <div className="size-60 animate-pulse rounded-lg bg-site-paper-2" aria-hidden="true" />}
          {qr.isError ? null : <p className="text-center text-sm text-site-text-2">{t('noCredit.qrHint')}</p>}
        </div>
      ) : null}
    </div>
  );
}
