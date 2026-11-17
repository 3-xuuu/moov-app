'use client';

import { createContext, use, useEffect } from 'react';

/** Chỗ màn con ghi tên mục đang mở vào thanh trên của `AppShell` ("Khoá học & Studio / Cambridge Movers"). */
export const ShellCrumbContext = createContext<(crumb: string | null) => void>(() => {});

/** Màn con gọi để thanh trên hiện thêm tên mục sau tên màn; rời màn thì tự bỏ. `null` hay rỗng là không hiện. */
export function useShellCrumb(crumb: string | null | undefined) {
  const setCrumb = use(ShellCrumbContext);
  useEffect(() => {
    setCrumb(crumb || null);
    return () => setCrumb(null);
  }, [crumb, setCrumb]);
}
