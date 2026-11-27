import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AuthCentered, AuthPanel } from '@/features/auth/ui/AuthShell';
import { AiPayResult } from '@/features/payments/ui/AiPay';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('payments.ai.result');
  return { title: `${t('title')} · Moov App`, robots: { index: false } };
}

/** app.moovpark.com/payments/ai/<đơn>: cổng thanh toán trả khách về đây sau khi trả tiền AI Credit. */
export default async function AiPayResultPage({ params }: { params: Promise<{ orderId: string }> }) {
  const { orderId } = await params;
  const t = await getTranslations('payments.ai.result');
  return (
    <AuthCentered>
      <AuthPanel title={t('title')}>
        <AiPayResult orderId={orderId} />
      </AuthPanel>
    </AuthCentered>
  );
}
