import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { TopupScreen } from '@/features/center-admin/ui/wallet/TopupScreen';

/** Nạp credit qua VNPAY (Figma V5-03). Chỉ chủ trung tâm. */
export default function TopupPage() {
  return (
    <RequireOwner>
      <TopupScreen />
    </RequireOwner>
  );
}
