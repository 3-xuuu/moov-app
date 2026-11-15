import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { WalletScreen } from '@/features/center-admin/ui/wallet/WalletScreen';

/** Ví & Thanh toán (Figma V5-02): số dư, mức nạp tối thiểu, sổ credit. Chỉ chủ trung tâm. */
export default function WalletPage() {
  return (
    <RequireOwner>
      <WalletScreen />
    </RequireOwner>
  );
}
