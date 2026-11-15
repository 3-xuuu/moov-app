import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AuthCentered, AuthPanel } from '@/features/auth/ui/AuthShell';
import { TopupReturn } from '@/features/center-admin/ui/wallet/TopupReturn';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('centerAdmin.wallet.return');
  return { title: `${t('title')} · Moov App`, robots: { index: false } };
}

/**
 * app.moovpark.com/payments/topup/<đơn>: VNPAY trả khách về đây (merchant cấu hình theo một tên miền, plan mục 4.10). Trang
 * chỉ tìm trung tâm của đơn rồi chuyển sang Ví của trung tâm đó, nơi hiện kết quả thật (đọc từ IPN, không từ tham số VNPAY
 * gắn vào link này).
 */
export default async function TopupReturnPage({ params }: { params: Promise<{ orderId: string }> }) {
  const { orderId } = await params;
  const t = await getTranslations('centerAdmin.wallet.return');
  return (
    <AuthCentered>
      <AuthPanel title={t('title')}>
        <TopupReturn orderId={orderId} />
      </AuthPanel>
    </AuthCentered>
  );
}
