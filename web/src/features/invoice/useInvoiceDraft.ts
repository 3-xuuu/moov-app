'use client';

/**
 * Thông tin xuất hoá đơn người mua đang gõ. CHỈ nằm trong bộ nhớ của trang: không bao giờ ghi vào `localStorage`, `sessionStorage`, URL hay console
 * (tên, mã số thuế, địa chỉ, email, ghi chú là dữ liệu cá nhân; api mã hoá khi lưu).
 */
import { useLocale } from 'next-intl';
import { useState } from 'react';
import { isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useGuessedCountry } from '@/shared/useGuessedCountry';

export type InvoiceBody = components['schemas']['InvoiceDetails'];
export type InvoiceSummary = components['schemas']['InvoiceSummary'];
export type InvoiceOptions = components['schemas']['InvoiceOptions'];
export type BuyerType = 'PERSONAL' | 'COMPANY';

const EMPTY = { country: '', name: '', taxCode: '', address: '', email: '', note: '' };
export type InvoiceTextField = keyof typeof EMPTY;

export function useInvoiceDraft(defaultType: BuyerType = 'PERSONAL') {
  const locale = useLocale();
  const guessed = useGuessedCountry();
  const [wanted, setWanted] = useState(false);
  const [buyerType, setBuyerType] = useState<BuyerType>(defaultType);
  const [typed, setTyped] = useState(EMPTY);
  const values = { ...typed, country: typed.country || guessed || 'VN' };
  const body = (): InvoiceBody => ({
    buyerType,
    country: values.country,
    locale,
    name: values.name.trim(),
    taxCode: values.taxCode.trim() || undefined,
    address: values.address.trim() || undefined,
    email: values.email.trim(),
    note: values.note.trim() || undefined,
  });
  return {
    wanted,
    setWanted,
    buyerType,
    setBuyerType,
    values,
    set: (field: InvoiceTextField, value: string) => setTyped((current) => ({ ...current, [field]: value })),
    body,
    /** Gửi kèm đơn: chỉ khi người mua đã tích ô và người bán còn nhận yêu cầu. */
    request: (options: InvoiceOptions | undefined): InvoiceBody | undefined => (wanted && options?.available ? body() : undefined),
  };
}

export type InvoiceDraft = ReturnType<typeof useInvoiceDraft>;

/** Trường api từ chối (`details.field`), hay null khi lỗi không phải của form hoá đơn. */
export function invoiceErrorField(error: unknown): string | null {
  if (!isApiError(error, 'INVOICE_DETAILS_INVALID') && !isApiError(error, 'INVOICE_TAX_CODE_INVALID')) return null;
  return typeof error.details.field === 'string' ? error.details.field : 'name';
}
