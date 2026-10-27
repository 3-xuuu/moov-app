import { BrandingScreen } from '@/features/center-admin/ui/BrandingScreen';
import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';

/** <slug>.app.moovpark.com/admin/branding: tên app, màu chính, logo và icon (chỉ chủ trung tâm). */
export default function BrandingPage() {
  return (
    <RequireOwner>
      <BrandingScreen />
    </RequireOwner>
  );
}
