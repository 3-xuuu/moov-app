'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import type { ComponentType } from 'react';
import Link from 'next/link';
import { shown, type HomeBlock } from '@/shared/appLayout';
import { LoadError } from '@/shared/ui/LoadError';
import { safeNext } from '@/shared/urls';
import { useStudentBrand } from './brandContext';
import { CodeCard } from './hub/CodeCard';
import { QuestCard } from './hub/QuestCard';
import { useStudentEnrollments, useStudentHome } from './hub/queries';
import { AvatarPrompt } from './hub/AvatarPrompt';
import { ResumeHero } from './hub/ResumeHero';
import { StreakCard } from './hub/StreakCard';
import { WorldCards } from './hub/WorldCards';
import { enterSession } from './child/childAuth';
import { InstallGuide } from './auth/InstallGuide';
import { NightShell } from './auth/NightShell';
import { StudentLogin } from './StudentLogin';
import { useStudentMe } from './useStudentMe';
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

  const onLoggedIn = async (session: Parameters<Parameters<typeof StudentLogin>[0]['onLoggedIn']>[0]) => {
    await enterSession(queryClient, session);
    // Phải đặt mật khẩu mới trước: màn đó (PasswordGate) tự đi tiếp `next`; tải lại trang ngay thì mất mật khẩu tạm đang nhớ.
    if (session.student?.mustChangePassword) return;
    // "Đăng nhập lại" ở khối lỗi (`ErrorNotice`) dẫn về đây kèm `next` là trang đang học dở; chỉ nhận đường dẫn của chính trang này.
    const next = safeNext(new URLSearchParams(window.location.search).get('next'), window.location.origin);
    if (next) window.location.assign(next);
  };

  if (me.isPending) return <HomeSkeleton />;
  // CHƯA BIẾT có đăng nhập không (`undefined`, khác `null`): không hiện form đăng nhập, lần hỏi lại sau sẽ gỡ nó cùng những gì em đang gõ.
  if (me.data === undefined) {
    return (
      <NightShell center={{ name: centerName, logoUrl }}>
        <LoadError error={me.error} onRetry={() => void me.refetch()} />
      </NightShell>
    );
  }
  if (!me.data) {
    // Chưa đăng nhập (V3-01, V3-02): màn cửa vào nền navy phủ cả thanh điều hướng.
    return (
      <NightShell center={{ name: centerName, logoUrl }} bubble={t('signInBubble')}>
        <StudentLogin onLoggedIn={onLoggedIn} signUpHref="/activate?signup=1" />
      </NightShell>
    );
  }
  return <SignedInHome slug={slug} centerName={centerName} logoUrl={logoUrl} />;
}

function PracticeBlock() {
  const t = useTranslations('student.practice');
  return (
    <Link href="/practice" className="flex items-center gap-3 rounded-3xl border-b-4 border-site-lift bg-white p-4 font-display text-xl font-bold text-site-navy">
      <img src="/site/icon-practice.svg" width={56} height={56} alt="" />
      {t('title')}
    </Link>
  );
}

const SIDE_BLOCKS: Record<HomeBlock, ComponentType> = { streak: StreakCard, quests: QuestCard, code: CodeCard, practice: PracticeBlock };

function SignedInHome({ slug, centerName, logoUrl }: { slug: string; centerName: string; logoUrl: string | null }) {
  const t = useTranslations('student.hub');
  const { layout } = useStudentBrand();
  const home = useStudentHome();
  const enrollments = useStudentEnrollments();
  // Không gọi /api/student/courses ở đây: mọi API học bài đi qua StudentDevices.requireActive, hàm đó giành chỗ "máy đang
  // học" và đánh dấu máy đã học (tính vào hạn mức tự xoá máy). Trang chủ chỉ dùng /api/student/home (không qua cổng đó).
  if (home.isPending || enrollments.isPending) return <HomeSkeleton />;
  if (home.isError || enrollments.isError) return (
    <LoadError
      error={home.error ?? enrollments.error}
      onRetry={() => {
        void home.refetch();
        void enrollments.refetch();
      }}
    />
  );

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
      {/* Điện thoại xếp từ trên xuống; máy tính đưa các khối phụ sang cột phải. Khối nào hiện, thứ tự nào do trung tâm chọn (U6); ô nhập mã luôn có. */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(340px,460px)] lg:items-start">
        <div className="min-w-0">
          <ResumeHero home={home.data} enrollments={enrollments.data} />
          <WorldCards home={home.data} enrollments={enrollments.data} centerName={centerName} />
        </div>
        <div className="flex min-w-0 flex-col gap-6 lg:gap-5">
          {shown(layout.home).filter((block) => block !== 'practice' || !layout.menu.hidden.includes('practice')).map((block) => {
            const Block = SIDE_BLOCKS[block];
            return <Block key={block} />;
          })}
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
