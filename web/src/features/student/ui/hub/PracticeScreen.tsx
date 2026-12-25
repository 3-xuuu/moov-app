'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { Notice } from '@/shared/ui/Notice';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { useStudentMe } from '../useStudentMe';
import { practiceHref, usePractice, type PracticeItem, type PracticeType } from './practice';
import { BTN_ORANGE, CARD, FOCUS, H2 } from './styles';

/**
 * Luyện nói và Luyện viết (C6; chưa có frame Figma, dựng theo ngôn ngữ của các màn game): danh sách bài có bài tập loại đó trong khoá còn hạn, mỗi dòng có khoá, tiến độ và nút vào luyện. Luyện nói
 * cần Moov AI (api chấm phát âm) nên bài vẫn mở được khi AI tắt: em nghe mẫu và nộp, chỉ không có điểm. Luyện viết gồm bài viết trong bài học và đề thi có phần Viết.
 */
export function PracticeScreen({ type }: { type: PracticeType }) {
  const t = useTranslations(`student.practice.${type}`);
  const tCommon = useTranslations('student.practice');
  const errorText = useErrorMessage();
  const me = useStudentMe();
  const practice = usePractice(type);

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <div className={`mx-auto max-w-md p-6 text-center ${CARD}`}>
        <p className="text-base text-site-text-2">{tCommon('signedOut')}</p>
        <Link href="/" className={`${BTN_ORANGE} mt-4`}>
          {tCommon('signIn')}
        </Link>
      </div>
    );
  }
  return (
    <div className="mx-auto flex w-full max-w-[900px] flex-col gap-5">
      <div>
        <h1 className={H2}>{t('title')}</h1>
        <p className="mt-1 max-w-[620px] text-[15px] text-site-text-2">{t('hint')}</p>
      </div>
      {practice.isError ? <Notice tone="error">{errorText(practice.error)}</Notice> : null}
      {practice.isPending ? (
        <div className={`h-40 animate-pulse ${CARD}`} aria-hidden="true" />
      ) : practice.data && (practice.data.items ?? []).length > 0 ? (
        <ul className="flex flex-col gap-3" aria-label={t('title')}>
          {(practice.data.items ?? []).map((item) => (
            <PracticeRow key={item.lessonId} item={item} type={type} />
          ))}
        </ul>
      ) : practice.isSuccess ? (
        <div className={`p-6 text-center ${CARD}`}>
          <p className="font-display text-lg font-bold text-site-ink">{t('emptyTitle')}</p>
          <p className="mt-1 text-[15px] text-site-text-2">{t('emptyText')}</p>
        </div>
      ) : null}
    </div>
  );
}

function PracticeRow({ item, type }: { item: PracticeItem; type: PracticeType }) {
  const t = useTranslations(`student.practice.${type}`);
  const tCommon = useTranslations('student.practice');
  const total = item.activities ?? 0;
  const done = item.activitiesDone ?? 0;
  const finished = total > 0 && done >= total;
  return (
    <li className={`flex flex-wrap items-center gap-4 p-4 ${CARD}`}>
      <img src={planetImage(worldOfCourse(item.courseId ?? '', item.world))} alt="" width={56} height={56} loading="lazy" className="size-14 shrink-0 object-contain" />
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-semibold text-site-muted">{item.courseTitle}</p>
        <h2 className="font-display text-lg leading-tight font-bold text-site-ink">{item.lessonTitle}</h2>
        <div className="mt-2 flex items-center gap-3">
          <ProgressBar done={done} total={total} label={t('progress', { done, total })} />
          <span className="num shrink-0 text-sm font-semibold text-site-text-2">{t('progress', { done, total })}</span>
        </div>
      </div>
      <Link href={practiceHref(item)} className={`${BTN_ORANGE} w-full sm:w-auto ${FOCUS}`}>
        {finished ? t('again') : done > 0 ? t('resume') : type === 'WRITING' && item.lessonKind !== 'EXAM' ? tCommon('WRITING.startLesson') : t('start')}
      </Link>
    </li>
  );
}
