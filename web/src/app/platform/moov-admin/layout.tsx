import type { Metadata } from 'next';
import { getLocale } from 'next-intl/server';
import type { ReactNode } from 'react';
import { englishOnlyLang } from '@/i18n/config';
import { MoovAdminGate } from '@/features/moov-admin/ui/MoovAdminGate';
import { ADMIN_FONTS } from '@/shared/fontInter';

export const metadata: Metadata = { title: 'Moov admin', robots: { index: false } };

/** app.moovpark.com/moov-admin: khu của nhân viên Moov. Quyền thật do api kiểm tra (hasRole MOOV_ADMIN). */
export default async function MoovAdminLayout({ children }: { children: ReactNode }) {
  const locale = await getLocale();
  return (
    // Cùng vỏ, token và font với quản trị trung tâm (Figma v3, V6-08).
    // Khu này không dịch sang bốn ngôn ngữ mới (B29): chuỗi lấy bản tiếng Anh, `lang` để trình đọc màn hình đọc đúng giọng.
    <div lang={englishOnlyLang(locale)} className={`${ADMIN_FONTS} admin-scope font-body`}>
      <MoovAdminGate>{children}</MoovAdminGate>
    </div>
  );
}
