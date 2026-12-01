import { redirect } from 'next/navigation';

/**
 * Kho Moov đã được thay bằng Mẫu khoá học (C2): địa chỉ cũ chuyển sang trang mới. Khoá kho đã thêm vẫn mở được ở `/admin/library/<khoá>` từ thẻ khoá
 * ở màn Khoá học (api và `center_courses` không đổi).
 */
export default function LibraryPage() {
  redirect('/admin/templates');
}
