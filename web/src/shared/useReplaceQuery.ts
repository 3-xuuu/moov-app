'use client';

import { usePathname, useRouter, useSearchParams } from 'next/navigation';

/**
 * Sửa query của trang hiện tại bằng `router.replace` (bộ lọc, số trang nằm trên URL). Không dùng `URLSearchParams.size`:
 * Safari dưới 17 chưa có, mọi lần bấm sẽ xoá hết query.
 */
export function useReplaceQuery(): (edit: (query: URLSearchParams) => void) => void {
  const params = useSearchParams();
  const router = useRouter();
  const pathname = usePathname();
  return (edit) => {
    const query = new URLSearchParams(params);
    edit(query);
    const search = query.toString();
    router.replace(search ? `${pathname}?${search}` : pathname, { scroll: false });
  };
}
