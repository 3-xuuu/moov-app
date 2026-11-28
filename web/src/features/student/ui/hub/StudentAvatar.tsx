'use client';

import { AvatarFace } from './AvatarFace';
import { useStudentProgress } from './queries';

/**
 * Avatar của chính học sinh đang đăng nhập: Moov AI mặc trang phục và khung đã mua ở Cửa hàng (`progress.outfit`,
 * `progress.frame`), chưa mua gì thì chữ đầu của biệt danh trên nền navy, chưa đặt biệt danh thì hình người. Xem `AvatarFace`.
 */
export function StudentAvatar({ size }: { size: number }) {
  const progress = useStudentProgress();
  const initial = progress.data?.nickname ? Array.from(progress.data.nickname.trim())[0]?.toLocaleUpperCase() : undefined;
  return <AvatarFace size={size} initial={initial} outfit={progress.data?.outfit} frame={progress.data?.frame} />;
}
