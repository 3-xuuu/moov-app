import { useEffect } from 'react';
import { loginUrl } from '@/shared/urls';

/**
 * Hết phiên (api trả `UNAUTHENTICATED`) thì sang trang đăng nhập, kèm `next` để quay lại đúng trang này. Dùng chung cho
 * các cổng của khu nhân sự (quản trị trung tâm, chọn trung tâm, Moov admin).
 *
 * Cố ý tải lại CẢ trang, không dùng router của Next: bỏ hết cache React Query của phiên cũ (máy dùng chung không thấy dữ
 * liệu của người trước), như `signOutTo` và `LoginForm`. `replace` để nút Back không quay về trang vừa bị đẩy ra (trang đó
 * khôi phục từ bfcache sẽ kẹt ở "Đang tải").
 *
 * @param onCenter cổng nằm ở trang của một trung tâm (trang đăng nhập ở trang Moov)
 */
export function useLoginRedirect(signedOut: boolean, onCenter: boolean): void {
  useEffect(() => {
    if (signedOut) window.location.replace(loginUrl(window.location.href, onCenter));
  }, [signedOut, onCenter]);
}
