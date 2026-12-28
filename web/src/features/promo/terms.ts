'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { formatUsd } from '@/shared/price';

/** Mức giảm của một mã. VND tính bằng đồng, USD bằng cent (đúng đơn vị của `PromoView`). */
export interface PromoTerms {
  discountType?: string;
  percent?: number | null;
  maxDiscountVnd?: number | null;
  maxDiscountUsdCents?: number | null;
  amountVnd?: number | null;
  amountUsdCents?: number | null;
  minOrderVnd?: number | null;
  minOrderUsdCents?: number | null;
}

/**
 * Câu tả mức giảm ("Giảm 20%, tối đa 100.000 ₫, đơn từ 500.000 ₫") dùng cho danh sách và xem trước; null khi chưa có mức giảm. Trần hay mức tối thiểu chỉ đặt
 * cho một loại tiền thì câu phải nói đơn bằng loại kia không có (api không áp gì cho loại đó), không thì đọc như áp cho mọi đơn.
 */
export function usePromoSentence(): (terms: PromoTerms) => string | null {
  const t = useTranslations('promo.summary');
  const format = useFormatter();
  const both = (vnd: number | null | undefined, usd: number | null | undefined) =>
    [vnd ? format.number(vnd, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }) : null, usd ? formatUsd(usd) : null]
      .filter(Boolean)
      .join(' / ');
  return (terms) => {
    const percent = terms.discountType === 'PERCENT';
    const amount = percent ? '' : both(terms.amountVnd, terms.amountUsdCents);
    if (percent ? !terms.percent : !amount) return null;
    const max = percent ? both(terms.maxDiscountVnd, terms.maxDiscountUsdCents) : '';
    const min = both(terms.minOrderVnd, terms.minOrderUsdCents);
    // Loại tiền bị bỏ trống mà mã vẫn dùng được (mã số tiền cố định không dùng được cho loại tiền không có số giảm).
    const open = (vnd: number | null | undefined, usd: number | null | undefined) => {
      if (vnd && !usd && (percent || terms.amountUsdCents)) return 'USD';
      if (usd && !vnd && (percent || terms.amountVnd)) return 'VND';
      return null;
    };
    const noMax = percent ? open(terms.maxDiscountVnd, terms.maxDiscountUsdCents) : null;
    const noMin = open(terms.minOrderVnd, terms.minOrderUsdCents);
    return [
      percent ? t('percent', { percent: terms.percent ?? 0 }) : t('amount', { amount }),
      max ? t('max', { amount: max }) : '',
      noMax ? t('noMax', { currency: noMax }) : '',
      min ? t('min', { amount: min }) : '',
      noMin ? t('noMin', { currency: noMin }) : '',
    ].join('');
  };
}
