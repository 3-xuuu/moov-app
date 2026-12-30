'use client';

import { useTranslations } from 'next-intl';
import { useRef, useState, type ReactNode } from 'react';
import { StopIcon, Volume2Icon } from '@/features/student/ui/hub/icons';
import { FOCUS } from '@/features/student/ui/hub/styles';
import { pauseOthers } from './listening/AudioClip';

/** Đáp án nào cũng có hình (và không kèm nút loa): xếp cạnh nhau để em so hình với hình, không phải cuộn. Cần một khung cha `@container`. */
export const pictureGrid = (options: { imageUrl?: string; audioUrl?: string }[]) => options.length > 1 && options.every((option) => option.imageUrl && !option.audioUrl);
export const PICTURE_GRID = 'grid grid-cols-2 gap-3 @xl:grid-cols-3';

/** Ảnh đi kèm một đáp án, mục hay câu hỏi (`large`: ảnh em phải nhìn kỹ mới trả lời được). Chữ của nó luôn có bên cạnh nên ảnh để `alt` rỗng. */
export function ChoiceImage({ url, large = false }: { url: string | null | undefined; large?: boolean }) {
  if (!url) return null;
  // eslint-disable-next-line @next/next/no-img-element -- URL ký đổi mỗi giờ (AGENTS.md, mục Giao diện)
  return <img src={url} alt="" className={`mb-1 block h-auto w-auto max-w-full self-start rounded-[var(--radius-control)] ${large ? 'max-h-64' : 'max-h-28'}`} />;
}

/**
 * Nút loa của file giáo viên gắn kèm; không có file thì không có nút. Phát bằng thẻ `<audio>` (CSP `media-src`), KHÔNG tải bằng `fetch` như `SpeakButton`: URL ký của kho
 * media khác origin, `connect-src 'self'` chặn.
 */
export function ChoiceAudio({ url }: { url: string | null | undefined }) {
  return url ? <AudioToggle key={url} url={url} /> : null;
}

function AudioToggle({ url }: { url: string }) {
  const t = useTranslations('student.learn.readAloud');
  const audio = useRef<HTMLAudioElement>(null);
  const [playing, setPlaying] = useState(false);
  const [failed, setFailed] = useState(false);
  const toggle = () => {
    const element = audio.current;
    if (!element) return;
    if (playing) {
      element.pause();
      return;
    }
    setFailed(false);
    element.currentTime = 0;
    // `pause` chen ngang (bấm nút khác ngay) cũng làm `play()` bị từ chối: đó không phải lỗi.
    element.play().catch((error: unknown) => {
      if (!(error instanceof DOMException && error.name === 'AbortError')) setFailed(true);
    });
  };
  return (
    <span className="flex shrink-0 items-center gap-2">
      <audio
        ref={audio}
        preload="none"
        src={url}
        onPlay={(event) => {
          pauseOthers(event.currentTarget);
          setPlaying(true);
        }}
        onPause={() => setPlaying(false)}
        onEnded={() => setPlaying(false)}
        onError={() => setFailed(true)}
      />
      <button
        type="button"
        aria-label={t('speak')}
        aria-pressed={playing}
        onClick={toggle}
        className={`grid size-11 shrink-0 touch-manipulation place-items-center rounded-full bg-site-cyan-soft text-site-cyan-ink hover:bg-site-lift ${FOCUS}`}
      >
        {playing ? <StopIcon size={20} /> : <Volume2Icon size={20} />}
      </button>
      <span role="status" className="text-[13px] text-site-muted empty:hidden">
        {failed ? t('failed') : null}
      </span>
    </span>
  );
}

/** Đặt nút loa CẠNH ô chọn, không lồng trong nó: ô chọn là `label` hay `button`, bấm nghe không được thành bấm chọn. */
export function WithAudio({ url, children }: { url: string | undefined; children: ReactNode }) {
  if (!url) return <>{children}</>;
  return (
    <div className="flex items-center gap-2">
      <div className="min-w-0 flex-1">{children}</div>
      <ChoiceAudio url={url} />
    </div>
  );
}
