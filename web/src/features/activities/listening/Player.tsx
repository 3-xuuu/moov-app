'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { CheckIcon, LockIcon } from '@/shared/ui/icons';
import { BTN_ORANGE } from '@/features/student/ui/hub/styles';
import { BlockView } from '../BlockView';
import { QuestionList } from '../passage/questions';
import type { PlayerProps } from '../player';
import { AudioClip, clock, pauseOthers, PlayGlyph } from './AudioClip';
import type { ListeningPlays } from './plays';
import { Script } from './Script';

type Props = PlayerProps<'LISTENING'> & {
  /** Nơi đếm lượt nghe (bài học: bộ nhớ; đề thi: máy chủ). Không có là xem trước: đếm trong player. */
  plays?: ListeningPlays;
  /** Bài chưa có âm thanh ở bài học: nút sang bài kế. */
  onSkip?: () => void;
};

/**
 * LISTENING: nghe đoạn âm thanh rồi trả lời các câu con (cùng câu con với PASSAGE). Bài học thường: dừng, tua, nghe chậm thoải mái ngay từ đầu (chủ dự án 27/12), một lượt chỉ
 * tính khi nghe hết. Đề thi: không dừng, không tua (`ExamPlayer`). Sau khi nộp: nghe lại không giới hạn, xem lời băng (lời giải hiện ở dải phản hồi). Phát bằng thẻ `<audio>`,
 * không có giọng máy của trình duyệt.
 */
export function ListeningPlayer({ activity, feedback, onChange, initial, plays, onSkip }: Props) {
  const t = useTranslations('student.learn.listening');
  const done = feedback !== null;
  const { audioUrl, maxPlays, questions } = activity;
  const replayUrl = feedback?.audioUrl ?? audioUrl;
  const locked = !done && !audioUrl;

  // Khung hẹp: cột trái là `contents` nên thanh nghe ghim được suốt phần câu hỏi, lời băng xuống cuối. Khung rộng: đang làm thì cả cột trái dính (chữ không trôi lấp ló sau thanh nghe); nộp rồi thì cột có lời băng dài nên chỉ thanh nghe dính.
  return (
    <div className="@container">
      <div className="flex flex-col gap-4 @[760px]:grid @[760px]:grid-cols-[minmax(0,5fr)_minmax(0,6fr)] @[760px]:gap-x-7">
        <div className={`contents @[760px]:flex @[760px]:min-w-0 @[760px]:flex-col @[760px]:gap-3 ${done ? '' : LEFT_STICKY}`}>
          {activity.prompt ? <BlockView blocks={activity.prompt} /> : null}
          <p className="text-muted">{t('intro', { n: questions.length })}</p>
          {!done && plays?.exam && maxPlays > 0 ? <p className="text-muted">{t('examClock', { n: maxPlays })}</p> : null}
          {done ? (
            replayUrl ? (
              <>
                <div className={PINNED}>
                  <AudioClip key={replayUrl} large src={replayUrl} playLabel={t('replay')} pauseLabel={t('pause')} seekLabel={t('seek')} errorLabel={t('loadFailed')} />
                </div>
                <p className="text-sm text-muted">{t('free')}</p>
              </>
            ) : null
          ) : audioUrl ? (
            plays?.exam ? (
              <ExamPlayer key={audioUrl} src={audioUrl} maxPlays={maxPlays} plays={plays} />
            ) : (
              <PracticePlayer key={audioUrl} src={audioUrl} maxPlays={maxPlays} plays={plays} />
            )
          ) : (
            <div className={BOX}>
              <button type="button" disabled aria-label={t('noAudio')} className={`${BIG} bg-border text-muted`}>
                <SpeakerGlyph />
              </button>
              <p className="font-display text-xl font-extrabold">{t('noAudio')}</p>
              <p className="rounded-2xl bg-site-orange-soft px-4 py-3 text-left text-[15px] text-site-orange-ink">{t('noAudioText')}</p>
            </div>
          )}
          {done && feedback.script && feedback.script.length > 0 ? (
            <div className="order-last @[760px]:order-none">
              <Script title={t('script')} lines={feedback.script} />
            </div>
          ) : null}
        </div>
        <div className="flex min-w-0 flex-col gap-4">
          {locked ? (
            <div className="my-auto flex flex-col items-center gap-3 py-6 text-center">
              <span className="grid size-12 place-items-center rounded-full bg-raised [&>svg]:size-6">
                <LockIcon />
              </span>
              <p className="font-display text-lg font-bold">{t('lockedQuestions', { n: questions.length })}</p>
              {onSkip ? (
                <>
                  <p className="text-muted">{t('notCounted')}</p>
                  <button type="button" onClick={onSkip} className={`${BTN_ORANGE} w-full sm:w-auto sm:min-w-64`}>
                    {t('skip')}
                  </button>
                </>
              ) : null}
            </div>
          ) : (
            <QuestionList questions={questions} feedback={feedback} onChange={onChange} initial={initial} tfngLabel={(value) => t(`tfng.${value}`)} />
          )}
        </div>
      </div>
    </div>
  );
}

