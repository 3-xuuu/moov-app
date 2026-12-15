'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { stop } from '@/features/activities/readAloud/readAloud';
import { StoryScene } from '@/features/activities/story/StoryScene';
import { XIcon } from '../hub/icons';
import { FOCUS } from '../hub/styles';
import type { IntroFrame } from './frames';

/**
 * Truyện mở đầu khoá học (Nhóm 13): toàn màn, 3 đến 4 khung bằng `StoryScene` (robot dẫn chuyện, nút loa, "Tiếp" to). "Bỏ qua" ở góc và Esc đều đóng; xem hết cũng đóng, người gọi nhớ "đã xem".
 * Dùng `<dialog>` gốc (`showModal`): trình duyệt giữ tiêu điểm trong hộp, trả tiêu điểm về nút đã mở. Nền theo màu thế giới (`--map-bg` từ bản đồ), nội dung trên thẻ trắng.
 */
export function CourseIntro({ frames, onClose }: { frames: IntroFrame[]; onClose: () => void }) {
  const t = useTranslations('student.intro');
  const dialog = useRef<HTMLDialogElement>(null);
  const [pos, setPos] = useState(0);
  const frame = frames[Math.min(pos, frames.length - 1)];

  useEffect(() => {
    const node = dialog.current;
    if (node && !node.open) node.showModal();
    return () => {
      stop(); // đóng truyện (Bỏ qua, Esc, Tiếp ở khung cuối) thì giọng đọc dừng ngay
      node?.close();
    };
  }, []);

  if (!frame) return null;
  const last = pos >= frames.length - 1;
  return (
    <dialog
      ref={dialog}
      aria-label={t('label')}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      className="fixed inset-0 m-0 h-dvh max-h-none w-screen max-w-none overflow-y-auto bg-[var(--map-bg,var(--site-paper))] p-0 backdrop:bg-black/50"
    >
      <div className="mx-auto flex min-h-dvh w-full max-w-[920px] flex-col px-4 pt-[max(env(safe-area-inset-top),1rem)] pb-[max(env(safe-area-inset-bottom),1.5rem)]">
        <div className="flex justify-end">
          <button
            type="button"
            onClick={onClose}
            className={`inline-flex h-12 touch-manipulation items-center gap-2 rounded-2xl bg-white px-4 font-display text-base font-bold text-site-ink shadow-[0_3px_0_var(--map-edge,var(--site-lift))] ${FOCUS}`}
          >
            <XIcon size={20} />
            {t('skip')}
          </button>
        </div>
        <div className="my-auto py-6">
          <StoryScene
            sceneId={`intro-${pos}`}
            narration={{ text: frame.say, mood: frame.mood, speak: frame.speak, lang: frame.lang, audioUrl: frame.audioUrl, autoplay: frame.autoplay }}
            imageUrl={frame.imageUrl}
            index={pos}
            total={frames.length}
            onNext={() => (last ? onClose() : setPos(pos + 1))}
            onBack={() => setPos(Math.max(0, pos - 1))}
            last={last}
            nextLabel={last ? t('start') : undefined}
          />
        </div>
      </div>
    </dialog>
  );
}
