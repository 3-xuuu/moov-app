import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { MoovAdminGate } from '@/features/moov-admin/ui/MoovAdminGate';
import { ADMIN_FONTS } from '@/shared/fontInter';

export const metadata: Metadata = { title: 'Moov admin', robots: { index: false } };

/** app.moovpark.com/moov-admin: khu của nhân viên Moov. Quyền thật do api kiểm tra (hasRole MOOV_ADMIN). */
export default function MoovAdminLayout({ children }: { children: ReactNode }) {
  return (
    // Cùng vỏ, token và font với quản trị trung tâm (Figma v3, V6-08).
    <div className={`${ADMIN_FONTS} admin-scope font-body`}>
      <MoovAdminGate>{children}</MoovAdminGate>
    </div>
  );
}
