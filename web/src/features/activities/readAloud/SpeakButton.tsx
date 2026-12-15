'use client';

import { useTranslations } from 'next-intl';
import { Volume2Icon, StopIcon } from '@/features/student/ui/hub/icons';
import { FOCUS } from '@/features/student/ui/hub/styles';
import { speak, stop, usePlayingId, type Speakable } from './readAloud';

/**
 * Nút loa cạnh một khối chữ (K8): bấm để nghe, bấm lần nữa để dừng. Ô bấm 44px (em nhỏ); `large` là 48px cho bong bóng robot của bài dẫn chuyện. Tên nút CỐ ĐỊNH ("Nghe đọc") và trạng thái chỉ ở `aria-pressed`: nhãn đổi theo trạng thái cùng với
 * `aria-pressed` làm trình đọc màn hình nói hai lần ("Dừng đọc, đã nhấn"). Không có chuyển động nào ngoài đổi biểu tượng.
 */
export function SpeakButton({ item, large = false }: { item: Speakable; large?: boolean }) {
  const t = useTranslations('student.learn.readAloud');
  const playing = usePlayingId() === item.id;
  return (
    <button
      type="button"
      aria-label={t('speak')}
      aria-pressed={playing}
      onClick={() => (playing ? stop() : void speak(item))}
      className={`grid ${large ? 'size-12' : 'size-11'} shrink-0 touch-manipulation place-items-center rounded-full bg-site-cyan-soft text-site-cyan-ink hover:bg-site-lift ${FOCUS}`}
    >
      {playing ? <StopIcon size={large ? 24 : 20} /> : <Volume2Icon size={large ? 24 : 20} />}
    </button>
  );
}
