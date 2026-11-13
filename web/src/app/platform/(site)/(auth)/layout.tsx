import type { ReactNode } from 'react';

/** Vùng `.site-auth` đổi dáng ô nhập và nút dùng chung (globals.css). Khung từng trang do `AuthSplit`/`AuthCentered` dựng. */
export default function AuthLayout({ children }: { children: ReactNode }) {
  return <div className="site-auth flex flex-1 flex-col">{children}</div>;
}
