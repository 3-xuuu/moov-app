'use client';

import { useTranslations } from 'next-intl';
import { GlobeIcon } from './icons';
import { LanguageMenu } from './LanguageMenu';

/**
 * Chọn ngôn ngữ cho hai khu quản trị (trung tâm và Moov admin), dùng token của `admin-scope` nên cùng dáng với các chip khác ở thanh trên. Trên điện thoại `topRight` nằm đầu menu và nút
 * này đứng bên trái, nên danh sách mở sang phải; ở thanh trên của máy tính thì mở sang trái.
 */
export function LocaleSelect() {
  const t = useTranslations('common');
  return (
    <LanguageMenu
      label={t('language')}
      icon={<GlobeIcon />}
      buttonClass="flex h-11 touch-manipulation items-center gap-1.5 rounded-lg bg-raised px-3 text-xs font-semibold text-ink hover:bg-accent-soft focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary lg:h-[38px]"
      panelClass="left-0 border-border bg-surface text-ink lg:right-0 lg:left-auto"
      itemClass="hover:bg-raised aria-[current=true]:bg-accent-soft aria-[current=true]:text-accent-ink focus-visible:outline-primary"
    />
  );
}
