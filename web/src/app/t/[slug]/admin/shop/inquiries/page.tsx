import { RequireOwner } from '@/features/center-admin/ui/RequireOwner';
import { InquiriesScreen } from '@/features/center-admin/ui/shop/InquiriesScreen';

/** Đăng ký tư vấn từ trang giới thiệu khoá cho phụ huynh. Chỉ chủ trung tâm (có tên, số điện thoại của phụ huynh và tên con). */
export default function ShopInquiriesPage() {
  return (
    <RequireOwner>
      <InquiriesScreen />
    </RequireOwner>
  );
}
