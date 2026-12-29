'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useRef } from 'react';
import { NarratorBubble } from '@/features/activities/story/NarratorBubble';
import { BookIcon } from '@/features/activities/story/icons';
import { Confetti } from '../fx/Confetti';
import { sfx } from '../fx/sfx';
import { ChestOpenCard } from '../hub/ChestOpenCard';
import { ArrowRightIcon, MapIcon, Slashes } from '../hub/icons';
import { BTN_ORANGE, CARD, FOCUS } from '../hub/styles';
import { lessonHref } from '../map/lessonLink';
import type { MapLesson } from '../map/model';

/** Số liệu của buổi làm bài vừa xong (chỉ các lần nộp trong lần mở bài này, không phải cả lịch sử). */
export type SessionStats = {
  xp: number;
  graded: number;
  correct: number;
  streak: number | null;
  seconds: number | null;
  chests: { moduleId: string; energy: number }[];
};

/**
 * Màn "Hoàn thành bài học!" (V1-13): robot ăn mừng, XP vừa nhận, độ chính xác, thời gian, chuỗi ngày; về bản đồ hoặc sang bài
 * tiếp theo. Cây lớn dần của Figma chưa có trong api: không làm. Số liệu chỉ tính trong buổi này: em vào lại bài đã làm dở
 * thì câu đã làm trước đó không nằm trong "đúng X/Y".
 */
export function LessonComplete({
  courseId,
  lessonTitle,
  number,
  stats,
  next,
  reviewHref = null,
  practiceHref,
}: {
  courseId: string;
  lessonTitle: string;
  number: number | null;
  stats: SessionStats;
  next: MapLesson | null;
  /** Đường tới màn xem lại bài (P6 làm route `.../lessons/<id>/review`). Chưa có route thì không đưa: nút "Xem lại bài" ẩn. */
  reviewHref?: string | null;
  practiceHref?: string | null;
}) {
  const tPractice = useTranslations('student.practice');
  const t = useTranslations('student.learn.complete');
  const format = useFormatter();
  // Nhạc hoàn thành một lần khi màn hiện ra. Ref chặn lần chạy đôi của effect ở StrictMode (dev).
  const played = useRef(false);
  useEffect(() => {
    if (played.current) return;
    played.current = true;
    sfx.complete();
  }, []);
  const accuracy = stats.graded > 0 ? Math.round((stats.correct / stats.graded) * 100) : null;
  const time = stats.seconds === null ? null : `${Math.floor(stats.seconds / 60)}:${String(stats.seconds % 60).padStart(2, '0')}`;

  const tiles: { key: string; label: string; value: string; icon: string; tone: string }[] = [
    { key: 'xp', label: t('xp'), value: `+${format.number(stats.xp)}`, icon: '/site/icon-star.webp', tone: 'border-site-reward bg-site-reward-soft' },
  ];
  if (accuracy !== null) tiles.push({ key: 'acc', label: t('accuracy'), value: `${accuracy}%`, icon: '/site/icon-coin.webp', tone: 'border-site-cyan bg-site-cyan-soft' });
  if (time) tiles.push({ key: 'time', label: t('time'), value: time, icon: '/site/icon-vocab.webp', tone: 'border-positive bg-pill-positive-bg' });
  if (stats.streak !== null) tiles.push({ key: 'streak', label: t('streak'), value: t('days', { count: stats.streak }), icon: '/site/badge-streak.webp', tone: 'border-site-orange bg-site-orange-soft' });

  return (
    <section aria-labelledby="complete-title" className="relative mx-auto mt-10 max-w-[1000px]">
      <h2
        id="complete-title"
        className="absolute -top-6 left-1/2 z-10 flex -translate-x-1/2 items-center gap-2 rounded-2xl bg-site-green motion-safe:animate-[kid-pop_420ms_ease-out] px-6 py-2.5 font-display text-xl font-bold whitespace-nowrap text-white shadow-[0_4px_0_var(--site-edge-ink)] lg:text-2xl"
      >
        <Slashes className="text-site-cyan" />
        {t('title')}
      </h2>
      <Confetti count={28} spread={220} className="top-0 left-1/2 z-20" />
      <div className={`grid gap-6 px-5 pt-12 pb-7 lg:grid-cols-[minmax(0,320px)_minmax(0,1fr)] lg:px-12 lg:pt-14 lg:pb-10 ${CARD}`}>
        <img src="/site/mascot-celebrate.webp" alt="" width={318} height={360} className="mx-auto hidden w-full max-w-[300px] self-end lg:block" />
        <div className="min-w-0">
          <h3 className="font-display text-[26px] leading-tight font-bold text-site-ink lg:text-[32px]">
            {number !== null ? t('lesson', { n: number, title: lessonTitle }) : lessonTitle}
          </h3>
          <p className="mt-1 text-base text-site-text-2">
            {stats.graded > 0 ? t('sentence', { correct: stats.correct, total: stats.graded }) : t('sentenceNoGrade')}
          </p>
          {/* Lời robot kết chuyện (Nhóm 13). Máy rộng đã có robot lớn ở cột trái nên ẩn robot nhỏ. */}
          <div className="mt-4">
            <NarratorBubble id="lesson-complete-robot" narration={{ text: t('robot'), mood: 'PROUD' }} robotClassName="lg:hidden" />
          </div>
          <ul className="mt-5 grid grid-cols-1 gap-3 min-[420px]:grid-cols-2">
            {tiles.map((tile) => (
              <li key={tile.key} className={`flex items-center gap-3 rounded-2xl border-2 px-4 py-3 ${tile.tone}`}>
                <img src={tile.icon} alt="" width={48} height={48} className="size-12 shrink-0" />
                <div>
                  <p className="font-display text-[13px] font-semibold text-site-text-2">{tile.label}</p>
                  <p className="num font-display text-2xl font-bold text-site-ink">{tile.value}</p>
                </div>
              </li>
            ))}
          </ul>
          {stats.chests.map((chest) => (
            <ChestOpenCard key={chest.moduleId} moduleId={chest.moduleId} energy={chest.energy} />
          ))}
          <div className="mt-6 flex flex-col gap-3 sm:flex-row sm:flex-wrap">
            <Link
              href={practiceHref ?? `/courses/${courseId}`}
              className={`inline-flex h-14 items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-5 font-display text-lg font-bold text-site-ink shadow-[0_4px_0_var(--site-lift)] ${FOCUS}`}
            >
              <MapIcon size={20} />
              {practiceHref ? tPractice('title') : t('toMap')}
            </Link>
            {reviewHref ? (
              <Link
                href={reviewHref}
                className={`inline-flex h-14 items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-5 font-display text-lg font-bold text-site-ink shadow-[0_4px_0_var(--site-lift)] ${FOCUS}`}
              >
                <BookIcon size={20} />
                {t('review')}
              </Link>
            ) : null}
            {next ? (
              <Link href={lessonHref(courseId, next)} className={`${BTN_ORANGE} sm:flex-[2]`}>
                {t('next')}
                <ArrowRightIcon size={20} stroke={2.5} />
              </Link>
            ) : null}
          </div>
        </div>
      </div>
    </section>
  );
}
