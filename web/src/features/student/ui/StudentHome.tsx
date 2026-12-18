'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CodeCard } from './hub/CodeCard';
import { QuestCard } from './hub/QuestCard';
import { useStudentEnrollments, useStudentHome } from './hub/queries';
import { AvatarPrompt } from './hub/AvatarPrompt';
import { ResumeHero } from './hub/ResumeHero';
import { StreakCard } from './hub/StreakCard';
import { WorldCards } from './hub/WorldCards';
import { InstallGuide } from './auth/InstallGuide';
import { NightShell } from './auth/NightShell';
import { StudentLogin } from './StudentLogin';
import { STUDENT_ME_KEY, useStudentMe } from './useStudentMe';
import { BrandBanner } from './hub/BrandBanner';

/**
 * Trang chủ app học sinh (Figma v3: V1-01 máy tính, V3-07 điện thoại). Câu hỏi của màn: "Hôm nay học tiếp gì?", nên thẻ
 * "Học tiếp" lớn nhất. Máy tính hai cột: cột chính là học tiếp và các thế giới, cột phải là chuỗi ngày và ô nhập mã.
 * Thẻ nhiệm vụ hằng ngày (U7) nằm giữa chuỗi ngày và ô nhập mã. Phòng thi, Kiểm tra trình độ, Cửa hàng của Figma chưa làm (GĐ2 hoặc chưa có trong api).
 */
export function StudentHome({ slug, centerName, logoUrl }: { slug: string; centerName: string; logoUrl: string | null }) {
  const t = useTranslations('student.hub');
  const queryClient = useQueryClient();
  const me = useStudentMe();

  if (me.isPending) return <HomeSkeleton />;
  if (!me.data) {
    // Chưa đăng nhập (V3-01, V3-02): màn cửa vào nền navy phủ cả thanh điều hướng.
    return (
      <NightShell center={{ name: centerName, logoUrl }} bubble={t('signInBubble')}>
        <StudentLogin onLoggedIn={(session) => queryClient.setQueryData(STUDENT_ME_KEY, session)} />
      </NightShell>
    );
  }
  return <SignedInHome slug={slug} centerName={centerName} logoUrl={logoUrl} />;
}

function SignedInHome({ slug, centerName, logoUrl }: { slug: string; centerName: string; logoUrl: string | null }) {
  const t = useTranslations('student.hub');
  const errorText = useErrorMessage();
  const home = useStudentHome();
  const enrollments = useStudentEnrollments();
  // Không gọi /api/student/courses ở đây: mọi API học bài đi qua StudentDevices.requireActive, hàm đó giành chỗ "máy đang
  // học" và đánh dấu máy đã học (tính vào hạn mức tự xoá máy). Trang chủ chỉ dùng /api/student/home (không qua cổng đó).
  if (home.isPending || enrollments.isPending) return <HomeSkeleton />;
  if (home.isError || enrollments.isError) return <Notice tone="error">{errorText(home.error ?? enrollments.error)}</Notice>;

  return (
    <>
      <h1 className="sr-only">{t('title', { center: centerName })}</h1>
      {/* Ảnh bìa, lời chào và linh vật của trung tâm (C4); trung tâm chưa đặt gì thì không có khối này. */}
      <BrandBanner />
      {/* Em mới vào: chọn avatar miễn phí (không cần cấp độ); chọn rồi thẻ này tự ẩn. */}
      <AvatarPrompt />
      {/* Gợi ý cài app: chỉ điện thoại, chưa cài, và em chưa bấm "Để sau" (InstallGuide tự quyết). */}
      <div className="mb-6 empty:hidden lg:hidden">
        <InstallGuide center={{ name: centerName, logoUrl }} dismissSlug={slug} />
      </div>
      {/* Một bản mỗi khối (ô nhập mã không bị lặp): điện thoại xếp theo thứ tự, máy tính đưa chuỗi ngày và ô nhập mã sang
          cột phải bằng vị trí lưới. */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(340px,460px)] lg:items-start lg:gap-x-6 lg:gap-y-5">
        <div className="min-w-0 lg:row-span-4">
          <ResumeHero home={home.data} enrollments={enrollments.data} />
          <WorldCards home={home.data} enrollments={enrollments.data} centerName={centerName} />
        </div>
        <div className="lg:col-start-2 lg:row-start-1">
          <StreakCard />
        </div>
        <div className="lg:col-start-2 lg:row-start-2">
          <QuestCard />
        </div>
        <div className="lg:col-start-2 lg:row-start-3">
          <CodeCard />
        </div>
      </div>
    </>
  );
}

function HomeSkeleton() {
  return (
    <div aria-hidden="true" className="grid grid-cols-1 gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(340px,460px)]">
      <div>
        <div className="h-[300px] animate-pulse rounded-[calc(28px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none lg:h-[340px]" />
        <div className="mt-9 grid grid-cols-2 gap-5 lg:grid-cols-3">
          <div className="h-56 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />
          <div className="h-56 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />
        </div>
      </div>
      <div className="hidden h-40 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none lg:block" />
    </div>
  );
}
