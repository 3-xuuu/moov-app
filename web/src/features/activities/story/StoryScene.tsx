'use client';

/* eslint-disable @next/next/no-img-element -- URL ký đổi mỗi giờ, image optimizer không có lợi (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import type { ReactNode } from 'react';
import { BTN_ORANGE, FOCUS } from '@/features/student/ui/hub/styles';
import { ArrowLeftIcon, ArrowRightIcon, CheckIcon } from './icons';
import { NarratorBubble, type Narration } from './NarratorBubble';

/**
 * Một màn của bài dẫn chuyện: MỘT ý một màn. Từ trên xuống: chấm tiến độ, minh hoạ (nếu có), robot và bong bóng, các khối đi kèm (chữ, ảnh, video của người soạn), rồi hàng nút. "Tiếp" cao 56px,
 * có icon lẫn chữ để em chưa đọc thạo vẫn theo được; "Quay lại" cùng cỡ (có từ màn thứ hai). Khối nội dung nằm trên nền trắng, không đặt chữ lên ảnh. Vùng `aria-live` giữ nguyên giữa các màn:
 * đổi màn thì trình đọc màn hình đọc lời mới, còn tiêu điểm vẫn ở nút "Tiếp" (bàn phím bấm Enter liên tục được).
 */
export function StoryScene({
  sceneId,
  narration,
  imageUrl,
  children,
  index,
  total,
  onNext,
  onBack,
  nextLabel,
  last = false,
  finished = false,
  icon,
}: {
  /** Khoá riêng của màn (đổi thì chạy lại hiệu ứng vào màn và chữ hiện dần). */
  sceneId: string;
  narration: Narration | null;
  imageUrl?: string | null;
  /** Phần nội dung dưới bong bóng (khối của người soạn đã dựng bằng `BlockView`, hay thẻ của một bước); tự lo khung nền trắng. */
  children?: ReactNode;
  /** Thứ tự màn, từ 0, và tổng số màn. */
  index: number;
  total: number;
  onNext: () => void;
  onBack?: () => void;
  /** Chữ nút chính; mặc định "Tiếp" (màn cuối "Xong"). */
  nextLabel?: string;
  last?: boolean;
  /** Màn cuối đã nộp xong: ẩn nút chính. */
  finished?: boolean;
  /** Icon nút chính: "check" (xong) hay "arrow" (sang màn kế). Mặc định theo `last`. */
  icon?: 'check' | 'arrow';
}) {
  const t = useTranslations('student.story');
  return (
    <section aria-label={t('scene')} className="mx-auto flex w-full max-w-[860px] flex-col gap-5">
      <Dots index={index} total={total} label={t('progress', { n: index + 1, total })} />
      <div aria-live="polite" aria-atomic="true">
        <div key={sceneId} className="story-in flex flex-col gap-5">
          {imageUrl ? (
            <div className="grid place-items-center rounded-3xl border-2 border-site-lift bg-white p-3">
              <img src={imageUrl} alt="" width={800} height={450} className="max-h-[34dvh] w-auto max-w-full rounded-2xl object-contain sm:max-h-[40dvh]" />
            </div>
          ) : null}
          {narration ? <NarratorBubble id={sceneId} narration={narration} /> : null}
          {children}
        </div>
      </div>
      <div className="flex items-center gap-3">
        {onBack && index > 0 ? (
          <button
            type="button"
            onClick={onBack}
            className={`inline-flex h-14 shrink-0 touch-manipulation items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-4 font-display text-lg font-bold text-site-ink shadow-[0_4px_0_var(--site-lift)] active:translate-y-0.5 sm:px-6 ${FOCUS}`}
          >
            <ArrowLeftIcon size={22} />
            {t('back')}
          </button>
        ) : null}
        {last && finished ? null : (
          <button type="button" onClick={onNext} className={`${BTN_ORANGE} min-w-0 flex-1 sm:flex-none sm:min-w-52 sm:ml-auto`}>
            {nextLabel ?? (last ? t('done') : t('next'))}
            {(icon ?? (last ? 'check' : 'arrow')) === 'check' ? <CheckIcon size={22} /> : <ArrowRightIcon size={22} />}
          </button>
        )}
      </div>
    </section>
  );
}

/** Chấm tiến độ: một thanh nhỏ cho mỗi màn (bài dài vẫn vừa 320px), màn đã qua và màn hiện tại tô màu thế giới. */
function Dots({ index, total, label }: { index: number; total: number; label: string }) {
  return (
    <div role="progressbar" aria-label={label} aria-valuemin={1} aria-valuemax={total} aria-valuenow={index + 1} className="flex items-center gap-1.5">
      {Array.from({ length: total }, (_, i) => (
        <span key={i} aria-hidden="true" className={`h-2.5 max-w-12 flex-1 rounded-full ${i <= index ? 'bg-[var(--map-main,var(--site-cyan-ink))]' : 'bg-site-lift'}`} />
      ))}
    </div>
  );
}
