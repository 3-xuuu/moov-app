'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from '../AdminContext';
import { LandingSection } from '../shop/LandingEditorScreen';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { CourseOverviewPanel } from './CourseOverviewPanel';
import { useCourseTree } from './courseTree';

/**
 * Một chỗ soạn trang giới thiệu của một khoá: nội dung khoá (giáo viên trở lên; dùng cho trang phụ huynh và trang giới thiệu trong app) rồi phần
 * riêng của trung tâm trên trang công khai (chỉ chủ trung tâm, khoá đã xuất bản; trung tâm MOOV không bán nên không có).
 */
export function CourseIntroScreen({ courseId }: { courseId: string }) {
  const t = useTranslations('centerAdmin.studio.intro');
  const tShop = useTranslations('centerAdmin.shop.landings');
  const fromShop = useSearchParams().get('from') === 'shop';
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const session = useAdminSession();
  const course = useCourseTree(courseId);
  useShellCrumb(course.data?.title);

  if (course.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  // Đã có dữ liệu thì một lần tải lại hỏng không được gỡ form đang gõ.
  if (!course.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(course.error)}</Notice>
        <Button onClick={() => course.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  const tree = course.data;

  return (
    <div className="flex max-w-[760px] flex-col gap-5">
      <Link href={fromShop ? '/admin/shop/landings' : `/admin/courses/${courseId}`} className="inline-flex min-h-11 items-center self-start text-sm font-medium text-accent-ink underline">
        {fromShop ? tShop('back') : t('back')}
      </Link>
      <div>
        <h1 className="text-2xl font-semibold break-words">{t('title')}</h1>
        <p className="mt-1 text-sm text-muted break-words">{tree.title}</p>
      </div>
      {tree.archivedAt ? <Notice tone="info">{t('archived')}</Notice>
        : <CourseOverviewPanel courseId={courseId} languages={tree.languages ?? [tree.teachingLanguage ?? 'vi']} />}
      {session.isMoov || tree.archivedAt ? null : (
        <section aria-labelledby="course-intro-center" className="flex flex-col gap-4 rounded-[var(--radius-card)] border border-border bg-surface p-4">
          <h2 id="course-intro-center" className="text-lg font-semibold">{t('centerPart')}</h2>
          {session.role !== 'OWNER' ? <p className="text-sm text-muted">{t('ownerOnly')}</p>
            : tree.publishedAt ? <LandingSection courseId={courseId} />
              : <p className="text-sm text-muted">{t('publishFirst')}</p>}
        </section>
      )}
    </div>
  );
}
