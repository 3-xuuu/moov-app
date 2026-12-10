'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useState, type FormEvent } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { AlertIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { maskedSecret } from './gatewayFormat';
import { useBankFeed, useBankFeedEvents, useRemoveBankFeed, useSaveBankFeed, type BankFeedProvider } from './queries';

const PROVIDERS: BankFeedProvider[] = ['SEPAY', 'CASSO'];
/** Khoá ngẫu nhiên tạo ở trình duyệt (192 bit): chỉ để người dùng chép sang SePay hay Casso; máy chủ không bao giờ trả khoá lại. */
function randomSecret(): string {
  const bytes = new Uint8Array(24);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
}

/**
 * Tự xác nhận chuyển khoản (K11): trung tâm nối SePay hay Casso để đơn VietQR tự thành "đã trả" khi tiền về. Khoá xác thực do chính trung tâm đặt (ô CHỈ ghi, xoá sạch sau khi lưu); nút
 * "Tạo khoá ngẫu nhiên" điền ô và cho chép khoá một lần, vì sau khi lưu màn chỉ hiện "đã đặt ••••1234". Dưới đó là các giao dịch lệch cần xem tay.
 */
export function BankFeedCard() {
  const t = useTranslations('centerAdmin.shop.payments.feed');
  const tBack = useTranslations('centerAdmin.shop.orders');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const feed = useBankFeed();
  const save = useSaveBankFeed();
  const remove = useRemoveBankFeed();
  const [provider, setProvider] = useState<BankFeedProvider>('SEPAY');
  const [secret, setSecret] = useState('');
  const [generated, setGenerated] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [removing, setRemoving] = useState(false);
  const [copied, setCopied] = useState<'url' | 'secret' | null>(null);
  const connected = feed.data?.connected === true;
  const events = useBankFeedEvents(connected);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (secret.trim().length < 20) return;
    setNotice(null);
    save.mutate(
      { provider, secret: secret.trim() },
      {
        onSuccess: () => setNotice(t('saved')),
        // Khoá vừa tạo ngẫu nhiên còn hiện để chép tới khi rời màn; khoá tự gõ thì xoá ngay.
        onSettled: () => {
          if (!generated) setSecret('');
        },
      },
    );
  };

  const copy = (what: 'url' | 'secret', value: string | undefined) => {
    if (!value) return;
    void navigator.clipboard?.writeText(value).then(() => setCopied(what), () => setCopied(null));
  };

  const problems = events.data ?? [];

  return (
    <article className="rounded-[var(--radius-card)] border border-control bg-surface p-5" aria-labelledby="bank-feed-title">
      <div className="flex flex-wrap items-center gap-3">
        <h2 id="bank-feed-title" className="text-lg font-semibold">{t('title')}</h2>
        {connected ? <StatusPill tone="positive">{t('connected', { provider: feed.data?.provider ?? '' })}</StatusPill> : <StatusPill tone="neutral">{t('notConnected')}</StatusPill>}
      </div>
      <p className="mt-1 text-sm text-muted">{t('body')}</p>

      {connected ? (
        <dl className="mt-3 grid gap-1 text-sm">
          <div className="flex flex-wrap gap-2"><dt className="text-muted">{t('key')}:</dt><dd className="num font-medium">{t('set', { masked: maskedSecret(feed.data?.last4) })}</dd></div>
          <div className="flex flex-wrap gap-2">
            <dt className="text-muted">{t('lastEvent')}:</dt>
            <dd className="font-medium">{feed.data?.lastEventAt ? format.dateTime(new Date(feed.data.lastEventAt), { dateStyle: 'short', timeStyle: 'short' }) : t('noEvent')}</dd>
          </div>
        </dl>
      ) : null}

      <form onSubmit={submit} className="mt-4 flex flex-col gap-4" autoComplete="off">
        <fieldset className="flex flex-wrap gap-4">
          <legend className="mb-2 text-sm font-medium">{t('provider')}</legend>
          {PROVIDERS.map((p) => (
            <label key={p} className="flex min-h-10 items-center gap-2 text-sm">
              <input type="radio" name="bank-feed-provider" value={p} checked={provider === p} onChange={() => setProvider(p)} />
              {p === 'SEPAY' ? 'SePay' : 'Casso'}
            </label>
          ))}
        </fieldset>
        <TextField label={t(`secret.${provider}`)} hint={connected ? t('replaceHint') : t('secretHint')} type={generated ? 'text' : 'password'} name="bank-feed-secret" value={secret}
          onChange={(e) => { setSecret(e.target.value); setGenerated(false); }} autoComplete="off" spellCheck={false} maxLength={128} />
        <div className="flex flex-wrap gap-3">
          <Button onClick={() => { setSecret(randomSecret()); setGenerated(true); setCopied(null); }}>{t('generate')}</Button>
          {generated ? <Button onClick={() => copy('secret', secret)}>{copied === 'secret' ? t('copied') : t('copySecret')}</Button> : null}
        </div>
        {generated ? <Notice tone="warning">{t('generatedWarning')}</Notice> : null}
        <span role="status" className="sr-only">{copied ? t('copied') : ''}</span>
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
        <div className="flex flex-wrap gap-3">
          <Button type="submit" variant="primary" pending={save.isPending} disabled={secret.trim().length < 20}>{connected ? t('update') : t('connect')}</Button>
          {connected ? <Button variant="danger" onClick={() => { remove.reset(); setRemoving(true); }}>{t('remove')}</Button> : null}
        </div>
      </form>

      <details className="mt-4 rounded-[var(--radius-control)] border border-control px-4 py-3">
        <summary className="cursor-pointer text-sm font-medium focus-visible:outline-3 focus-visible:outline-offset-2">{t('guide')}</summary>
        <ol className="mt-3 list-decimal space-y-2 pl-5 text-sm">
          {[1, 2, 3, 4].map((n) => (
            <li key={n}>{t(`step${n}.${provider}`)}</li>
          ))}
        </ol>
        {feed.data?.webhookUrl ? (
          <div className="mt-3">
            <p className="text-sm font-medium">{t('urlLabel')}</p>
            <div className="mt-1 flex flex-wrap items-center gap-2">
              <code className="num min-w-0 flex-1 rounded-[var(--radius-control)] bg-raised px-3 py-2 text-xs break-all" data-testid="bank-feed-url">{feed.data.webhookUrl}</code>
              <Button onClick={() => copy('url', feed.data?.webhookUrl)}>{copied === 'url' ? t('copied') : t('copy')}</Button>
            </div>
          </div>
        ) : (
          <p className="mt-3 text-xs text-muted">{t('urlAfterSave')}</p>
        )}
        <p className="mt-3 text-xs text-muted">{t('note')}</p>
      </details>

      {connected ? (
        <section className="mt-5" aria-labelledby="bank-feed-problems">
          <h3 id="bank-feed-problems" className="text-base font-semibold">{t('problemsTitle')}</h3>
          <p className="mt-1 text-sm text-muted">{t('problemsBody')}</p>
          {problems.length === 0 ? (
            <p className="mt-2 text-sm text-muted">{t('noProblems')}</p>
          ) : (
            <ul className="mt-2 flex flex-col gap-2">
              {problems.map((e) => (
                <li key={e.id} className="rounded-[var(--radius-control)] border border-control p-3 text-sm">
                  <div className="flex flex-wrap items-center gap-2">
                    <StatusPill tone="warning">{t(`outcome.${e.outcome}`)}</StatusPill>
                    <span className="num font-medium">{format.number(e.amountVnd, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 })}</span>
                    {e.orderRef ? <span className="num text-muted">MOOV{e.orderRef}</span> : null}
                    <span className="text-muted">{format.dateTime(new Date(e.receivedAt), { dateStyle: 'short', timeStyle: 'short' })}</span>
                  </div>
                  {/* Nội dung chuyển khoản do người lạ gõ: chỉ hiện dạng chữ thuần. */}
                  <p className="mt-1 break-words text-muted">{e.content}</p>
                </li>
              ))}
            </ul>
          )}
        </section>
      ) : null}

      {removing ? (
        <ConfirmDialog
          title={t('removeTitle')}
          icon={<AlertIcon />}
          confirmLabel={t('remove')}
          cancelLabel={tBack('back')}
          pending={remove.isPending}
          error={remove.isError ? errorText(remove.error) : null}
          onCancel={() => setRemoving(false)}
          onConfirm={() => remove.mutate(undefined, { onSuccess: () => { setRemoving(false); setSecret(''); setGenerated(false); setNotice(t('removed')); } })}
        >
          <p className="text-sm">{t('removeBody')}</p>
        </ConfirmDialog>
      ) : null}
    </article>
  );
}
