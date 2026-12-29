import { CenterAnnouncements } from '@/features/announcements/ui/CenterAnnouncements';
import { getPublicCenter } from '@/shared/api/server';

/** <slug>.app.moovpark.com/admin/announcements: gửi thông báo cho học sinh của trung tâm (giáo viên trở lên). */
export default async function AnnouncementsPage({ params }: { params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  // Tên em thấy là tên APP (có thể khác tên trung tâm). Không đọc được thì khung xem trước dùng tên trung tâm, màn vẫn mở.
  const center = await getPublicCenter(slug).catch(() => null);
  return <CenterAnnouncements appName={center?.appName ?? null} />;
}
