import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { MoovAdminGate } from '@/features/moov-admin/ui/MoovAdminGate';

export const metadata: Metadata = { title: 'Moov admin', robots: { index: false } };

/** app.moovpark.com/moov-admin: khu của nhân viên Moov. Quyền thật do api kiểm tra (hasRole MOOV_ADMIN). */
export default function MoovAdminLayout({ children }: { children: ReactNode }) {
  return <MoovAdminGate>{children}</MoovAdminGate>;
}
