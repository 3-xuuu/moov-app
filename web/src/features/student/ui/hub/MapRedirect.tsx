'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect } from 'react';
import { useStudentMe } from '../useStudentMe';
import { mapCourseId, useStudentHome } from './queries';
import { CARD, FOCUS } from './styles';

/**
 * `/map`: "Bản đồ" ở thanh điều hướng mở bản đồ khoá đang học tiếp. Khoá đó chỉ biết sau khi đọc `/api/student/home`, nên
 * thanh điều hướng dẫn tới đây thay vì gọi api đó ở mọi màn (menu Em không cần dữ liệu trang chủ). Từ trang chủ thì dữ liệu
 * đã có trong cache nên chuyển ngay.
 */
export function MapRedirect() {
  const t = useTranslations('student.hub');
  const router = useRouter();
  const me = useStudentMe();
  const home = useStudentHome();
  const target = mapCourseId(home.data);

  useEffect(() => {
    if (target) router.replace(`/courses/${target}`);
  }, [router, target]);

  if (me.isPending || home.isPending || target) return <p className="text-base text-site-muted">…</p>;
  return (
    <div className={`mx-auto max-w-md p-6 ${CARD}`}>
      <p className="text-base text-site-text-2">{t('noMap')}</p>
      <Link href="/activate" className={`mt-3 inline-flex min-h-11 items-center font-display font-bold text-site-navy ${FOCUS}`}>
        {t('enterCode')}
      </Link>
    </div>
  );
}
