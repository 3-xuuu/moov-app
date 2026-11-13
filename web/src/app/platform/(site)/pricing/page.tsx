import { permanentRedirect } from 'next/navigation';

/** Đường dẫn cũ: bảng giá là trang của khu trung tâm từ khi tách hai khu (plan mục "Web công khai"). */
export default function OldPricingPage() {
  permanentRedirect('/educators/pricing');
}
