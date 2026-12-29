import { InboxScreen } from '@/features/inbox/ui/InboxScreen';

/** app.moovpark.com/moov-admin/notifications: hộp thư của khu Moov admin (`?filter=unread&page=`). */
export default function MoovNotificationsPage() {
  return <InboxScreen area="moov" />;
}
