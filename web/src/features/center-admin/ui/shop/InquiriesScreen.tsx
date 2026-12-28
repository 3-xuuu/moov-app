'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useState } from 'react';
import { isLocale, LANGUAGES, localeTag } from '@/i18n/config';
import { api } from '@/shared/api/http';
import { countryName } from '@/shared/countries';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ShopFrame } from './ShopTabs';

type Status = 'NEW' | 'CONTACTED' | 'CLOSED';
/** `phone` hoặc `email` luôn có một; `childName` chỉ hỏi ở Việt Nam; `locale` là tiếng phụ huynh đang xem, để trả lời. */
type Inquiry = {
  id: string; courseKey: string; kind: string; parentName: string; phone?: string | null; email?: string | null; childName?: string | null; childAge: number;
  country?: string | null; locale?: string | null; status: Status; createdAt: string;
};
type Page = { items: Inquiry[]; total: number };
const SIZE = 20;

/** Đăng ký tư vấn từ trang giới thiệu khoá (V123): chủ trung tâm liên hệ lại rồi đánh dấu. Số điện thoại bấm gọi được, email bấm viết được. */
export function InquiriesScreen() {
  const t = useTranslations('centerAdmin.shop.inquiries');
  const locale = useLocale();
  const errorText = useErrorMessage();
  const client = useQueryClient();
  const [size, setSize] = useState(SIZE);
  const list = useQuery({ queryKey: ['admin', 'shop', 'inquiries', size], queryFn: () => api.get<Page>('/api/admin/shop/inquiries', { size }), staleTime: 0 });
  const setStatus = useMutation({
    mutationFn: ({ id, status }: { id: string; status: Status }) => api.put(`/api/admin/shop/inquiries/${id}/status`, { status }),
    onSuccess: () => client.invalidateQueries({ queryKey: ['admin', 'shop', 'inquiries'] }),
  });
  return (
    <ShopFrame>
      <div className="flex max-w-[760px] flex-col gap-4">
        <p className="text-sm text-muted">{t('subtitle')}</p>
        {list.isPending ? (
          <p role="status" className="text-sm text-muted">…</p>
        ) : list.isError ? (
          <Notice tone="error">{errorText(list.error)}</Notice>
        ) : list.data.items.length === 0 ? (
          <p className="text-sm text-muted">{t('empty')}</p>
        ) : (
          <>
            <ul className="flex flex-col gap-3">
              {list.data.items.map((item) => (
                <li key={item.id} className="flex flex-col gap-3 rounded-[var(--radius-card)] bg-raised p-4 sm:flex-row sm:items-center sm:justify-between">
                  <div className="min-w-0">
                    <p className="font-semibold break-words">
                      {item.parentName}
                      {item.phone ? <> · <a href={`tel:${item.phone}`} className="inline-block py-2 text-accent-ink underline">{item.phone}</a></> : null}
                      {item.email ? <> · <a href={`mailto:${item.email}`} className="inline-block py-2 text-accent-ink underline break-all">{item.email}</a></> : null}
                    </p>
                    <p className="text-sm text-muted">{item.childName ? t('child', { name: item.childName, age: item.childAge }) : t('childAge', { age: item.childAge })} · {t('course', { course: item.courseKey })}</p>
                    {item.country || item.locale ? (
                      <p className="text-sm text-muted">
                        {[
                          item.country ? t('country', { country: countryName(item.country, locale) }) : null,
                          item.locale && isLocale(item.locale) ? t('replyLanguage', { language: LANGUAGES[item.locale].name }) : null,
                        ].filter(Boolean).join(' · ')}
                      </p>
                    ) : null}
                    <p className="text-sm text-muted">{new Date(item.createdAt).toLocaleString(localeTag(locale))} · {t(`status.${item.status}`)}</p>
                  </div>
                  <div className="flex shrink-0 gap-2">
                    {item.status === 'NEW' ? <Button variant="secondary" disabled={setStatus.isPending} onClick={() => setStatus.mutate({ id: item.id, status: 'CONTACTED' })}>{t('markContacted')}</Button> : null}
                    {item.status !== 'CLOSED' ? <Button variant="secondary" disabled={setStatus.isPending} onClick={() => setStatus.mutate({ id: item.id, status: 'CLOSED' })}>{t('markClosed')}</Button> : <Button variant="secondary" disabled={setStatus.isPending} onClick={() => setStatus.mutate({ id: item.id, status: 'NEW' })}>{t('reopen')}</Button>}
                  </div>
                </li>
              ))}
            </ul>
            {list.data.total > size ? <Button variant="secondary" onClick={() => setSize(size + SIZE)}>{t('more')}</Button> : null}
          </>
        )}
        {setStatus.isError ? <Notice tone="error">{errorText(setStatus.error)}</Notice> : null}
      </div>
    </ShopFrame>
  );
}
