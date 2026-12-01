'use client';

import { createContext, use, type ReactNode } from 'react';

/** Phần thương hiệu của trung tâm mà giao diện học sinh cần ngoài màu và font (đã đi qua CSS variable): ảnh bìa, lời chào, linh vật, công tắc ẩn Moov (C4). */
export type StudentBrand = {
  coverUrl: string | null;
  greeting: string | null;
  mascot: string | null;
  hideMoovBadge: boolean;
};

const DEFAULT: StudentBrand = { coverUrl: null, greeting: null, mascot: null, hideMoovBadge: false };

const BrandContext = createContext<StudentBrand>(DEFAULT);

/** Layout học sinh (server) đặt một lần; mọi màn bên dưới đọc bằng {@link useStudentBrand}. Ngoài layout (test, màn riêng) thì là mặc định của Moov. */
export function StudentBrandProvider({ value, children }: { value: StudentBrand; children: ReactNode }) {
  return <BrandContext value={value}>{children}</BrandContext>;
}

export function useStudentBrand(): StudentBrand {
  return use(BrandContext);
}
