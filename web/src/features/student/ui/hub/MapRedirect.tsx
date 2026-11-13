'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect } from 'react';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { mapCourseId, preparingCourses, useStudentEnrollments, useStudentHome } from './queries';
import { CARD, FOCUS } from './styles';

/**
 * `/map`: "Bản đồ" ở thanh điều hướng mở bản đồ khoá đang học tiếp. Khoá đó chỉ biết sau khi đọc `/api/student/home`, nên
 * thanh điều hướng dẫn tới đây thay vì gọi api đó ở mọi màn (menu Em không cần dữ liệu trang chủ). Từ trang chủ thì dữ liệu
 * đã có trong cache nên chuyển ngay. Chưa đăng nhập, lỗi tải, khoá chưa có bài: mỗi trường hợp một câu riêng.
 */
export function MapRedirect() {
  const t = useTranslations('student.hub');
  const router = useRouter();
  const me = useStudentMe();
  const home = useStudentHome();
  const target = mapCourseId(home.data);
  // Danh sách khoá đã kích hoạt chỉ cần cho câu báo khi không có bản đồ để mở.
  const enrollments = useStudentEnrollments(home.isSuccess && !target);

  useEffect(() => {
    if (target) router.replace(`/courses/${target}`);
  }, [router, target]);

  if (me.isPending) return <p className="text-base text-site-muted">…</p>;
  if (!me.data) {
    return (
      <Card>
        <Link href="/" className={`inline-flex min-h-11 items-center font-display font-bold text-site-navy ${FOCUS}`}>
          {t('signIn')}
        </Link>
      </Card>
    );
  }
  if (home.isError || enrollments.isError) {
    return (
      <Card>
        <StudentError error={home.error ?? enrollments.error} />
        <button type="button" onClick={() => void Promise.all([home.refetch(), enrollments.refetch()])} className={`mt-3 min-h-11 touch-manipulation font-display font-bold text-site-navy ${FOCUS}`}>
          {t('retry')}
        </button>
      </Card>
    );
  }
  if (home.isPending || target || enrollments.isPending) return <p className="text-base text-site-muted">…</p>;
  const preparing = preparingCourses(home.data, enrollments.data).some((item) => !item.expired);
  return (
    <Card>
      <p className="text-base text-site-text-2">{preparing ? t('empty.preparing.text') : t('noMap')}</p>
      {preparing ? null : (
        <Link href="/activate" className={`mt-3 inline-flex min-h-11 items-center font-display font-bold text-site-navy ${FOCUS}`}>
          {t('enterCode')}
        </Link>
      )}
    </Card>
  );
}

function Card({ children }: { children: React.ReactNode }) {
  return <div className={`mx-auto max-w-md p-6 ${CARD}`}>{children}</div>;
}
