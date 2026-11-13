import { notFound } from 'next/navigation';
import { ActivateScreen } from '@/features/student/ui/ActivateScreen';
import { getPublicCenter } from '@/shared/api/server';

type Props = { params: Promise<{ slug: string }>; searchParams: Promise<{ code?: string | string[] }> };

/**
 * <slug>.app.moovpark.com/activate?code=XXXX-XXXX-XXXX-XXXX: đích của QR trên thẻ in (plan mục 4.7). Mã điền sẵn vào ô
 * nhập; học sinh vẫn phải bấm kích hoạt.
 */
export default async function ActivatePage({ params, searchParams }: Props) {
  const { slug } = await params;
  const { code } = await searchParams;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  return (
    <ActivateScreen
      initialCode={typeof code === 'string' ? code.slice(0, 40) : ''}
      center={{ name: center.appName ?? center.name ?? slug, logoUrl: center.logoUrl ?? null }}
    />
  );
}
