'use client';

import { useTranslations } from 'next-intl';
import { useId, useState, type FormEvent } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { AlertIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BankFeedCard } from './BankFeedCard';
import { GatewayCards } from './GatewayCards';
import { usePaymentAccounts, useRemoveBank, useSaveBank, type PaymentAccounts } from './queries';
import { ShopFrame } from './ShopTabs';

const SELECT = 'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base focus-visible:outline-3 focus-visible:outline-offset-2';

/**
 * Tài khoản nhận tiền (Figma V6-07). Chuyển khoản VietQR: chủ trung tâm CHỌN ngân hàng từ danh sách (mã BIN nằm trong mã QR, gõ tay sai là
 * tiền đi nhầm ngân hàng), nhập số tài khoản và tên chủ tài khoản. Đơn đang chờ giữ tài khoản cũ khi đổi, nên màn này nhắc kiểm tra kỹ.
 * Dưới đó là ba cổng riêng của trung tâm (K10, `GatewayCards`): VNPAY, PayPal, Stripe, khoá bí mật chỉ ghi.
 */
export function PaymentAccountsScreen() {
  const t = useTranslations('centerAdmin.shop.payments');
  const errorText = useErrorMessage();
  const accounts = usePaymentAccounts();
  return (
    <ShopFrame>
      <div className="flex max-w-[640px] flex-col gap-4">
        <p className="text-sm text-muted">{t('subtitle')}</p>
        {accounts.isPending ? (
          <p role="status" className="text-sm text-muted">…</p>
        ) : accounts.isError ? (
          <Notice tone="error">{errorText(accounts.error)}</Notice>
        ) : (
          <>
            <BankCard accounts={accounts.data} />
            {accounts.data.bank ? <BankFeedCard /> : null}
            <GatewayCards gateways={accounts.data.gateways ?? []} />
          </>
        )}
      </div>
    </ShopFrame>
  );
}

function BankCard({ accounts }: { accounts: PaymentAccounts }) {
  const t = useTranslations('centerAdmin.shop.payments');
  const tBack = useTranslations('centerAdmin.shop.orders');
  const errorText = useErrorMessage();
  const id = useId();
  const save = useSaveBank();
  const remove = useRemoveBank();
  const bank = accounts.bank;
  const [code, setCode] = useState(bank?.bankCode ?? '');
  const [number, setNumber] = useState(bank?.accountNumber ?? '');
  const [name, setName] = useState(bank?.accountName ?? '');
  const [notice, setNotice] = useState<string | null>(null);
  const [removing, setRemoving] = useState(false);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setNotice(null);
    save.mutate({ bankCode: code, accountNumber: number, accountName: name }, { onSuccess: () => setNotice(t('saved')) });
  };

  return (
    <section className="rounded-[var(--radius-card)] border border-control bg-surface p-5">
      <h2 className="text-lg font-semibold">{t('bankTitle')}</h2>
      <p className="mt-1 text-sm text-muted">{t('bankBody')}</p>
      {!bank ? <p className="mt-3 text-sm font-medium text-pill-warning-ink">{t('none')}</p> : null}
      <form onSubmit={submit} className="mt-4 flex flex-col gap-4">
        <div>
          <label htmlFor={`${id}-bank`} className="mb-2 block text-sm font-medium">{t('bank')}</label>
          <select id={`${id}-bank`} value={code} onChange={(e) => setCode(e.target.value)} required className={SELECT}>
            <option value="" disabled>{t('bankPlaceholder')}</option>
            {(accounts.banks ?? []).map((b) => (
              <option key={b.code} value={b.code}>{b.name}</option>
            ))}
          </select>
        </div>
        <TextField label={t('number')} value={number} onChange={(e) => setNumber(e.target.value)} inputMode="numeric" autoComplete="off" required maxLength={40} />
        <TextField label={t('name')} hint={t('nameHint')} value={name} onChange={(e) => setName(e.target.value)} autoComplete="off" required maxLength={60} />
        <p className="rounded-[var(--radius-control)] bg-pill-warning-bg px-3 py-2 text-sm text-pill-warning-ink">{t('changeWarning')}</p>
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
        <div className="flex flex-wrap gap-3">
          <Button type="submit" variant="primary" pending={save.isPending} disabled={!code || !number || !name}>{t('save')}</Button>
          {bank ? <Button variant="danger" onClick={() => { remove.reset(); setRemoving(true); }}>{t('remove')}</Button> : null}
        </div>
      </form>
      {removing ? (
        <ConfirmDialog
          title={t('removeTitle')}
          icon={<AlertIcon />}
          confirmLabel={t('remove')}
          cancelLabel={tBack('back')}
          pending={remove.isPending}
          error={remove.isError ? errorText(remove.error) : null}
          onCancel={() => setRemoving(false)}
          onConfirm={() => remove.mutate(undefined, { onSuccess: () => { setRemoving(false); setCode(''); setNumber(''); setName(''); setNotice(t('removed')); } })}
        >
          <p className="text-sm">{t('removeBody')}</p>
        </ConfirmDialog>
      ) : null}
    </section>
  );
}
