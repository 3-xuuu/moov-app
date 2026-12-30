'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useEffect, useRef, useState, type CSSProperties } from 'react';
import { pausePageAudio } from '../pageAudio';
import { stop as stopReadAloud } from '../readAloud/readAloud';

/** `75` thành `1:15`. */
export function clock(seconds: number): string {
  const whole = Number.isFinite(seconds) ? Math.max(0, Math.round(seconds)) : 0;
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, '0')}`;
}

/** Chỉ một thứ phát một lúc: dừng giọng đọc và mọi âm thanh khác trên trang trước khi phát. Chiều ngược lại nằm trong `readAloud.speak`. */
export function pauseOthers(self: HTMLAudioElement) {
  stopReadAloud();
  pausePageAudio(self);
}

/** Một lần bấm lùi, tới, hay một lần bấm mũi tên trên thanh tua (giây). */
const SKIP = 5;
const SLOW = 0.75;
/** Các tốc độ ở trình phát lớn. Trình phát nhỏ (một câu, một từ) chỉ có nút nghe chậm. */
const SPEEDS = [0.5, SLOW, 1, 1.25, 1.5];
const ROUND = 'grid shrink-0 touch-manipulation place-items-center rounded-full focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';

type Props = {
  src: string;
  playLabel: string;
  pauseLabel: string;
  seekLabel: string;
  errorLabel: string;
  /** Cỡ của màn bài nghe: nút phát to, thanh tua một hàng riêng. */
  large?: boolean;
  /** Độ dài đã biết trước: bản ghi vừa thu bằng trình duyệt không ghi độ dài trong file. */
  seconds?: number;
  /** Phát tới hết và em đã nghe thật ít nhất nửa đoạn (kéo thẳng tới cuối thì không gọi). */
  onHeard?: () => void;
};

/**
 * Nghe tự do: phát hay dừng, lùi và tới 5 giây, kéo thanh tua, đổi tốc độ. Thanh tua là `input range` thật nên bàn phím và trình đọc màn hình dùng được; đang kéo thì chỉ đổi số giờ,
 * thả tay mới nhảy tiếng (nhảy theo từng nhịp kéo làm tiếng giật). Đổi `src` thì dựng lại bằng `key` ở nơi gọi.
 */
export function AudioClip({ src, playLabel, pauseLabel, seekLabel, errorLabel, large = false, seconds = 0, onHeard }: Props) {
  const t = useTranslations('student.audio');
  const format = useFormatter();
  const audio = useRef<HTMLAudioElement>(null);
  const range = useRef<HTMLInputElement>(null);
  const [playing, setPlaying] = useState(false);
  const [waiting, setWaiting] = useState(false);
  const [time, setTime] = useState(0);
  const [measured, setMeasured] = useState(0);
  const [failed, setFailed] = useState(false);
  const [rate, setRate] = useState(1);
  const slow = rate === SLOW;
  // Chỗ tay đang kéo tới, null khi không kéo.
  const [drag, setDrag] = useState<number | null>(null);
  const dragging = useRef<number | null>(null);
  // Những giây của đoạn em đã nghe thật trong lượt này: nghe đi nghe lại một chỗ chỉ tính một lần, bước nhảy không tính.
  const heard = useRef({ parts: new Set<number>(), last: 0 });
  const duration = measured || seconds;
  const shown = Math.min(drag ?? time, duration);

  // Rời màn thì dừng.
  useEffect(() => {
    const node = audio.current;
    return () => node?.pause();
  }, []);

  const seek = (value: number) => {
    const node = audio.current;
    if (!node) return;
    const next = Math.min(duration, Math.max(0, value));
    node.currentTime = next;
    heard.current.last = next;
    setTime(next);
  };
  const skip = (delta: number) => seek((audio.current?.currentTime ?? 0) + delta);
  const release = () => {
    if (dragging.current === null) return;
    seek(dragging.current);
    dragging.current = null;
    setDrag(null);
  };
  // Sự kiện `change` của trình duyệt (thả tay, hay bàn phím); `onChange` của React là `input`, chạy theo từng nhịp kéo.
  const latest = useRef(release);
  useEffect(() => {
    latest.current = release;
  });
  useEffect(() => {
    const node = range.current;
    const commit = () => latest.current();
    node?.addEventListener('change', commit);
    return () => node?.removeEventListener('change', commit);
  }, []);

  const toggle = () => {
    const node = audio.current;
    if (!node) return;
    if (!node.paused && !node.error) {
      node.pause();
      return;
    }
    pauseOthers(node);
    if (node.error) node.load();
    node.playbackRate = rate;
    setFailed(false);
    node.play().catch((error: unknown) => {
      if (!(error instanceof DOMException && error.name === 'AbortError')) fail();
    });
  };
  // Tải hỏng giữa chừng thì trình duyệt KHÔNG báo `pause`: tự dừng để nút về lại hình phát và lần bấm sau thử lại ngay.
  const fail = () => {
    audio.current?.pause();
    setPlaying(false);
    setWaiting(false);
    setFailed(true);
  };
  const measure = () => {
    const value = audio.current?.duration ?? 0;
    setMeasured(Number.isFinite(value) ? value : 0);
  };
  const listen = () => {
    const now = audio.current?.currentTime ?? 0;
    const step = now - heard.current.last;
    if (step > 0 && step < SKIP / 2) heard.current.parts.add(Math.floor(heard.current.last));
    heard.current.last = now;
    setTime(now);
  };
  const ended = () => {
    listen();
    const enough = heard.current.parts.size >= Math.max(1, Math.floor((duration || heard.current.last) / 2));
    heard.current = { parts: new Set(), last: 0 };
    if (audio.current) audio.current.currentTime = 0;
    setTime(0);
    if (enough) onHeard?.();
  };

  // Đoạn ngắn (một câu, một từ) thì nhảy 5 giây không có nghĩa.
  const skippable = duration === 0 || duration > SKIP * 2;
  const changeRate = (next: number) => {
    if (audio.current) audio.current.playbackRate = next;
    setRate(next);
  };
  const speed = large ? (
    <select
      value={rate}
      aria-label={t('speed')}
      onChange={(event) => changeRate(Number(event.target.value))}
      className="ml-auto h-11 shrink-0 touch-manipulation rounded-xl border-2 border-control bg-surface px-2 font-display text-base font-bold text-site-navy focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
    >
      {SPEEDS.map((value) => (
        <option key={value} value={value}>
          {`${format.number(value)}x`}
        </option>
      ))}
    </select>
  ) : (
    <button
      type="button"
      aria-pressed={slow}
      aria-label={t('slow')}
      onClick={() => changeRate(slow ? 1 : SLOW)}
      className={`h-11 shrink-0 touch-manipulation rounded-xl border-2 px-3 font-display text-[15px] font-bold focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${slow ? 'border-site-navy bg-site-navy text-white' : 'border-control bg-surface text-site-navy'}`}
    >
      {t('slowShort')}
    </button>
  );
  const track = (
    <div className={`num flex items-center gap-2.5 text-sm font-semibold text-muted ${large ? 'w-full' : 'min-w-44 flex-1'}`}>
      <span aria-hidden="true">{clock(shown)}</span>
      <input
        ref={range}
        type="range"
        min={0}
        max={duration}
        step={0.1}
        value={shown}
        disabled={duration === 0}
        aria-label={seekLabel}
        aria-valuetext={`${clock(shown)} / ${clock(duration)}`}
        onChange={(event) => {
          dragging.current = Number(event.target.value);
          setDrag(dragging.current);
        }}
        onPointerUp={release}
        onPointerCancel={release}
        onBlur={release}
        onKeyDown={(event) => {
          const delta = { ArrowLeft: -SKIP, ArrowDown: -SKIP, ArrowRight: SKIP, ArrowUp: SKIP }[event.key];
          if (delta === undefined) return;
          event.preventDefault();
          skip(delta);
        }}
        style={{ '--played': duration > 0 ? shown / duration : 0 } as CSSProperties}
        className="audio-seek min-w-0 flex-1"
      />
      <span aria-hidden="true">{clock(duration)}</span>
    </div>
  );

  return (
    <div className="flex w-full flex-wrap items-center gap-x-3 gap-y-1">
      <audio
        ref={audio}
        src={src}
        preload="metadata"
        onPlay={() => setPlaying(true)}
        onPlaying={() => setWaiting(false)}
        onWaiting={() => setWaiting(true)}
        onPause={() => {
          setPlaying(false);
          setWaiting(false);
        }}
        onTimeUpdate={listen}
        onEnded={ended}
        onLoadedMetadata={measure}
        onDurationChange={measure}
        onError={fail}
      />
      <div className={`flex items-center ${large ? 'gap-3' : 'gap-2'}`}>
        {skippable ? <SkipButton back large={large} disabled={duration === 0} onSkip={() => skip(-SKIP)} /> : null}
        <button
          type="button"
          onClick={toggle}
          aria-label={playing ? pauseLabel : playLabel}
          aria-busy={waiting || undefined}
          className={`${ROUND} bg-site-orange text-site-night shadow-[0_4px_0_var(--site-orange-edge)] ${large ? 'size-15' : 'size-11'}`}
        >
          {waiting ? (
            <span aria-hidden="true" className={`rounded-full border-4 border-current border-r-transparent motion-safe:animate-spin ${large ? 'size-7' : 'size-5'}`} />
          ) : playing ? (
            <PauseGlyph size={large ? 28 : 18} />
          ) : (
            <PlayGlyph size={large ? 28 : 18} />
          )}
        </button>
        {skippable ? <SkipButton large={large} disabled={duration === 0} onSkip={() => skip(SKIP)} /> : null}
      </div>
      {large ? speed : null}
      {track}
      {large ? null : speed}
      {failed ? (
        <p role="alert" className="w-full text-sm text-negative">
          {errorLabel}
        </p>
      ) : null}
    </div>
  );
}

function SkipButton({ back = false, large, disabled, onSkip }: { back?: boolean; large: boolean; disabled: boolean; onSkip: () => void }) {
  const t = useTranslations('student.audio');
  return (
    <button
      type="button"
      onClick={onSkip}
      disabled={disabled}
      aria-label={t(back ? 'back' : 'forward', { n: SKIP })}
      className={`${ROUND} border-2 border-control bg-surface text-site-navy disabled:opacity-50 ${large ? 'size-12' : 'size-11'}`}
    >
      <SkipGlyph back={back} size={large ? 32 : 26} />
    </button>
  );
}

/** Mũi tên vòng ôm số 5: lùi hay tới 5 giây. */
function SkipGlyph({ back, size }: { back: boolean; size: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
      <g transform={back ? undefined : 'matrix(-1 0 0 1 32 0)'}>
        <path d="M9.5 8.5A11 11 0 1 1 5 17" />
        <path d="M10.5 3v6h6" />
      </g>
      <text x="16" y="21.5" textAnchor="middle" fontSize="12" fontWeight="800" fill="currentColor" stroke="none">
        {SKIP}
      </text>
    </svg>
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

/** Âm thanh trong đề bài và trên thẻ từ: cùng một trình phát ở mọi máy, thay thanh phát riêng của từng trình duyệt. */
export function BlockAudio({ src, label }: { src: string; label?: string }) {
  const t = useTranslations('student.audio');
  return (
    <div role="group" aria-label={label ?? t('block')} className="rounded-2xl border-2 border-border bg-raised px-3 py-2">
      <AudioClip key={src} src={src} playLabel={t('play')} pauseLabel={t('pause')} seekLabel={t('seek')} errorLabel={t('failed')} />
    </div>
  );
}
