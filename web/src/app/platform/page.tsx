import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { AuthShell } from '@/features/auth/ui/AuthShell';

/**
 * app.moovpark.com: lối vào đăng ký và đăng nhập. Trang giới thiệu thật (nội dung, hình ảnh) chờ bên kinh doanh chốt
 * nội dung; trang này chỉ đưa người dùng tới đúng form.
 */
export default async function PlatformHomePage() {
  const t = await getTranslations('platform');

  return (
    <AuthShell>
      <div className="mx-auto max-w-[420px]">
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-2 text-base text-muted">{t('tagline')}</p>
      <div className="mt-8 flex flex-col gap-3 sm:flex-row">
        <Link href="/register" className="inline-flex h-10 items-center justify-center rounded-[var(--radius-control)] bg-primary px-4 text-sm font-medium text-white hover:bg-black">
          {t('registerCta')}
        </Link>
        <Link href="/login" className="inline-flex h-10 items-center justify-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised">
          {t('signInCta')}
        </Link>
      </div>
      </div>
    </AuthShell>
  );
}
