import { api } from '@/shared/api/http';

/**
 * Đăng xuất (thu hồi refresh token, xoá cookie) rồi chuyển hẳn sang trang đăng nhập.
 * @param loginUrl trang đăng nhập của Moov: từ trang trung tâm thì dựng bằng `platformUrl`, ở trang Moov thì `/login`
 */
export async function signOutTo(loginUrl: string): Promise<void> {
  try {
    await api.post<void>('/api/auth/logout');
  } finally {
    window.location.assign(loginUrl);
  }
}
