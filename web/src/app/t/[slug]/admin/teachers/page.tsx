import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { TeachersScreen } from '@/features/center-admin/ui/TeachersScreen';

/** <slug>.app.moovpark.com/admin/teachers: giáo viên của trung tâm (chỉ chủ trung tâm). */
export default function TeachersPage() {
  return (
    <RequireOwner>
      <TeachersScreen />
    </RequireOwner>
  );
}
