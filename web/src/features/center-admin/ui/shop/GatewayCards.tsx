'use client';

import { useTranslations } from 'next-intl';
import { useState, type FormEvent } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { AlertIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { maskedSecret } from './gatewayFormat';
import { useRemoveGateway, useSaveGateway, type GatewayInput, type GatewayKind, type GatewayView } from './queries';

export const GATEWAY_KINDS: GatewayKind[] = ['VNPAY', 'PAYPAL', 'STRIPE'];

/**
 * Cổng thanh toán RIÊNG của trung tâm (K10): VNPAY, PayPal, Stripe của chính trung tâm, tiền về thẳng tài khoản của họ, không qua Moov.
 * Ô khoá bí mật CHỈ GHI: luôn trống khi mở, không điền sẵn, trình duyệt không được nhớ (`autoComplete="off"`), xoá sạch sau khi lưu; màn chỉ hiện "đã đặt ••••1234".
 * Chỉ OWNER vào được màn này (menu ẩn với giáo viên, api từ chối).
 */
export function GatewayCards({ gateways }: { gateways: GatewayView[] }) {
  const t = useTranslations('centerAdmin.shop.payments');
  const byKind = new Map(gateways.map((g) => [g.kind, g]));
  return (
    <section aria-labelledby="gateways-title" className="flex flex-col gap-4">
      <div>
        <h2 id="gateways-title" className="text-lg font-semibold">{t('gatewaysTitle')}</h2>
        <p className="mt-1 text-sm text-muted">{t('gatewaysBody')}</p>
      </div>
      {GATEWAY_KINDS.map((kind) => (
        <GatewayCard key={kind} kind={kind} view={byKind.get(kind)} />
      ))}
    </section>
  );
}

function GatewayCard({ kind, view }: { kind: GatewayKind; view: GatewayView | undefined }) {
  const t = useTranslations('centerAdmin.shop.payments');
  const tBack = useTranslations('centerAdmin.shop.orders');
  const errorText = useErrorMessage();
  const save = useSaveGateway();
  const remove = useRemoveGateway();
  const [first, setFirst] = useState('');
  const [second, setSecond] = useState('');
  const [notice, setNotice] = useState<string | null>(null);
  const [removing, setRemoving] = useState(false);
  const [copied, setCopied] = useState(false);

  const set = view?.secretSet === true;
  const connected = view?.connected === true;
  // Stripe có hai bước: restricted key trước, signing secret của webhook sau (Stripe chỉ cấp nó sau khi ta đăng ký địa chỉ webhook).
  const needsWebhook = kind === 'STRIPE' && set && !connected;

  const input = (): GatewayInput | null => {
    if (kind === 'VNPAY') return first && second ? { kind, tmnCode: first.trim(), hashSecret: second.trim() } : null;
    if (kind === 'PAYPAL') return first && second ? { kind, clientId: first.trim(), clientSecret: second.trim() } : null;
    const key = first.trim();
    const hook = second.trim();
    return key || hook ? { kind, restrictedKey: key || undefined, webhookSecret: hook || undefined } : null;
  };
  const body = input();

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!body) return;
    setNotice(null);
    save.mutate(body, {
      onSuccess: () => setNotice(t('gateway.saved')),
      // Xoá ô khoá khỏi bộ nhớ của màn dù lưu được hay lỗi: khoá gõ sai không nằm lại trong state.
      onSettled: () => {
        setFirst('');
        setSecond('');
      },
    });
  };

  const copy = () => {
    if (!view?.callbackUrl) return;
    void navigator.clipboard?.writeText(view.callbackUrl).then(() => setCopied(true), () => setCopied(false));
  };

  const firstLabel = t(`gateway.${kind}.first`);
  const secondLabel = t(`gateway.${kind}.second`);
  const steps = kind === 'PAYPAL' ? [1, 2, 3] : [1, 2, 3, 4, 5];

  return (
    <article className="rounded-[var(--radius-card)] border border-control bg-surface p-5" aria-labelledby={`gw-${kind}`}>
      <div className="flex flex-wrap items-center gap-3">
        <h3 id={`gw-${kind}`} className="text-base font-semibold">{t(`gateway.${kind}.title`)}</h3>
        {connected ? <StatusPill tone="positive">{t('gateway.connected')}</StatusPill> : needsWebhook ? <StatusPill tone="warning">{t('gateway.needsWebhook')}</StatusPill> : <StatusPill tone="neutral">{t('gateway.notConnected')}</StatusPill>}
      </div>
      <p className="mt-1 text-sm text-muted">{t(`gateway.${kind}.body`)}</p>

      {set ? (
        <dl className="mt-3 grid gap-1 text-sm">
          {view?.publicId ? (
            <div className="flex flex-wrap gap-2"><dt className="text-muted">{firstLabel}:</dt><dd className="num font-medium">{view.publicId}</dd></div>
          ) : null}
          <div className="flex flex-wrap gap-2">
            <dt className="text-muted">{kind === 'STRIPE' ? t('gateway.STRIPE.first') : secondLabel}:</dt>
            <dd className="num font-medium">{t('gateway.set', { masked: maskedSecret(view?.secretLast4) })}</dd>
          </div>
          {kind === 'STRIPE' ? (
            <div className="flex flex-wrap gap-2">
              <dt className="text-muted">{secondLabel}:</dt>
              <dd className="num font-medium">{view?.webhookSecretSet ? t('gateway.set', { masked: maskedSecret(view.webhookSecretLast4) }) : t('gateway.notSet')}</dd>
            </div>
          ) : null}
        </dl>
      ) : null}

      <form onSubmit={submit} className="mt-4 flex flex-col gap-4" autoComplete="off">
        {kind === 'STRIPE' ? (
          <>
            <TextField label={firstLabel} hint={set ? t('gateway.keepHint') : t('gateway.STRIPE.firstHint')} type="password" name={`${kind}-first`} value={first} onChange={(e) => setFirst(e.target.value)}
              autoComplete="off" spellCheck={false} maxLength={300} />
            <TextField label={secondLabel} hint={set ? t('gateway.keepHint') : t('gateway.STRIPE.secondHint')} type="password" name={`${kind}-second`} value={second} onChange={(e) => setSecond(e.target.value)}
              autoComplete="off" spellCheck={false} maxLength={300} />
          </>
        ) : (
          <>
            <TextField label={firstLabel} hint={t(`gateway.${kind}.firstHint`)} name={`${kind}-first`} value={first} onChange={(e) => setFirst(e.target.value)} autoComplete="off" spellCheck={false}
              maxLength={kind === 'VNPAY' ? 40 : 200} required />
            <TextField label={secondLabel} hint={set ? t('gateway.replaceHint') : t(`gateway.${kind}.secondHint`)} type="password" name={`${kind}-second`} value={second}
              onChange={(e) => setSecond(e.target.value)} autoComplete="off" spellCheck={false} maxLength={300} required />
          </>
        )}
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
        <div className="flex flex-wrap gap-3">
          <Button type="submit" variant="primary" pending={save.isPending} disabled={!body}>{set ? t('gateway.update') : t('gateway.connect')}</Button>
          {set ? <Button variant="danger" onClick={() => { remove.reset(); setRemoving(true); }}>{t('gateway.remove')}</Button> : null}
        </div>
      </form>

      <details className="mt-4 rounded-[var(--radius-control)] border border-control px-4 py-3">
        <summary className="cursor-pointer text-sm font-medium focus-visible:outline-3 focus-visible:outline-offset-2">{t('gateway.guide')}</summary>
        <ol className="mt-3 list-decimal space-y-2 pl-5 text-sm">
          {steps.map((n) => (
            <li key={n}>{t(`gateway.${kind}.step${n}`)}</li>
          ))}
        </ol>
        {view?.callbackUrl ? (
          <div className="mt-3">
            <p className="text-sm font-medium">{t(`gateway.${kind}.urlLabel`)}</p>
            <div className="mt-1 flex flex-wrap items-center gap-2">
              <code className="num min-w-0 flex-1 rounded-[var(--radius-control)] bg-raised px-3 py-2 text-xs break-all" data-testid={`gw-url-${kind}`}>{view.callbackUrl}</code>
              <Button onClick={copy}>{copied ? t('gateway.copied') : t('gateway.copy')}</Button>
            </div>
          </div>
        ) : null}
        {kind === 'STRIPE' ? (
          <ul className="mt-3 list-disc space-y-1 pl-5 text-xs text-muted">
            {['checkout.session.completed', 'checkout.session.async_payment_succeeded', 'checkout.session.async_payment_failed', 'checkout.session.expired'].map((e) => (
              <li key={e}><code>{e}</code></li>
            ))}
          </ul>
        ) : null}
        <p className="mt-3 text-xs text-muted">{t(`gateway.${kind}.note`)}</p>
      </details>

      {removing ? (
        <ConfirmDialog
          title={t('gateway.removeTitle', { name: t(`gateway.${kind}.title`) })}
          icon={<AlertIcon />}
          confirmLabel={t('gateway.remove')}
          cancelLabel={tBack('back')}
          pending={remove.isPending}
          error={remove.isError ? errorText(remove.error) : null}
          onCancel={() => setRemoving(false)}
          onConfirm={() => remove.mutate(kind, { onSuccess: () => { setRemoving(false); setFirst(''); setSecond(''); setNotice(t('gateway.removed')); } })}
        >
          <p className="text-sm">{t('gateway.removeBody')}</p>
        </ConfirmDialog>
      ) : null}
    </article>
  );
}
