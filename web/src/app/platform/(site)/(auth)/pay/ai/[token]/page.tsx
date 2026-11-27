import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AuthCentered, AuthPanel } from '@/features/auth/ui/AuthShell';
import { AiPayLink } from '@/features/payments/ui/AiPay';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('payments.ai');
  return { title: `${t('title')} · Moov App`, robots: { index: false } };
}

/** app.moovpark.com/pay/ai/<token>: link trả tiền AI Credit con gửi bố mẹ (không cần đăng nhập). Dữ liệu lấy ở trình duyệt. */
export default async function AiPayPage({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  const t = await getTranslations('payments.ai');
  return (
    <AuthCentered>
      <AuthPanel title={t('title')}>
        <AiPayLink token={token} />
      </AuthPanel>
    </AuthCentered>
  );
}
