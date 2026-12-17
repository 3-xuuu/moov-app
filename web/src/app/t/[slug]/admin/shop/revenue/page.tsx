import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { RevenueScreen } from '@/features/center-admin/ui/shop/RevenueScreen';

export default function RevenuePage() {
  return (
    <RequireOwner>
      <RevenueScreen />
    </RequireOwner>
  );
}
