import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AuthCentered, AuthPanel } from '@/features/auth/ui/AuthShell';
import { CourseReturn } from '@/features/buy/CourseReturn';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('buy.return');
  return { title: `${t('title')} · Moov App`, robots: { index: false } };
}

/** app.moovpark.com/payments/course/<đơn cổng>: VNPAY trả khách về đây, trang chỉ chuyển sang trang đơn mua ở host của trung tâm bán. */
export default async function CourseReturnPage({ params }: { params: Promise<{ orderId: string }> }) {
  const { orderId } = await params;
  const t = await getTranslations('buy.return');
  return (
    <AuthCentered>
      <AuthPanel title={t('title')}>
        <CourseReturn orderId={orderId} />
      </AuthPanel>
    </AuthCentered>
  );
}