/** Thanh nghe đi theo khi em cuộn xuống câu hỏi: không phải cuộn ngược lên để dừng hay tua. `--lesson-header` là chiều cao thanh trên của màn bài học. */
const LEFT_STICKY = '@[760px]:sticky @[760px]:top-[calc(var(--lesson-header,0px)+0.5rem)] @[760px]:z-10 @[760px]:self-start';
const PINNED = 'sticky top-[calc(var(--lesson-header,0px)+0.5rem)] z-10 rounded-3xl border-2 border-border bg-raised p-3 shadow-[0_6px_16px_rgb(0_0_0/0.08)] sm:p-4';
const BOX = 'flex flex-col items-center gap-3 rounded-3xl border-2 border-border bg-raised p-5 text-center';
const BIG = 'grid size-28 shrink-0 place-items-center rounded-full sm:size-32';

/** Các lượt nghe của đề thi: đã nghe, đang nghe, còn. */
function Pips({ used, max, active }: { used: number; max: number; active: boolean }) {
  const t = useTranslations('student.learn.listening');
  return (
    <ul className="flex flex-wrap justify-center gap-2">
      {Array.from({ length: max }, (_, index) => {
        const heard = index < used;
        const current = index === used && active;
        return (
          <li
            key={index}
            className={`inline-flex min-h-9 items-center gap-1.5 rounded-xl border-2 px-3 text-[13px] font-semibold ${heard ? 'border-muted bg-raised' : current ? 'border-accent bg-accent-soft' : 'border-dashed border-control bg-surface'}`}
          >
            {heard ? <CheckIcon /> : null}
            {t(heard ? 'pipDone' : current ? 'pipNow' : 'pipLeft', { n: index + 1 })}
          </li>
        );
      })}
    </ul>
  );
}

/** Lúc đang làm bài học thường (và xem trước ở Studio): tua thoải mái. Giới hạn lượt của giáo viên vẫn giữ, một lượt tính khi nghe tới hết. */
function PracticePlayer({ src, maxPlays, plays }: { src: string; maxPlays: number; plays?: ListeningPlays }) {
  const t = useTranslations('student.learn.listening');
  const [used, setUsed] = useState(plays?.used ?? 0);
  const limited = maxPlays > 0;
  const exhausted = limited && used >= maxPlays;
  return (
    <>
      <div className={PINNED}>
        {exhausted ? (
          <p role="status" className="flex min-h-15 items-center justify-center gap-3 font-display text-lg font-bold text-muted">
            <LockIcon />
            {t('exhausted')}
          </p>
        ) : (
          <AudioClip
            large
            src={src}
            playLabel={used > 0 ? t('again') : t('play')}
            pauseLabel={t('pause')}
            seekLabel={t('seek')}
            errorLabel={t('loadFailed')}
            onHeard={() => {
              setUsed((now) => now + 1);
              void plays?.finish('');
            }}
          />
        )}
      </div>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
        <p role="status" className="font-display text-[17px] font-bold empty:hidden">
          {exhausted ? null : !limited ? t('unlimited') : used > 0 ? t('left', { n: maxPlays - used }) : t('allowed', { n: maxPlays })}
        </p>
        <p className="text-sm text-muted">{exhausted ? t('stillSubmit') : t(limited ? 'seekLimited' : 'seekFree')}</p>
      </div>
    </>
  );
}

/**
 * Lúc đang làm bài trong đề thi. Lượt đang mở giữ `playId` tới khi nghe hết; bị ngắt giữa chừng (mất mạng, phần này bị ẩn, máy dừng tiếng) thì "Nghe tiếp" từ đúng chỗ đó,
 * không tính lượt và không quay lại được đoạn đã nghe.
 */
