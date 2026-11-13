'use client';

import { UserIcon } from './icons';
import { useStudentProgress } from './queries';

/**
 * Hình đại diện của học sinh: chữ đầu của biệt danh trên nền navy, chưa có biệt danh thì hình người. Học sinh không có tên
 * thật hay ảnh trong hệ thống (dữ liệu trẻ em, plan mục 4.9), nên không dùng ảnh avatar mẫu của Figma.
 */
export function StudentAvatar({ size }: { size: number }) {
  const progress = useStudentProgress();
  const initial = progress.data?.nickname ? Array.from(progress.data.nickname.trim())[0]?.toLocaleUpperCase() : undefined;
  return (
    <span
      aria-hidden="true"
      style={{ width: size, height: size, fontSize: size * 0.42 }}
      className="grid shrink-0 place-items-center rounded-full border-[3px] border-site-cyan bg-site-navy font-display font-bold text-white"
    >
      {initial ?? <UserIcon size={size * 0.48} />}
    </span>
  );
}
