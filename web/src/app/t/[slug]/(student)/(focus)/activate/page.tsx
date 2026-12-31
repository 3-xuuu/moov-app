import { notFound } from 'next/navigation';
import { ActivateScreen } from '@/features/student/ui/ActivateScreen';
import { getPublicCenter } from '@/shared/api/server';

type Props = { params: Promise<{ slug: string }>; searchParams: Promise<{ code?: string | string[]; signup?: string | string[] }> };

/**
 * <slug>.app.moovpark.com/activate?code=XXXX-XXXX-XXXX-XXXX: đích của QR trên thẻ in (plan mục 4.7). Mã điền sẵn vào ô
 * nhập; học sinh vẫn phải bấm kích hoạt. `?signup=1` (nút "Em chưa có tài khoản" ở trang chủ) mở thẳng form tạo tài khoản.
 */
export default async function ActivatePage({ params, searchParams }: Props) {
  const { slug } = await params;
  const { code, signup } = await searchParams;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  return (
    <ActivateScreen
      initialCode={typeof code === 'string' ? code.slice(0, 40) : ''}
      initialSignUp={signup === '1'}
      center={{ name: center.appName ?? center.name ?? slug, logoUrl: center.logoUrl ?? null }}
    />
  );
}
