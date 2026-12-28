'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useId } from 'react';
import { isApiError } from '@/shared/api/http';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useMinorMoney, type Promo, type PromoQuote } from '../usePromo';

const FOCUS = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-accent';
const BUTTON = `inline-flex h-11 flex-none items-center justify-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-semibold text-ink hover:bg-raised disabled:cursor-not-allowed disabled:opacity-60 ${FOCUS}`;

/** Câu báo lỗi của một mã giảm giá, lúc hỏi giá hay lúc đặt đơn. */
export function usePromoErrorText() {
  const t = useTranslations('promo.buyer');
  const errorText = useErrorMessage();
  const money = useMinorMoney();
  return (error: unknown): string => {
    if (isApiError(error, 'RATE_LIMITED')) return t('tooMany');
    if (isApiError(error, 'PROMO_MIN_ORDER') && typeof error.details.minMinor === 'number') {
      return t('minOrder', { amount: money(error.details.minMinor, String(error.details.currency ?? 'VND')) });
    }
    return errorText(error);
  };
}

/** Ô "Mã giảm giá": nhập, Áp dụng; áp được thì hiện mã đang dùng và nút bỏ. Enter trong ô là Áp dụng, không phải đặt đơn. */
export function PromoField({ promo }: { promo: Promo }) {
  const t = useTranslations('promo.buyer');
  const errorText = usePromoErrorText();
  const id = useId();
  const noteId = `${id}-note`;
  const problem = promo.error ? errorText(promo.error) : promo.blocked ? t('unapplied') : null;

  return (
    <div className="flex flex-col gap-1.5">
      {/* Đã áp mã thì không còn ô nhập: nhãn trỏ vào nút bỏ sẽ đè tên nút, trình đọc màn hình đọc thành "Mã giảm giá". */}
      <label htmlFor={promo.quote ? undefined : id} className="text-sm font-semibold">
        {t('label')}
      </label>
      {promo.quote ? (
        <div className="flex items-center justify-between gap-2">
          <p role="status" className="min-w-0 text-sm font-semibold break-words text-pill-positive-ink">
            {t('applied', { code: promo.quote.code ?? '' })}
          </p>
          <button type="button" onClick={promo.remove} className={BUTTON}>
            {t('remove')}
          </button>
        </div>
      ) : (
        <div className="flex gap-2">
          <input
            id={id}
            type="text"
            value={promo.draft}
            onChange={(e) => promo.type(e.target.value)}
            onKeyDown={(e) => {
              if (e.key !== 'Enter') return;
              e.preventDefault();
              promo.apply();
            }}
            maxLength={40}
            autoComplete="off"
            autoCapitalize="characters"
            spellCheck={false}
            aria-invalid={problem ? true : undefined}
            aria-describedby={problem ? noteId : undefined}
            className="block h-11 w-full min-w-0 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base text-ink uppercase outline-none focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative"
          />
          <button type="button" onClick={promo.apply} disabled={!promo.draft.trim() || promo.checking} aria-busy={promo.checking || undefined} className={BUTTON}>
            {t('apply')}
          </button>
        </div>
      )}
      {problem ? (
        <p id={noteId} role="alert" className="text-sm font-semibold text-negative">
          {problem}
        </p>
      ) : promo.checking && !promo.quote ? (
        <p role="status" className="text-sm text-muted">
          {t('checking')}
        </p>
      ) : null}
    </div>
  );
}

/** Giá gốc gạch ngang và số được giảm, đứng trên dòng tổng tiền của màn gọi. */
export function DiscountLines({ code, list, discount }: { code: string; list: string; discount: string }) {
  const t = useTranslations('promo.buyer');
  return (
    <dl className="flex flex-col gap-1 text-sm">
      <div className="flex items-baseline justify-between gap-3">
        <dt>{t('listPrice')}</dt>
        <dd className="num">
          <s>{list}</s>
        </dd>
      </div>
      <div className="flex items-baseline justify-between gap-3">
        <dt className="min-w-0 break-words">{t('discount', { code })}</dt>
        <dd className="num flex-none font-semibold text-pill-positive-ink">−{discount}</dd>
      </div>
    </dl>
  );
}

/** Như {@link DiscountLines} cho một báo giá hay một đơn đã đặt (số theo đơn vị nhỏ nhất). */
export function QuoteLines({ quote }: { quote: PromoQuote }) {
  const money = useMinorMoney();
  return <DiscountLines code={quote.code ?? ''} list={money(quote.listMinor, quote.currency)} discount={money(quote.discountMinor, quote.currency)} />;
}

/** "Mã đang được giữ cho đơn chưa trả": giờ hết giữ, theo `details.until`. */
export function useHeldUntil() {
  const format = useFormatter();
  return (iso: unknown): string => (typeof iso === 'string' ? format.dateTime(new Date(iso), { hour: '2-digit', minute: '2-digit' }) : '');
}
