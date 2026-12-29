'use client';

/**
 * Mã giảm giá ở phía người mua (trang mua khoá, nạp code, Kim cương). Số tiền hiện trên nút trả tiền luôn là số api báo giá; đổi gói hay cách trả thì
 * hỏi lại, và mã không còn dùng được thì bỏ mức giảm, nói vì sao. Api tính lại lúc đặt đơn: màn gọi so số của đơn với số đã hiện.
 */
import { useQuery } from '@tanstack/react-query';
import { useFormatter } from 'next-intl';
import { useState } from 'react';
import type { components } from '@/shared/api/schema';

export type PromoQuote = components['schemas']['PromoQuote'];

/** Số tiền theo đơn vị nhỏ nhất của api (VND x 100, cent USD), viết theo ngôn ngữ đang xem. */
export function useMinorMoney() {
  const format = useFormatter();
  return (minor: number | undefined, currency: string | undefined) =>
    currency === 'USD'
      ? format.number((minor ?? 0) / 100, { style: 'currency', currency: 'USD' })
      : format.number((minor ?? 0) / 100, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
}

/**
 * @param key những gì làm giá đổi (gói, cách trả); `null` là chưa đủ để hỏi giá
 * @param ask gọi endpoint báo giá của màn này
 */
export function usePromo(key: ReadonlyArray<string | number> | null, ask: (code: string) => Promise<PromoQuote>) {
  const [draft, setDraft] = useState('');
  const [applied, setApplied] = useState<string | null>(null);
  const [blocked, setBlocked] = useState(false);
  const active = applied !== null && key !== null;
  const query = useQuery({
    queryKey: ['promo-quote', ...(key ?? []), applied],
    queryFn: () => ask(applied!),
    enabled: active,
    retry: false,
    staleTime: 0,
    // Không nhớ báo giá cũ: quay lại gói đã xem thì hỏi lại, không hiện mức giảm có thể đã hết.
    gcTime: 0,
  });

  return {
    draft,
    applied,
    blocked,
    /** Báo giá của đúng gói đang chọn; null khi không áp mã hay mã không dùng được. */
    quote: active && !query.isError ? (query.data ?? null) : null,
    error: active && query.isError ? query.error : null,
    /** Đang hỏi giá: số trên nút chưa chắc, khoá nút. */
    checking: active && query.isFetching,
    type(value: string) {
      setDraft(value);
      setApplied(null);
      setBlocked(false);
    },
    apply() {
      const code = draft.trim().toUpperCase();
      if (!code) return;
      setBlocked(false);
      if (code === applied) void query.refetch();
      else setApplied(code);
    },
    remove() {
      setDraft('');
      setApplied(null);
      setBlocked(false);
    },
    /** Đặt đơn thất bại vì mã (hết lượt giữa chừng...): hỏi lại để mức giảm không còn hiện. */
    recheck() {
      if (active) void query.refetch();
    },
    /** Gọi trước khi đặt đơn: ô còn mã chưa áp dụng thì không đặt (không thì người mua trả giá gốc mà tưởng đã giảm). */
    holdSubmit(): boolean {
      const pending = applied === null && draft.trim() !== '';
      setBlocked(pending);
      return pending;
    },
  };
}

export type Promo = ReturnType<typeof usePromo>;