function ExamPlayer({ src, maxPlays, plays }: { src: string; maxPlays: number; plays: ListeningPlays }) {
  const t = useTranslations('student.learn.listening');
  const box = useRef<HTMLDivElement>(null);
  const audio = useRef<HTMLAudioElement>(null);
  const [phase, setPhase] = useState<'idle' | 'playing' | 'paused' | 'error'>('idle');
  const [time, setTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [used, setUsed] = useState(plays.used);
  const playId = useRef<string | null>(null);
  // Chỗ xa nhất đã phát tới: phím media của máy không tua được qua đó.
  const reached = useRef(0);
  const limited = maxPlays > 0;
  const exhausted = limited && used >= maxPlays && phase !== 'playing';

  // Rời màn thì dừng.
  useEffect(() => {
    const node = audio.current;
    return () => node?.pause();
  }, []);

  const count = (state: { used: number } | null) => {
    if (state) setUsed((now) => Math.max(now, state.used));
  };

  function play() {
    const node = audio.current;
    if (!node) return;
    const fresh = playId.current === null;
    const id = (playId.current ??= crypto.randomUUID());
    if (fresh) reached.current = 0;
    pauseOthers(node);
    if (node.error) node.load();
    node.currentTime = reached.current;
    setPhase('playing');
    node.play().catch((error: unknown) => {
      if (!(error instanceof DOMException && error.name === 'AbortError')) setPhase('error');
    });
    if (fresh && limited) {
      void plays.start(id).then((state) => {
        count(state);
        // Máy chủ đã hết lượt (tải lại trang giữa một lượt): dừng.
        if (state && state.used >= state.max && state.max > 0 && playId.current === id) {
          playId.current = null;
          node.pause();
          setPhase('idle');
        }
      });
    }
  }

  function ended() {
    const id = playId.current;
    if (!id) return;
    playId.current = null;
    reached.current = 0;
    setTime(0);
    setPhase('idle');
    if (!limited) return;
    setUsed((now) => now + 1);
    void plays.finish(id).then(count);
  }

  const measure = () => {
    const value = audio.current?.duration ?? 0;
    setDuration(Number.isFinite(value) ? value : 0);
  };

  const playing = phase === 'playing';
  const label = playing ? t('playing') : exhausted ? t('exhausted') : phase === 'paused' ? t('resume') : phase === 'error' ? t('loadFailed') : used > 0 ? t('again') : t('press');

  return (
    <div ref={box} className={BOX}>
      <audio
        ref={audio}
        src={src}
        preload="metadata"
        onLoadedMetadata={measure}
        onDurationChange={measure}
        onTimeUpdate={() => {
          const node = audio.current;
          if (!node || node.seeking) return;
          reached.current = node.currentTime;
          setTime(node.currentTime);
          // Phần thi chứa bài này bị ẩn (sang phần khác): dừng.
          if (box.current && box.current.getClientRects().length === 0) node.pause();
        }}
        onSeeking={() => {
          const node = audio.current;
          if (node && playId.current && Math.abs(node.currentTime - reached.current) > 1) node.currentTime = reached.current;
        }}
        onPause={() => {
          if (audio.current && !audio.current.ended) setPhase((now) => (now === 'playing' ? 'paused' : now));
        }}
        onPlay={() => {
          if (playId.current) setPhase('playing');
        }}
        onEnded={ended}
        onError={() => setPhase((now) => (now === 'playing' || now === 'paused' ? 'error' : now))}
      />
      {playing ? (
        <div aria-hidden="true" className={`${BIG} bg-site-navy text-white shadow-[0_7px_0_var(--site-navy-deep)]`}>
          <span className="flex h-11 items-center gap-1.5">
            {[14, 28, 40, 22, 34].map((height, index) => (
              <i key={height} className="block w-1.5 rounded-full bg-current motion-safe:animate-pulse" style={{ height, animationDelay: `${index * 150}ms` }} />
            ))}
          </span>
        </div>
      ) : exhausted ? (
        <button type="button" disabled aria-label={t('exhausted')} className={`${BIG} bg-border text-muted [&>svg]:size-11`}>
          <LockIcon />
        </button>
      ) : (
        <button
          type="button"
          onClick={play}
          aria-label={phase === 'paused' ? t('resume') : used > 0 ? t('again') : t('play')}
          className={`${BIG} touch-manipulation bg-site-orange text-site-night shadow-[0_7px_0_var(--site-orange-edge)] transition-transform active:translate-y-1 focus-visible:outline-3 focus-visible:outline-offset-4 focus-visible:outline-site-navy motion-reduce:transition-none`}
        >
          <PlayGlyph size={52} />
        </button>
      )}
      <p role="status" className={`font-display text-xl font-extrabold ${phase === 'error' ? 'text-negative' : ''}`}>
        {label}
      </p>
      {playing || phase === 'paused' ? (
        <div aria-hidden="true" className="w-full">
          <div className="h-3 w-full overflow-hidden rounded-full bg-border">
            <span className="block h-full rounded-full bg-site-navy" style={{ width: `${duration > 0 ? Math.min(100, (time / duration) * 100) : 0}%` }} />
          </div>
          <p className="num mt-1.5 flex justify-between text-[13px] font-semibold text-muted">
            <span>{clock(time)}</span>
            <span>{clock(duration)}</span>
          </p>
        </div>
      ) : null}
      {!limited ? (
        <p className="font-display text-[17px]">{t('unlimited')}</p>
      ) : !playing && !exhausted ? (
        <p className="font-display text-[17px]">{used > 0 ? t('left', { n: maxPlays - used }) : t('allowed', { n: maxPlays })}</p>
      ) : null}
      {limited ? <Pips used={used} max={maxPlays} active={playing || phase === 'paused'} /> : null}
      <p className="text-sm text-muted">{playing || phase === 'paused' ? t('listenToEnd') : exhausted ? t('stillSubmit') : t('noSeek')}</p>
    </div>
  );
}

function SpeakerGlyph() {
  return (
    <svg width="44" height="44" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
      <path d="M11 5 6 9H2v6h4l5 4zM15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14" />
    </svg>
  );
}
