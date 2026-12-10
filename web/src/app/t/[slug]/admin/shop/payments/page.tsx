import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { PaymentAccountsScreen } from '@/features/center-admin/ui/shop/PaymentAccountsScreen';

/** Cửa hàng khoá, tài khoản nhận tiền (Figma V6-07). Chỉ chủ trung tâm. */
export default function ShopPaymentsPage() {
  return (
    <RequireOwner>
      <PaymentAccountsScreen />
    </RequireOwner>
  );
}
