'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { FOCUS } from '@/features/student/ui/hub/styles';
import { PlayIcon } from '@/features/student/ui/hub/icons';
import { clockText } from './Clock';
import { PauseIcon } from './icons';

// Một lúc chỉ một bản ghi phát: bấm bản khác thì bản đang phát dừng.
let playing: HTMLAudioElement | null = null;

/** Phát lần lượt các bản ghi trong bộ nhớ (`blob:`): một câu nói, hay các câu đọc to của một bài. */
function usePlayback(urls: string[]) {
  const audio = useRef<HTMLAudioElement | null>(null);
  const [on, setOn] = useState(false);
  const [time, setTime] = useState(0);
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
    playing = element;
    element.onpause = () => setOn(false);
    element.onplay = () => setOn(true);
    element.ontimeupdate = () => setTime(element.currentTime);
    element.onended = () => {
      setTime(0);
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
    playing?.pause();
    if (element) {
      playing = element;
      void element.play().catch(() => setOn(false));
    } else play(0);
  }
  return { on, time, toggle };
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

/** Vạch trang trí của thanh phát (khung 03, 08): không phải sóng âm thật, phần đã phát tô đậm. */
const BARS = Array.from({ length: 56 }, (_, i) => 30 + ((i * 37) % 23) * 3);

export function ReplayBar({ url, seconds }: { url: string; seconds: number }) {
  const t = useTranslations('student.speakingRoom');
  const { on, time, toggle } = usePlayback([url]);
  return (
    <div className="flex items-center gap-3 rounded-[20px] bg-site-paper-2 px-4 py-3.5 lg:gap-4">
      <button type="button" aria-label={on ? t('pause') : t('playBack')} onClick={toggle} className={`grid size-14 shrink-0 touch-manipulation place-items-center rounded-full bg-site-navy text-white ${FOCUS}`}>
        {on ? <PauseIcon size={24} /> : <PlayIcon size={24} />}
      </button>
      <span className="num font-display text-[15px] font-bold text-site-ink">{clockText(time)}</span>
      <span aria-hidden="true" className="flex h-11 w-0 min-w-0 flex-1 items-center gap-px overflow-hidden lg:gap-[3px]">
        {BARS.map((height, index) => (
          <span key={index} className={`w-1 flex-1 rounded-full ${index / BARS.length < time / Math.max(1, seconds) ? 'bg-site-navy' : 'bg-site-line-2'}`} style={{ height: `${height}%` }} />
        ))}
      </span>
      <span className="num font-display text-[15px] font-bold text-site-ink">{clockText(seconds)}</span>
    </div>
  );
}
