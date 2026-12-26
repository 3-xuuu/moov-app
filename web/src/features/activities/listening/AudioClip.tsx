'use client';

import { useEffect, useRef, useState } from 'react';

/** `75` thành `1:15`. */
export function clock(seconds: number): string {
  const whole = Number.isFinite(seconds) ? Math.max(0, Math.round(seconds)) : 0;
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, '0')}`;
}

/** Chỉ một thứ phát một lúc: dừng mọi thẻ audio khác trên trang trước khi phát. */
export function pauseOthers(self: HTMLAudioElement) {
  document.querySelectorAll('audio').forEach((audio) => {
    if (audio !== self) audio.pause();
  });
}

/**
 * Nghe tự do (sau khi nộp và ở Studio): nút phát hay dừng, thanh tua và giờ. Thanh tua là `input range` thật nên bàn phím và trình đọc màn hình dùng được.
 * Đổi `src` thì dựng lại bằng `key` ở nơi gọi.
 */
export function AudioClip({ src, playLabel, pauseLabel, seekLabel, errorLabel, large = false }: { src: string; playLabel: string; pauseLabel: string; seekLabel: string; errorLabel: string; large?: boolean }) {
  const audio = useRef<HTMLAudioElement>(null);
  const [playing, setPlaying] = useState(false);
  const [time, setTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [failed, setFailed] = useState(false);

  // Rời màn thì dừng.
  useEffect(() => {
    const node = audio.current;
    return () => node?.pause();
  }, []);

  const toggle = () => {
    const node = audio.current;
    if (!node) return;
    if (!node.paused) {
      node.pause();
      return;
    }
    pauseOthers(node);
    if (node.error) node.load();
    setFailed(false);
    node.play().catch((error: unknown) => {
      if (!(error instanceof DOMException && error.name === 'AbortError')) setFailed(true);
    });
  };
  const measure = () => {
    const value = audio.current?.duration ?? 0;
    setDuration(Number.isFinite(value) ? value : 0);
  };

  return (
    <div className="flex w-full items-center gap-3">
      <audio
        ref={audio}
        src={src}
        preload="metadata"
        onPlay={() => setPlaying(true)}
        onPause={() => setPlaying(false)}
        onTimeUpdate={() => setTime(audio.current?.currentTime ?? 0)}
        onLoadedMetadata={measure}
        onDurationChange={measure}
        onError={() => setFailed(true)}
      />
      <button
        type="button"
        onClick={toggle}
        aria-label={playing ? pauseLabel : playLabel}
        className={`grid shrink-0 touch-manipulation place-items-center rounded-full bg-site-orange text-site-night shadow-[0_4px_0_var(--site-orange-edge)] focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${large ? 'size-15' : 'size-11'}`}
      >
        {playing ? <PauseGlyph size={large ? 26 : 18} /> : <PlayGlyph size={large ? 26 : 18} />}
      </button>
      <div className="min-w-0 flex-1">
        <input
          type="range"
          min={0}
          max={duration}
          step={0.1}
          value={Math.min(time, duration)}
          disabled={duration === 0}
          aria-label={seekLabel}
          aria-valuetext={`${clock(time)} / ${clock(duration)}`}
          onChange={(event) => {
            const value = Number(event.target.value);
            if (audio.current) audio.current.currentTime = value;
            setTime(value);
          }}
          className="h-11 w-full accent-[var(--accent)]"
        />
        <p aria-hidden="true" className="num -mt-2 flex justify-between text-[13px] font-semibold text-muted">
          <span>{clock(time)}</span>
          <span>{clock(duration)}</span>
        </p>
        {failed ? (
          <p role="alert" className="text-sm text-negative">
            {errorLabel}
          </p>
        ) : null}
      </div>
    </div>
  );
}

export function PlayGlyph({ size }: { size: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false">
      <path d="M7 4.5v15l13-7.5z" />
    </svg>
  );
}

export function PauseGlyph({ size }: { size: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false">
      <path d="M6 4h4v16H6zM14 4h4v16h-4z" />
    </svg>
  );
}
