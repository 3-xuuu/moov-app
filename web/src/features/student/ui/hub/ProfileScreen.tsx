'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useStudentMe } from '../useStudentMe';
import { BADGES, useNickname } from './gamification';
import { PencilIcon } from './icons';
import { AvatarPicker } from './AvatarPicker';
import { NicknameForm } from './NicknameForm';
import { studentCourses, useStudentHome, useStudentProgress, type StudentProgress } from './queries';
import { CARD, FOCUS, H2 } from './styles';
import { StudentAvatar } from './StudentAvatar';
import { collectibleArt } from '../map/rooms/scenes';
import { useCollectibles } from '../map/rooms/collectibles';

/**
 * Hồ sơ của em (V2-03): biệt danh (đặt, đổi, rút khỏi bảng xếp hạng), số liệu, huy hiệu đã mở và chưa mở, thế giới đang học.
 * Khác Figma: không cấp độ (Lv), khung, trang phục (GĐ2); không tên thật hay lớp (hệ thống không có); "% trả lời đúng" thay bằng
 * chuỗi dài nhất (api chưa trả độ chính xác); huy hiệu chưa mở ghi luôn cách mở thay vì phải bấm vào.
 */
export function ProfileScreen() {
  const t = useTranslations('student.profile');
  const me = useStudentMe();
  const progress = useStudentProgress();
  const errorText = useErrorMessage();
  if (me.isPending) return null;
  if (!me.data) return <div className={`mx-auto max-w-md p-6 ${CARD}`}><p className="text-base text-site-text-2">{t('signedOut')}</p></div>;

  return (
    <div className="mx-auto flex w-full max-w-[1200px] flex-col gap-5">
      <h1 className={H2}>{t('title')}</h1>
      {progress.isError ? <Notice tone="error">{errorText(progress.error)}</Notice> : null}
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,380px)_minmax(0,1fr)] lg:items-start">
        <IdentityCard contact={me.data.student?.contact ?? ''} progress={progress.data} />
        <div className={`flex flex-col gap-6 p-5 lg:p-6 ${CARD}`}>
          {progress.data ? <Stats progress={progress.data} /> : <p className="text-site-muted">…</p>}
          {progress.data ? <Badges progress={progress.data} /> : null}
          <CollectibleAlbum />
          <Worlds />
        </div>
      </div>
    </div>
  );
}

function IdentityCard({ contact, progress }: { contact: string; progress: StudentProgress | undefined }) {
  const t = useTranslations('student.profile');
  const errorText = useErrorMessage();
  const { clear } = useNickname();
  const [editing, setEditing] = useState(false);
  const [confirmLeave, setConfirmLeave] = useState(false);
  const nickname = progress?.nickname ?? null;

  return (
    <section aria-labelledby="identity-title" className={`flex flex-col items-center gap-3 p-6 text-center ${CARD}`}>
      <StudentAvatar size={112} />
      <h2 id="identity-title" className="font-display text-2xl font-bold text-site-ink">
        {nickname ?? t('noNickname')}
      </h2>
      <p className="num text-sm text-site-muted">{contact}</p>
      {progress ? (
        <div className="mt-2 w-full rounded-2xl bg-site-paper-2 p-4 text-left">
          <AvatarPicker current={progress.avatar} />
        </div>
      ) : null}
      {progress ? (
        editing || !nickname ? (
          <div className="mt-2 w-full rounded-2xl bg-site-paper-2 p-4 text-left">
            {!nickname ? <p className="mb-3 text-[15px] text-site-text-2">{t('nicknameWhy')}</p> : null}
            <NicknameForm current={nickname} onDone={() => setEditing(false)} />
            {editing ? (
              <button type="button" onClick={() => setEditing(false)} className={`mt-2 min-h-11 font-display text-[15px] font-bold text-site-navy underline ${FOCUS}`}>
                {t('cancel')}
              </button>
            ) : null}
          </div>
        ) : (
          <div className="mt-1 flex w-full flex-col items-center gap-2">
            <button
              type="button"
              onClick={() => setEditing(true)}
              className={`inline-flex h-11 items-center gap-2 rounded-xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink ${FOCUS}`}
            >
              <PencilIcon size={16} />
              {t('editNickname')}
            </button>
            {confirmLeave ? (
              // Hỏi lại như khi xoá thiết bị: biệt danh là duy nhất trong trung tâm, rút ra là bạn khác lấy được tên này.
              <div role="alertdialog" aria-labelledby="leave-title" className="w-full rounded-2xl bg-site-red-soft p-4 text-left">
                <p id="leave-title" className="font-display text-base font-bold text-site-ink">
                  {t('leaveTitle')}
                </p>
                <p className="mt-1 text-[15px] text-site-text-2">{t('leaveText')}</p>
                <div className="mt-3 flex gap-2">
                  <button
                    type="button"
                    autoFocus
                    onClick={() => setConfirmLeave(false)}
                    className={`h-11 flex-1 rounded-xl border-2 border-site-lift bg-white font-display text-[15px] font-bold text-site-ink ${FOCUS}`}
                  >
                    {t('leaveCancel')}
                  </button>
                  <button
                    type="button"
                    disabled={clear.isPending}
                    onClick={() => clear.mutate(undefined, { onSuccess: () => setConfirmLeave(false) })}
                    className={`h-11 flex-1 rounded-xl bg-site-red-ink font-display text-[15px] font-bold text-white disabled:opacity-60 ${FOCUS}`}
                  >
                    {t('leaveConfirm')}
                  </button>
                </div>
              </div>
            ) : (
              <button type="button" onClick={() => setConfirmLeave(true)} className={`min-h-11 text-sm font-semibold text-site-muted underline ${FOCUS}`}>
                {t('leaveBoard')}
              </button>
            )}
            {clear.isError ? <Notice tone="error">{errorText(clear.error)}</Notice> : null}
          </div>
        )
      ) : null}
    </section>
  );
}

