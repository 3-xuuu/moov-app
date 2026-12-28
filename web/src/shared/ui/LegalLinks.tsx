'use client';

import { createContext, use, type ReactNode } from 'react';

/**
 * Link trong các ô đồng ý trên trang của trung tâm (kích hoạt mã, mua khoá): Điều khoản luôn là của Moov App ở trang Moov, còn chính sách bảo mật là của trung tâm
 * nếu họ đã đặt (V183), không thì của Moov App. Layout (server) tính một lần rồi đặt ở đây; xem `legalLinks` (shared/api/server.ts).
 */
export type LegalLinks = {
  /** Origin của trang Moov. Không suy được từ origin đang mở: tên miền riêng của trung tâm không nằm dưới tên miền gốc. */
  moovOrigin: string;
  /** Link của trung tâm, hoặc `/privacy-policy` cho văn bản; null là trung tâm chưa đặt. */
  centerPolicy: string | null;
};

const LegalContext = createContext<LegalLinks>({ moovOrigin: '', centerPolicy: null });

export function LegalLinksProvider({ value, children }: { value: LegalLinks; children: ReactNode }) {
  return <LegalContext value={value}>{children}</LegalContext>;
}

// Phần đệm dọc của thẻ inline nới vùng bấm lên hơn 44px mà không đẩy dòng chữ. Bấm link trong <label> không đánh dấu ô (link là nội dung tương tác).
const LINK = 'py-3.5 font-semibold underline underline-offset-4 focus-visible:outline-2 focus-visible:outline-site-navy';

function newTab(href: string) {
  return function ConsentLink(chunks: ReactNode) {
    return (
      <a href={href} target="_blank" rel="noopener" className={LINK}>
        {chunks}
      </a>
    );
  };
}

/** Hai thẻ `<terms>`, `<privacy>` cho `t.rich`. */
export function useConsentLinks() {
  const { moovOrigin, centerPolicy } = use(LegalContext);
  return { hasCenterPolicy: centerPolicy !== null, tags: { terms: newTab(`${moovOrigin}/terms`), privacy: newTab(centerPolicy ?? `${moovOrigin}/privacy`) } };
}
