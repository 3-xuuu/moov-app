import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { LandingsScreen } from '@/features/center-admin/ui/shop/LandingsScreen';

/** Trang giới thiệu khoá cho phụ huynh: danh sách khoá của trung tâm. Chỉ chủ trung tâm. */
export default function ShopLandingsPage() {
  return (
    <RequireOwner>
      <LandingsScreen />
    </RequireOwner>
  );
}