function Stats({ progress }: { progress: StudentProgress }) {
  const t = useTranslations('student.profile');
  const format = useFormatter();
  const items = [
    { key: 'streak', image: '/site/badge-streak.webp', value: progress.streak ?? 0 },
    { key: 'streakBest', image: '/site/icon-energy.webp', value: progress.streakBest ?? 0 },
    { key: 'xp', image: '/site/icon-star.webp', value: progress.xp ?? 0 },
    { key: 'done', image: '/site/badge-book.webp', value: progress.activitiesCompleted ?? 0 },
  ] as const;
  return (
    <ul className="grid grid-cols-2 gap-3 lg:grid-cols-4">
      {items.map((item) => (
        <li key={item.key} className="flex flex-wrap items-center gap-2.5 rounded-[calc(18px*var(--tenant-radius-scale,1))] border-2 border-site-lift bg-site-paper-2 p-3 lg:gap-3 lg:p-3.5">
          <img src={item.image} alt="" width={44} height={44} className="size-9 shrink-0 object-contain lg:size-11" />
          {/* Nhãn dài (es) không vừa cạnh hình ở điện thoại thì xuống dưới hình thay vì tràn khỏi ô. */}
          <p className="min-w-min flex-1 basis-0">
            <span className="num block font-display text-2xl leading-none font-bold text-site-ink">{format.number(item.value)}</span>
            <span className="text-[13px] font-semibold text-site-muted">{t(`stat.${item.key}`)}</span>
          </p>
        </li>
      ))}
    </ul>
  );
}

