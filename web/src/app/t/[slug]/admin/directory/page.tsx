import { DirectoryScreen } from '@/features/center-admin/ui/DirectoryScreen';
import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';

/** <slug>.app.moovpark.com/admin/directory: bật, tắt và soạn thẻ của trung tâm trên danh bạ công khai (chỉ chủ trung tâm). */
export default function DirectoryPage() {
  return (
    <RequireOwner>
      <DirectoryScreen />
    </RequireOwner>
  );
}
