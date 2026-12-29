'use client';

import { createContext, use, type ReactNode } from 'react';
import { DEFAULT_LAYOUT, type AppLayout } from '@/shared/appLayout';
import type { NodeShape } from '@/shared/brand';

/** Phần thương hiệu của trung tâm mà giao diện học sinh cần ngoài màu và font (đã đi qua CSS variable): ảnh bìa, lời chào, linh vật, công tắc ẩn Moov (C4), hình và màu nút bản đồ, bố cục app (Nhóm 14). */
export type StudentBrand = {
  /** Tên trung tâm như app đang hiện (người gửi của thông báo tự soạn). */
  centerName: string;
  coverUrl: string | null;
  greeting: string | null;
  mascot: string | null;
  hideMoovBadge: boolean;
  /** null: nút là nhân vật của từng thế giới. */
  nodeShape: NodeShape | null;
  /** null: xanh Moov. */
  nodeColor: string | null;
  layout: AppLayout;
};

const DEFAULT: StudentBrand = { centerName: 'Moov App', coverUrl: null, greeting: null, mascot: null, hideMoovBadge: false, nodeShape: null, nodeColor: null, layout: DEFAULT_LAYOUT };

const BrandContext = createContext<StudentBrand>(DEFAULT);

/** Layout học sinh (server) đặt một lần; mọi màn bên dưới đọc bằng {@link useStudentBrand}. Ngoài layout (test, màn riêng) thì là mặc định của Moov. */
export function StudentBrandProvider({ value, children }: { value: StudentBrand; children: ReactNode }) {
  return <BrandContext value={value}>{children}</BrandContext>;
}

export function useStudentBrand(): StudentBrand {
  return use(BrandContext);
}
