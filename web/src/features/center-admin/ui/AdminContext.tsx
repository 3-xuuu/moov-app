'use client';

import { createContext, use } from 'react';
import type { components } from '@/shared/api/schema';

export type CenterRole = NonNullable<components['schemas']['AdminMe']['role']>;

/** Trung tâm đang quản trị (từ layout, tức host) và vai trò của người đang đăng nhập ở đó (từ /api/admin/me). */
export type AdminSession = {
  slug: string;
  name: string;
  logoUrl?: string;
  role: CenterRole;
  /** Trung tâm MOOV soạn kho giáo trình: không có app học sinh, không thêm khoá kho, có nút "Đưa vào kho". */
  isMoov: boolean;
  /** Nước thanh toán của trung tâm: nước bán mặc định của khoá mới. */
  country: string | null;
};

export const AdminContext = createContext<AdminSession | null>(null);

/** Chỉ dùng bên trong AdminGate: ở đó đã chắc chắn có phiên và vai trò. */
export function useAdminSession(): AdminSession {
  const session = use(AdminContext);
  if (!session) throw new Error('useAdminSession phải nằm trong AdminGate');
  return session;
}