function Badges({ progress }: { progress: StudentProgress }) {
  const t = useTranslations('student.profile');
  const tb = useTranslations('student.badges');
  // Huy hiệu theo khoá (COURSE_*) mở được một lần cho mỗi khoá: đếm số lần để hiện "×2".
  const earned = new Map<string, number>();
  for (const badge of progress.badges ?? []) {
    if (badge.badge) earned.set(badge.badge, (earned.get(badge.badge) ?? 0) + 1);
  }
  const opened = BADGES.filter((badge) => earned.has(badge.id)).length;
  return (
    <section aria-labelledby="badges-title">
      <h2 id="badges-title" className="mb-3 font-display text-lg font-bold text-site-ink">
        {t('badges', { opened, total: BADGES.length })}
      </h2>
      <ul className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        {BADGES.map((badge) => {
          const count = earned.get(badge.id) ?? 0;
          return (
            <li
              key={badge.id}
              className={`flex min-h-[140px] flex-col items-center justify-center gap-1.5 rounded-[calc(18px*var(--tenant-radius-scale,1))] border-2 border-site-lift p-2.5 text-center ${count > 0 ? 'bg-site-paper-2' : 'bg-site-paper'}`}
            >
              <img src={badge.image} alt="" width={64} height={64} className={`size-16 object-contain ${count > 0 ? '' : 'opacity-30 grayscale'}`} />
              <span className={`font-display text-[13px] leading-tight font-bold ${count > 0 ? 'text-site-ink' : 'text-site-muted'}`}>
                {tb(`${badge.id}.name`)}
                {count > 1 ? <span className="num"> ×{count}</span> : null}
              </span>
              <span className="text-xs leading-snug text-site-muted">{count > 0 ? t('badgeOpened') : tb(`${badge.id}.how`)}</span>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

function Worlds() {
  const t = useTranslations('student.profile');
  const home = useStudentHome();
  const courses = studentCourses(home.data);
  if (courses.length === 0) return null;
  return (
    <section aria-labelledby="worlds-title">
      <h2 id="worlds-title" className="mb-3 font-display text-lg font-bold text-site-ink">
        {t('worlds')}
      </h2>
      <ul className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        {courses.map((course) => {
          const done = course.lessonsDone ?? 0;
          const total = course.lessonsTotal ?? 0;
          return (
            <li key={course.courseId}>
              <Link
                href={`/courses/${course.courseId}`}
                className={`flex items-center gap-3 rounded-[calc(18px*var(--tenant-radius-scale,1))] border-2 border-site-lift bg-site-paper-2 px-3.5 py-2.5 hover:border-site-cyan ${FOCUS}`}
              >
                <img src={planetImage(worldOfCourse(course.courseId, course.world))} alt="" width={64} height={64} className="size-14 shrink-0 object-contain" />
                <span className="flex min-w-0 flex-1 flex-col gap-1">
                  <span className="line-clamp-2 font-display text-[15px] leading-snug font-bold text-site-ink">{course.title}</span>
                  <span className="num text-[13px] text-site-muted">{t('lessons', { done, total })}</span>
                  <ProgressBar done={done} total={total} label={t('courseProgress', { course: course.title ?? '' })} trackClass="h-2.5 bg-site-lift" fillClass="bg-site-green" />
                </span>
              </Link>
            </li>
          );
        })}
      </ul>
    </section>
  );
}


/** Album đồ sưu tầm (C7): mỗi thế giới có món em đã tìm thấy trong các phòng của bản đồ. Không thưởng gì, chỉ sưu tầm. Thế giới chưa tìm món nào thì không hiện. */
function CollectibleAlbum() {
  const t = useTranslations('student.collectibles');
  const tWorld = useTranslations('student.worlds');
  const albums = useCollectibles();
  const withItems = (albums.data ?? []).filter((album) => (album.found ?? []).length > 0);
  return (
    <section aria-labelledby="album-title">
      <h2 id="album-title" className="font-display text-lg font-bold text-site-ink">
        {t('title')}
      </h2>
      <p className="mt-1 text-sm text-site-text-2">{t('hint')}</p>
      {albums.isSuccess && withItems.length === 0 ? <p className="mt-3 text-sm text-site-muted">{t('empty')}</p> : null}
      <ul className="mt-3 flex flex-col gap-4">
        {withItems.map((album) => (
          <li key={album.world}>
            <p className="font-display text-sm font-bold text-site-text-2">
              {tWorld(album.world ?? '')} · <span className="num">{t('count', { found: (album.found ?? []).length, total: album.total ?? 0 })}</span>
            </p>
            <ul className="mt-2 flex flex-wrap gap-2">
              {(album.found ?? []).map((found) => (
                <li key={found.item} className="flex w-20 flex-col items-center gap-1 text-center">
                  <img src={collectibleArt(found.item ?? '')} alt="" width={48} height={48} loading="lazy" className="size-12 rounded-2xl bg-site-paper-2 object-contain p-1.5" />
                  <span className="text-xs leading-tight font-semibold text-site-text-2">{t.has(`items.${found.item}`) ? t(`items.${found.item}`) : found.item}</span>
                </li>
              ))}
            </ul>
          </li>
        ))}
      </ul>
    </section>
  );
}
