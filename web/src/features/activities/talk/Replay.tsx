'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { FOCUS } from '@/features/student/ui/hub/styles';
import { PlayIcon } from '@/features/student/ui/hub/icons';
import { AudioClip, pauseOthers } from '../listening/AudioClip';
import { PauseIcon } from './icons';

/** Phát lần lượt các bản ghi trong bộ nhớ (`blob:`): một câu nói, hay các câu đọc to của một bài. */
function usePlayback(urls: string[]) {
  const audio = useRef<HTMLAudioElement | null>(null);
  const [on, setOn] = useState(false);
  const key = urls.join(' ');
  useEffect(
    () => () => {
      audio.current?.pause();
      audio.current = null;
    },
    [key],
  );

  function play(index: number) {
    const element = new Audio(urls[index]);
    audio.current = element;
    pauseOthers(element);
    element.onpause = () => setOn(false);
    element.onplay = () => setOn(true);
    element.onended = () => {
      if (index + 1 < urls.length) play(index + 1);
      else {
        audio.current = null;
        setOn(false);
      }
    };
    void element.play().catch(() => setOn(false));
  }

  function toggle() {
    const element = audio.current;
    if (on) {
      element?.pause();
      return;
    }
    if (element) {
      pauseOthers(element);
      void element.play().catch(() => setOn(false));
    } else play(0);
  }
  return { on, toggle };
}

/** Nút "Nghe lại" (khung 10, 12). */
export function ReplayButton({ urls, label, className = '' }: { urls: string[]; label: ReactNode; className?: string }) {
  const t = useTranslations('student.speakingRoom');
  const { on, toggle } = usePlayback(urls);
  return (
    <button
      type="button"
      aria-pressed={on}
      onClick={toggle}
      className={`inline-flex min-h-11 touch-manipulation items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink ${FOCUS} ${className}`}
    >
      {on ? <PauseIcon size={18} /> : <PlayIcon size={18} />}
      {on ? t('pause') : label}
    </button>
  );
}

/** Nghe lại bản ghi vừa thu, tua được tới đúng chỗ muốn sửa. File trình duyệt vừa thu không ghi độ dài nên phải đưa `seconds`. */
export function ReplayBar({ url, seconds }: { url: string; seconds: number }) {
  const t = useTranslations('student.speakingRoom');
  const tAudio = useTranslations('student.audio');
  return (
    <div className="rounded-[20px] bg-site-paper-2 px-4 py-2.5">
      <AudioClip key={url} src={url} seconds={seconds} playLabel={t('playBack')} pauseLabel={t('pause')} seekLabel={tAudio('seek')} errorLabel={tAudio('failed')} />
    </div>
  );
}
