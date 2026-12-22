import { redirect } from 'next/navigation';

/** Địa chỉ cũ: phần của trung tâm giờ nằm ở trang giới thiệu của khoá. */
export default async function ShopLandingEditorPage({ params }: { params: Promise<{ courseId: string }> }) {
  const { courseId } = await params;
  redirect(`/admin/courses/${encodeURIComponent(courseId)}/intro?from=shop`);
}
