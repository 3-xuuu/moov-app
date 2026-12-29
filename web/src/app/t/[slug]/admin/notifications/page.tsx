import { InboxScreen } from '@/features/inbox/ui/InboxScreen';

/** <slug>.app.moovpark.com/admin/notifications: hộp thư của nhân sự trung tâm (giáo viên trở lên; `?filter=unread&page=`). */
export default function CenterNotificationsPage() {
  return <InboxScreen area="center" />;
}
