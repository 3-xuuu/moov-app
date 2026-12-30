'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { LockIcon } from '@/shared/ui/icons';
import { BTN_ORANGE } from '@/features/student/ui/hub/styles';
import { BlockView } from '../BlockView';
import { QuestionList } from '../passage/questions';
import type { PlayerProps } from '../player';
import { AudioClip } from './AudioClip';
import type { ListeningPlays } from './plays';
import { Script } from './Script';

type Props = PlayerProps<'LISTENING'> & {
  /** Nơi đếm lượt nghe (bài học: bộ nhớ; đề thi: máy chủ). Không có là xem trước: đếm trong player. */
  plays?: ListeningPlays;
  /** Bài chưa có âm thanh ở bài học: nút sang bài kế. */
  onSkip?: () => void;
};

/**
 * LISTENING: nghe đoạn âm thanh rồi trả lời các câu con (cùng câu con với PASSAGE). Dừng, tua, đổi tốc độ thoải mái ngay từ đầu, ở bài học (chủ dự án 27/12) và cả
 * đề thi (30/12); một lượt chỉ tính khi nghe hết. Sau khi nộp: nghe lại không giới hạn, xem lời băng (lời giải hiện ở dải phản hồi). Phát bằng thẻ `<audio>`,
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
          {activity.prompt ? (
            // Khung rộng: cột trái dính, nên hình không được cao tới mức đẩy nút nghe ra khỏi màn hình laptop.
            <div className="@[760px]:[&_img]:max-h-[36dvh] @[760px]:[&_img]:w-auto">
              <BlockView blocks={activity.prompt} />
            </div>
          ) : null}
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
            <WorkPlayer key={audioUrl} src={audioUrl} maxPlays={maxPlays} plays={plays} />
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

/** Lúc đang làm bài (bài học, đề thi, xem trước ở Studio): dừng, tua, đổi tốc độ thoải mái. Giới hạn lượt của giáo viên vẫn giữ, một lượt tính khi nghe tới hết. */
function WorkPlayer({ src, maxPlays, plays }: { src: string; maxPlays: number; plays?: ListeningPlays }) {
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
              // Đề thi: máy chủ có thể đã đếm nhiều hơn (tab khác), lấy số lớn hơn. Bài không giới hạn thì đề không cần đếm.
              if (limited || !plays?.exam) void plays?.finish().then((state) => state && setUsed((now) => Math.max(now, state.used)));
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

function SpeakerGlyph() {
  return (
    <svg width="44" height="44" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
      <path d="M11 5 6 9H2v6h4l5 4zM15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14" />
    </svg>
  );
}
