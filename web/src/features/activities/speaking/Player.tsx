'use client';

import { GemUsed, TurnLine, useAiTurn, type Turn } from '@/features/student/ui/ai/aiTurn';
import { GemCost } from '@/features/student/ui/ai/GemCost';
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { ApiError, isApiError } from '@/shared/api/http';
import { useAiPronunciation, useAiStatus, useSpeakingReads, type AiPronunciation } from '@/features/student/ui/ai/ai';
import { NoCredit } from '@/features/student/ui/ai/HintPanel';
import { CheckIcon, MicIcon, StopIcon, Volume2Icon } from '@/features/student/ui/hub/icons';
import { BTN_NAVY, BTN_ORANGE, CARD, FOCUS } from '@/features/student/ui/hub/styles';
import { BlockView } from '../BlockView';
import { pauseOthers } from '../listening/AudioClip';
import { pausePageAudio } from '../pageAudio';
import type { PlayerProps } from '../player';
import { useMicLevels, Wave } from '../talk/levels';
import { ReplayButton } from '../talk/Replay';
import { useSpeakingSession } from '../talk/session';
import { fetchAudio, speak, stop, stopIf, usePlayingId } from '../readAloud/readAloud';
import { isLongReading } from './reading';
import { recordLimitMs, useRecorder, type Recording } from './recorder';
import { bandOf, isMissed, wordBand, type Band } from './score';

/** Phiên âm IPA luôn nằm giữa hai dấu gạch chéo, dù engine AI đã kèm sẵn hay chưa. */
const slashed = (ipa: string | undefined) => (ipa ?? '').replace(/^\/?/, '/').replace(/\/?$/, '/');

type Sentence = { id: string; text: string; audioUrl: string | null; voiceUrl?: string };

/** Một câu trong phòng nói (đề nói, khung 04, 11): danh sách câu ở một bên, nút ghi âm dùng chung và chi tiết điểm của câu đang xem. Cách chấm, tính lượt và giọng mẫu y như bài đọc to thường. */
type RoomSlot = {
  label: string;
  /** Câu nút ghi âm đang trỏ tới. */
  target: boolean;
  /** Câu đang xem chi tiết điểm. */
  detail: boolean;
  /** Câu vừa đọc xong. */
  fresh: boolean;
  select: () => void;
  dock: HTMLElement | null;
  panel: HTMLElement | null;
};

/** "Đọc lại": nút viền, để câu chưa đọc nổi hơn (mockup 90). */
const BTN_PLAIN = `inline-flex touch-manipulation justify-center border-2 border-site-lift bg-white font-display font-bold text-site-ink ${FOCUS}`;

/** Lỗi do chính bản ghi hay câu đọc: gửi lại bản ghi cũ cũng vô ích, em phải ghi lại (hay câu không chấm được). Lỗi khác thì bản ghi còn tốt, cho gửi lại. */
const RECORD_AGAIN = new Set(['SPEECH_OFF_SCRIPT', 'SPEECH_NOT_HEARD', 'SPEECH_UNREADABLE', 'SPEECH_RECORD_AGAIN', 'SPEECH_NOT_SUPPORTED', 'AUDIO_INVALID', 'AUDIO_TOO_LONG', 'AUDIO_TOO_LARGE', 'AI_CREDIT_INSUFFICIENT']);

/** Api đã kết luận lượt này hỏng. Mất mạng (`status` 0), cổng web báo lỗi thay api (`HTTP_5xx`) hay lượt còn đang chấm thì chưa biết. */
const settled = (error: unknown) => error instanceof ApiError && error.status !== 0 && !error.code.startsWith('HTTP_5') && error.code !== 'AI_REQUEST_PENDING';

/** Đoạn dài đọc yếu có thể cả trăm từ chưa tốt: chỉ bày các từ thấp điểm nhất, giữ thứ tự trong đoạn. */
const WEAKEST_SHOWN = 12;
function weakest<T extends { score?: number }>(words: T[]): T[] {
  if (words.length <= WEAKEST_SHOWN) return words;
  const chosen = new Set([...words].sort((a, b) => (a.score ?? 0) - (b.score ?? 0)).slice(0, WEAKEST_SHOWN));
  return words.filter((word) => chosen.has(word));
}

const BAND_TEXT: Record<Band, string> = { good: 'text-pill-positive-ink', fair: 'text-site-orange-ink', poor: 'text-pill-negative-ink underline decoration-4 underline-offset-8' };
const BAND_INK: Record<Band, string> = { good: 'text-pill-positive-ink', fair: 'text-site-orange-ink', poor: 'text-pill-negative-ink' };
const BAND_CHIP: Record<Band, string> = { good: 'border-positive bg-pill-positive-bg text-pill-positive-ink', fair: 'border-site-orange bg-site-orange-soft text-site-orange-ink', poor: 'border-negative bg-pill-negative-bg text-pill-negative-ink' };

/**
 * SPEAKING (V2-07, V1-16, V1-17): danh sách câu em đọc thành tiếng. Mỗi lần đọc là một lượt chấm của Moov AI (lần đầu của mỗi câu miễn phí, đọc lại theo `useAiTurn`); api giữ điểm tốt
 * nhất của từng câu và nộp bài đọc điểm đã lưu (nộp `{}`), nên player không bao giờ gửi điểm. Hiện điểm MỌI từ và mọi âm, kể cả khi đọc tốt (xanh, cam,
 * đỏ; âm chưa tốt có thêm chữ, không chỉ có màu) và mẹo đọc cho từ yếu. AI tắt, phụ huynh không cho dùng hay hết credit thì em vẫn nghe mẫu và đọc luyện,
 * chỉ không có điểm. Giọng mẫu: file của giáo viên, không có thì giọng AI trung tâm đã tạo (`voiceUrl`), chưa có thì ẩn nút nghe. Không có
 * `speaking` (xem trước ở Studio) thì chỉ nghe mẫu, giọng chọn y như trên. Trong đề nói (`useSpeakingSession`) cùng phần lõi này bày theo phòng nói và giữ bản ghi ở máy để nghe lại.
 */
export function SpeakingPlayer({ activity, feedback, onChange, speaking, onUnread }: PlayerProps<'SPEAKING'>) {
  const t = useTranslations('student.learn.speaking');
  const status = useAiStatus();
  const session = useSpeakingSession();
  const tRoom = useTranslations('student.speakingRoom');
  const activityId = speaking?.activityId ?? '';
  const own = session?.room.questions.find((question) => question.activityId === activityId);
  const no = own?.no;
  // Quay lại một câu đã đọc trong phòng nói: điểm của lượt này còn trong bộ nhớ.
  const [scores, setScores] = useState<Record<string, AiPronunciation>>(() => Object.fromEntries(Object.entries(session?.reads[activityId] ?? {}).map(([id, read]) => [id, read.result])));
  const [active, setActive] = useState<string | null>(null);
  const [picked, setPicked] = useState<string | null>(() => (session?.focus && session.focus.index === own?.index ? session.focus.sentenceId : null));
  const [last, setLast] = useState<string | null>(null);
  const [dock, setDock] = useState<HTMLDivElement | null>(null);
  const [panel, setPanel] = useState<HTMLDivElement | null>(null);
  const live = !!speaking && !!status.data?.pronunciationEnabled && !!status.data.parentAllowed;
  // Trong đề thi đọc lại cũng không tốn gì (api tính giá 0): không ghi giá, không đếm lượt, không hỏi Kim cương.
  const cost = speaking?.examAttemptId ? 0 : (status.data?.pronunciationCost ?? 0);
  const maxSeconds = status.data?.audioMaxSeconds ?? 0;
  // Đoạn dài (trên 200 ký tự hay 60 từ) được ghi lâu hơn câu ngắn.
  const secondsFor = (text: string) => (isLongReading(text) ? (status.data?.audioLongMaxSeconds ?? maxSeconds) : maxSeconds);
  const longest = Math.max(0, ...activity.sentences.map((sentence) => secondsFor(sentence.text)));
  const hasLong = activity.sentences.some((sentence) => isLongReading(sentence.text));
  const turn = useAiTurn();
  const rereadView = turn.view({ what: 'reread', cost });
  // Công tắc lượt miễn phí bật thì không chặn thu: lần đầu luôn miễn phí, đọc lại mà hết Kim cương đã có hộp hỏi.
  const noCredit = live && !rereadView.on && (status.data?.balance ?? 0) < cost;
  const reads = useSpeakingReads(speaking, live);
  const readIds = new Set([...(reads.data?.itemIds ?? []), ...Object.keys(scores)]);
  const unread = (id: string) => (rereadView.on ? !readIds.has(id) : !scores[id]);
  const ids = activity.sentences.map((sentence) => sentence.id);
  // Chưa biết em đã đọc câu nào (đang tải, lỗi, mất mạng) thì không nói gì: đừng báo 0 điểm cho câu đã có điểm trên máy chủ.
  const left = live && reads.data ? ids.filter((id) => !readIds.has(id)).length : 0;
  const report = useRef(onUnread);
  useEffect(() => {
    report.current = onUnread;
  });
  useEffect(() => report.current?.(left), [left]);
  const detail = picked && scores[picked] ? picked : (last ?? ids.find((id) => scores[id]) ?? null);
  // Đang thu hay đang chấm thì nút ghi âm giữ đúng câu đó; không thì theo câu em chọn, hay câu chưa đọc kế tiếp.
  const target = active ?? (picked && !scores[picked] ? picked : (ids.find(unread) ?? detail ?? ids[0]));
  const notices = (
    <>
      <BlockView blocks={activity.prompt} />
      {!speaking ? null : !live && status.data ? <p className="rounded-xl bg-site-paper-2 p-3 text-[15px] text-site-text-2">{t('off')}</p> : null}
      {!live || cost <= 0 ? null : rereadView.on ? <TurnLine view={rereadView} freeDaily={turn.freeDaily} unit="today" /> : <p className="text-sm text-site-muted">{t('cost', { cost })}</p>}
      {noCredit ? <NoCredit /> : null}
    </>
  );
  const cards = activity.sentences.map((sentence, index) => (
    <SentenceCard
      key={sentence.id}
      number={index + 1}
      sentence={sentence}
      result={scores[sentence.id] ?? null}
      // Chưa biết câu nào đã có điểm thì chưa mời thu: không để em tưởng miễn phí rồi bị hỏi giá sau khi đọc xong.
      canRecord={live && !noCredit && !feedback && maxSeconds > 0 && !reads.isLoading}
      limitMs={recordLimitMs(secondsFor(sentence.text))}
      busy={active !== null && active !== sentence.id}
      onActive={setActive}
      speaking={speaking}
      cost={cost}
      turn={turn}
      first={rereadView.on && unread(sentence.id)}
      kept={session?.reads[activityId]?.[sentence.id]?.take.url ?? null}
      onScored={(result, taken) => {
        setScores((old) => ({ ...old, [sentence.id]: result }));
        setLast(sentence.id);
        setPicked(null);
        session?.saveRead(activityId, sentence.id, result, taken.blob, Math.max(1, Math.round(taken.durationMs / 1000)));
        onChange({});
      }}
      room={no === undefined ? undefined : { label: `${no}.${index + 1}`, target: target === sentence.id, detail: detail === sentence.id, fresh: last === sentence.id, select: () => setPicked(sentence.id), dock, panel }}
    />
  ));
  if (no === undefined) {
    return (
      <div className="flex flex-col gap-4">
        {notices}
        <ol className="flex flex-col gap-4">{cards}</ol>
        {turn.dialog}
      </div>
    );
  }
  const side = live || detail !== null;
  return (
    <div className={`flex flex-col gap-3 pb-24 lg:items-stretch lg:gap-6 lg:pb-0 ${side ? 'lg:grid lg:grid-cols-[minmax(0,1fr)_minmax(0,0.8fr)]' : ''}`}>
      <section className={`flex min-w-0 flex-col gap-3 p-4 lg:p-6 ${CARD}`}>
        <h3 className="font-display text-xl font-bold text-site-ink">{tRoom(hasLong ? 'aloudTitleLong' : 'aloudTitle', { n: no, count: ids.length })}</h3>
        {notices}
        <ol className="flex flex-col gap-3">{cards}</ol>
        <div className="lg:sticky lg:bottom-[var(--action-bar,0px)] lg:mt-auto lg:flex lg:flex-wrap lg:items-center lg:justify-between lg:gap-3 lg:bg-white lg:py-2">
          {live && maxSeconds > 0 ? <p className="text-sm text-site-text-2">{tRoom('aloudHint', { seconds: Math.round(recordLimitMs(longest) / 1000) })}</p> : null}
          <div ref={setDock} className="fixed inset-x-0 bottom-[var(--action-bar,0px)] z-10 px-4 py-3 empty:hidden lg:static lg:ml-auto lg:p-0" />
        </div>
      </section>
      {side ? (
        <section className={`min-w-0 p-4 lg:p-6 ${CARD}`}>
          <div ref={setPanel} />
          {detail === null ? <p className="text-[15px] text-site-text-2">{tRoom('noDetail')}</p> : null}
        </section>
      ) : null}
      {turn.dialog}
    </div>
  );
}

function SentenceCard({
  number,
  sentence,
  result,
  canRecord,
  limitMs,
  busy,
  onActive,
  speaking,
  cost,
  turn,
  first,
  kept: savedTake,
  onScored,
  room,
}: {
  number: number;
  sentence: Sentence;
  result: AiPronunciation | null;
  canRecord: boolean;
  limitMs: number;
  busy: boolean;
  onActive: (id: string | null) => void;
  speaking: PlayerProps<'SPEAKING'>['speaking'];
  cost: number;
  turn: ReturnType<typeof useAiTurn>;
  /** Câu chưa có điểm và công tắc lượt miễn phí đang bật: lần đọc này không tốn gì. */
  first: boolean;
  /** Bản đọc phòng nói còn giữ (em quay lại câu cũ). */
  kept: string | null;
  onScored: (result: AiPronunciation, taken: Recording) => void;
  room?: RoomSlot;
}) {
  const t = useTranslations('student.learn.speaking');
  const tRoom = useTranslations('student.speakingRoom');
  const tAudio = useTranslations('student.audio');
  const recorder = useRecorder();
  const score = useAiPronunciation(speaking ?? { courseId: '', activityId: '' });
  const sample = useRef<HTMLAudioElement | null>(null);
  const sampleId = `speaking:${speaking?.activityId ?? ''}:${sentence.id}`;
  const voicePlaying = usePlayingId() === sampleId;
  const [teacherPlaying, setTeacherPlaying] = useState(false);
  const samplePlaying = voicePlaying || teacherPlaying;
  const [silent, setSilent] = useState(false);
  // Rời bài thì câu mẫu đang đọc (hay đang tải) dừng theo.
  useEffect(
    () => () => {
      stopIf(sampleId);
      sample.current?.pause();
    },
    [sampleId],
  );
  const recording = recorder.status === 'recording';
  const levels = useMicLevels(recorder.stream, 40);
  // Bản ghi vừa đọc, để em nghe lại và so với giọng mẫu. Chỉ trong bộ nhớ: đọc lại hay rời bài là bỏ.
  const [mine, setMine] = useState<string | null>(null);
  useEffect(() => () => void (mine && URL.revokeObjectURL(mine)), [mine]);
  // Từ lúc bấm tới khi micro mở (có thể chờ người dùng cho phép): chặn bấm đúp mở hai lần thu và nhả khoá của câu khác.
  const [opening, setOpening] = useState(false);
  // Phòng nói: chấm xong thì nút ghi âm chuyển sang câu khác, nên đưa focus sang phần điểm vừa hiện.
  const focusScore = useRef(false);
  const scoreHeading = useCallback((node: HTMLHeadingElement | null) => {
    if (!node || !focusScore.current) return;
    focusScore.current = false;
    node.focus();
  }, []);

  function listen() {
    if (sample.current) sample.current.pause();
    setSilent(false);
    if (voicePlaying) {
      stop();
    } else if (sentence.audioUrl) {
      // File của giáo viên là URL ký ở kho file: phát thẳng, bộ phát chung tải bằng fetch nên bị CSP chặn.
      if (teacherPlaying) return;
      const audio = new Audio(sentence.audioUrl);
      sample.current = audio;
      audio.onplay = () => setTeacherPlaying(true);
      audio.onpause = () => setTeacherPlaying(false);
      pauseOthers(audio);
      void audio.play().catch((error: unknown) => {
        setTeacherPlaying(false);
        // Em bấm dừng (hay bấm đọc) trước khi tải xong: không phải lỗi.
        if (!(error instanceof DOMException && error.name === 'AbortError')) setSilent(true);
      });
    } else {
      // `audio` chứ không phải `audioUrl`: nhánh này mồi thẻ phát ngay trong cú bấm, iPhone mới cho phát sau khi tải xong.
      const { voiceUrl } = sentence;
      const audio = voiceUrl ? { key: voiceUrl, load: () => fetchAudio(voiceUrl) } : undefined;
      void speak({ id: sampleId, audio, onSilent: () => setSilent(true) });
    }
  }

  const long = isLongReading(sentence.text);
  // Đoạn dài có tới 150 từ: mặc định chỉ bày từ cần luyện, em bấm mới bày hết.
  const [showAll, setShowAll] = useState(false);
  // Bản ghi vừa gửi mà chưa có điểm (máy chấm bận, mất mạng): giữ trong bộ nhớ để em gửi lại, khỏi đọc lại cả đoạn.
  const [kept, setKept] = useState<{ taken: Recording; requestId: string } | null>(null);
  const spec = { what: 'reread', cost, first } as const;
  const view = turn.view(spec);
  const wasPaid = turn.paid(score.variables?.acceptedCost, cost);

  /** Gửi bản ghi đi chấm. Api đòi trả Kim cương thì `useAiTurn` hỏi rồi gọi lại: cùng bản ghi, cùng mã, em không phải đọc lại. */
  function grade(taken: Recording, gate: Turn, requestId: string = crypto.randomUUID()) {
    setKept({ taken, requestId });
    setMine(URL.createObjectURL(taken.blob));
    void turn
      .send(spec, gate, (acceptedCost) =>
        score.mutateAsync(
          { itemId: sentence.id, recording: taken, requestId, acceptedCost },
          {
            onSuccess: (scored) => {
              focusScore.current = true;
              setKept(null);
              setShowAll(false);
              onScored(scored, taken);
            },
          },
        ),
      )
      .finally(() => onActive(null));
  }

  async function resend() {
    if (opening || !kept) return;
    setOpening(true);
    onActive(sentence.id);
    const gate = await turn.confirm(spec);
    setOpening(false);
    if (!gate) {
      onActive(null);
      return;
    }
    // Mã cũ của lượt đã hỏng chỉ cho lại đúng lỗi đó: cần mã mới. Chưa biết kết quả thì giữ mã cũ, lượt đã chấm xong ở máy chủ không bị tính hai lần.
    grade(kept.taken, gate, settled(score.error) ? undefined : kept.requestId);
  }

  async function record() {
    if (opening) return;
    // Đang phát gì (câu mẫu, bản nghe lại của câu khác) thì dừng trước khi thu: micro không được thu tiếng loa rồi chấm như giọng của em.
    pausePageAudio();
    stop();
    setOpening(true);
    onActive(sentence.id);
    score.reset();
    setKept(null);
    setMine(null);
    // Hỏi dùng Kim cương TRƯỚC khi bật micro, không hỏi sau khi em đã đọc xong.
    const gate = await turn.confirm(spec);
    if (!gate) {
      setOpening(false);
      onActive(null);
      return;
    }
    const started = await recorder.start((taken) => {
      if (!taken) {
        onActive(null);
        return;
      }
      grade(taken, gate);
    }, limitMs);
    // Không thu được (từ chối micro, trình duyệt không hỗ trợ): nhả khoá để câu khác vẫn đọc được.
    setOpening(false);
    if (!started) onActive(null);
  }

  const words = result?.words ?? [];
  const weak = words.filter((word) => wordBand(word) !== 'good');
  // Điểm phụ giúp em hiểu vì sao đọc đúng hết các âm mà tổng chưa cao (thường do đọc chưa trôi). Máy chấm không trả thì ẩn.
  const parts = (['accuracy', 'fluency', 'completeness'] as const).flatMap((part) => (typeof result?.[part] === 'number' ? [[part, result[part]] as const] : []));
  const creditLow = !view.on && score.isError && isApiError(score.error, 'AI_CREDIT_INSUFFICIENT');
  const failure = score.isError && !creditLow ? turn.failure(score.error, wasPaid) : null;
  const canResend = canRecord && kept !== null && !(score.error instanceof ApiError && RECORD_AGAIN.has(score.error.code));
  // Hết credit giữa chừng: `useAiPronunciation` làm mới số dư nên phần "hết AI Credit" ở đầu bài hiện (một bảng cho cả bài, không lặp ở từng câu).
  const colored =
    words.length > 0
      ? words.map((word, index) => (
          <span key={`${word.text}-${index}`}>
            {isMissed(word) ? <s className="text-site-muted decoration-4">{word.text}</s> : <span className={BAND_TEXT[wordBand(word)]}>{word.text}</span>}
            {index < words.length - 1 ? ' ' : ''}
          </span>
        ))
      : sentence.text;
  // Chỉ có nút khi có file thật (giáo viên thu, tải lên, hay giọng AI trung tâm đã tạo): không đọc thay bằng giọng của máy.
  const listenButton = sentence.audioUrl || sentence.voiceUrl ? (
    <button type="button" onClick={listen} aria-label={t('listen', { n: number })} aria-pressed={samplePlaying} className={`grid size-11 shrink-0 touch-manipulation place-items-center rounded-xl border-2 border-site-lift bg-white text-site-ink ${FOCUS}`}>
      {samplePlaying ? <StopIcon /> : <Volume2Icon />}
    </button>
  ) : null;
  // Công tắc bật: câu đã có điểm (kể cả từ lần mở trước) là "Đọc lại", câu chưa có là "Đọc câu này". Tắt thì nhãn như cũ.
  const again = view.on ? !first : !!result;
  const recordLabel = room ? tRoom(again ? 'rereadSentence' : 'readSentence', { label: room.label }) : again ? t('again') : view.on ? t('recordFirst') : t('record');
  const recordButton = (className: string) =>
    recording ? (
      <button type="button" onClick={recorder.stop} className={className}>
        <StopIcon />
        {t('stop', { seconds: Math.ceil(recorder.elapsed / 1000), max: Math.round(limitMs / 1000) })}
      </button>
    ) : (
      <button type="button" disabled={busy || opening || score.isPending} onClick={() => void record()} className={`${className} disabled:opacity-60`}>
        <MicIcon />
        {score.isPending ? t(long ? 'scoringLong' : 'scoring') : view.price === null ? recordLabel : <GemCost label={recordLabel} cost={view.price} />}
      </button>
    );
  const firstChip = first && cost > 0 ? <span className="shrink-0 rounded-lg bg-site-cyan-soft px-2.5 py-1 font-display text-[13px] font-bold text-site-navy">{t('firstFree')}</span> : null;
  const announce = (
    <p role="status" className="sr-only">
      {recording ? t('recording') : score.isPending ? t(long ? 'scoringLong' : 'scoring') : ''}
    </p>
  );
  // Nghe lại giọng mình ngay cạnh giọng mẫu, kể cả khi chưa chấm được.
  const own = mine ?? savedTake;
  const ownButton = own && !recording ? <ReplayButton urls={[own]} label={tAudio('mine')} /> : null;
  const wave = recording ? <Wave levels={levels} count={40} className="h-10" /> : null;
  const silentNote = silent ? <p role="alert" className="text-sm text-site-red-ink">{t('noVoice')}</p> : null;
  const errors = (
    <>
      {recorder.status === 'denied' ? <p role="alert" className="text-sm text-site-red-ink">{t('denied')}</p> : null}
      {recorder.status === 'unsupported' ? <p role="alert" className="text-sm text-site-red-ink">{t('unsupported')}</p> : null}
      {failure ? (
        <p role="alert" className="text-sm text-site-red-ink">
          {failure}
        </p>
      ) : null}
      {failure && canResend ? (
        <button type="button" disabled={busy || opening || recording} onClick={() => void resend()} className={`${BTN_PLAIN} h-12 items-center self-start rounded-xl px-5 text-[15px] disabled:opacity-60`}>
          {t('resend')}
        </button>
      ) : null}
    </>
  );
  const listed = long && !showAll ? weakest(weak) : words;
  const scoreCard = result ? (
    <div className="flex flex-col gap-3 rounded-xl bg-site-paper-2 p-3">
      <p className="num flex flex-wrap items-baseline gap-x-3 font-display text-lg font-bold text-site-ink">
        <span className={BAND_INK[bandOf(result.score ?? 0)]}>{t('score', { score: result.score ?? 0 })}</span>
        <span className="text-sm font-semibold text-site-text-2">{t('best', { best: result.best ?? 0 })}</span>
      </p>
      {parts.length > 0 ? (
        <ul className="num flex flex-wrap gap-x-4 gap-y-1 text-sm font-semibold">
          {parts.map(([part, value]) => (
            <li key={part} className={BAND_INK[bandOf(value)]}>{t(`parts.${part}`, { score: value })}</li>
          ))}
        </ul>
      ) : null}
      {words.length > 0 && weak.length === 0 ? <p className="text-[15px] text-pill-positive-ink">{t('allGood')}</p> : null}
      {words.length > 0 ? (
        <>
          <p className="text-sm text-site-text-2">{t('scale')}</p>
          {long ? (
            <div className="flex flex-wrap items-center justify-between gap-2">
              <p className="num text-[15px] font-semibold text-site-ink">{showAll ? t('allWords') : weak.length > listed.length ? t('weakTop', { shown: listed.length, count: weak.length }) : t('weakCount', { count: weak.length })}</p>
              <button type="button" aria-expanded={showAll} onClick={() => setShowAll((shown) => !shown)} className={`num ${BTN_PLAIN} min-h-11 items-center rounded-xl px-4 text-sm`}>
                {showAll ? t('showWeak') : t('showAll', { count: words.length })}
              </button>
            </div>
          ) : null}
          <ul className="flex flex-wrap gap-2 empty:hidden" aria-label={long && !showAll ? t('weakWords') : t('allWords')}>
            {listed.map((word, index) => (
              <li key={`${word.text}-${index}`} className={`flex flex-wrap items-baseline gap-x-2 rounded-xl border-2 px-3 py-1.5 text-sm font-semibold ${BAND_CHIP[wordBand(word)]}`}>
                <span>
                  <span lang="en">{word.text}</span> {isMissed(word) ? t('missed') : <span className="num">{word.score ?? 0}</span>}
                </span>
                {(word.phonemes ?? []).length > 0 ? (
                  <span className="inline-flex flex-wrap gap-x-2 gap-y-0.5 font-normal">
                    {(word.phonemes ?? []).map((phoneme, i) => {
                      const band = bandOf(phoneme.score ?? 0);
                      return (
                        <span key={`${phoneme.ipa}-${i}`} className={`num ${BAND_INK[band]} ${band === 'good' ? '' : 'font-bold'}`}>
                          {slashed(phoneme.ipa)} {phoneme.score ?? 0}
                          {band === 'good' ? '' : ` ${t(`phone.${band}`)}`}
                        </span>
                      );
                    })}
                  </span>
                ) : null}
              </li>
            ))}
          </ul>
        </>
      ) : null}
      {(result.tips ?? []).length > 0 ? (
        <ul className="flex flex-col gap-1.5 text-[15px] text-site-text">
          {(result.tips ?? []).map((tip, index) => (
            <li key={`${tip.word}-${index}`}>
              <span className="font-semibold" lang="en">{tip.word}</span>
              {tip.ipa ? <span className="num text-site-text-2"> {slashed(tip.ipa)}</span> : null}: {tip.text}
            </li>
          ))}
        </ul>
      ) : null}
      {score.data && wasPaid ? <GemUsed cost={score.variables.acceptedCost ?? cost} balance={score.data.balance ?? 0} /> : null}
    </div>
  ) : null;

  if (room) {
    const best = result ? (result.best ?? result.score ?? 0) : 0;
    const marked = room.target || room.detail;
    const chip = 'inline-flex shrink-0 items-center gap-1.5 rounded-lg px-2.5 py-1 font-display text-[13px] font-bold';
    const second = `inline-flex min-h-12 touch-manipulation items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink disabled:opacity-60 ${FOCUS}`;
    return (
      <li
        className={`flex flex-col gap-2 rounded-2xl border-2 p-2 lg:p-3 ${room.target ? 'max-lg:border-site-navy max-lg:bg-site-cyan-soft' : 'max-lg:border-site-lift'} ${room.detail ? 'lg:border-site-navy lg:bg-site-cyan-soft' : 'lg:border-site-lift'}`}
      >
        <div className="flex items-start gap-2">
          <button type="button" aria-pressed={marked} disabled={busy} onClick={room.select} className={`flex min-h-11 min-w-0 flex-1 touch-manipulation items-start gap-3 rounded-xl text-left ${FOCUS}`}>
            <span className={`num grid h-8 min-w-9 shrink-0 place-items-center rounded-lg px-1.5 font-display text-sm font-bold ${marked ? 'bg-site-navy text-white' : 'bg-site-paper-2 text-site-ink'}`}>{room.label}</span>
            <span className={`min-w-0 flex-1 gap-2 lg:flex lg:flex-col lg:items-start ${room.target ? 'flex flex-col items-start' : 'flex items-center'}`}>
              <span lang="en" className={`block min-w-0 pt-0.5 text-site-ink ${long ? 'text-base leading-relaxed font-semibold lg:text-lg' : 'font-display text-lg leading-snug font-bold lg:text-xl'} ${room.target ? '' : 'max-lg:flex-1 max-lg:truncate max-lg:font-body max-lg:text-base max-lg:font-normal'}`}>
                {colored}
              </span>
              {result ? (
                <span className={`${chip} ${BAND_CHIP[bandOf(best)]}`}>
                  <CheckIcon size={14} />
                  <span className="max-lg:sr-only">{tRoom(room.fresh ? 'chipFresh' : 'chipRead', { score: best })}</span>
                  <span aria-hidden="true" className="num lg:hidden">
                    {best}
                  </span>
                </span>
              ) : (
                <span className={`${chip} text-site-text-2 ${room.target ? 'bg-white' : 'bg-site-paper-2'}`}>{view.on && !first ? tRoom('readBefore') : room.target ? tRoom('yourTurn') : tRoom('unread')}</span>
              )}
              {room.target ? firstChip : null}
            </span>
          </button>
          {listenButton}
        </div>
        {silentNote}
        {wave}
        {errors}
        {announce}
        <p role="status" className="sr-only">
          {room.fresh && result ? tRoom('scored', { label: room.label, score: result.score ?? 0 }) : ''}
        </p>
        {room.dock && room.target && speaking && canRecord ? createPortal(recordButton(`${BTN_ORANGE} flex h-16 w-full items-center justify-center gap-2 rounded-2xl px-6 text-lg lg:w-auto lg:min-w-56`), room.dock) : null}
        {room.panel && room.detail && result
          ? createPortal(
              <div className="flex flex-col gap-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 ref={scoreHeading} tabIndex={-1} className={`scroll-mb-48 font-display text-xl font-bold text-site-ink ${FOCUS}`}>
                    {tRoom('detailTitle', { label: room.label })}
                  </h3>
                  <span className="rounded-lg bg-site-cyan-soft px-2.5 py-1 font-display text-[13px] font-bold text-site-cyan-ink">{tRoom('estimate')}</span>
                </div>
                {scoreCard}
                <div className="grid grid-cols-2 gap-2 lg:flex">
                  {listenButton ? (
                    <button type="button" onClick={listen} aria-pressed={samplePlaying} className={second}>
                      {samplePlaying ? <StopIcon /> : <Volume2Icon />}
                      {tRoom('sample')}
                    </button>
                  ) : null}
                  {ownButton}
                  {speaking && canRecord ? (
                    <button type="button" disabled={busy || opening || recording || score.isPending} onClick={() => void record()} className={second}>
                      <MicIcon />
                      {t('again')}
                    </button>
                  ) : null}
                </div>
              </div>,
              room.panel,
            )
          : null}
      </li>
    );
  }
  return (
    <li className={`flex flex-col gap-3 p-4 lg:p-5 ${CARD}`}>
      <div className="flex items-start gap-3">
        <span className="num grid size-8 shrink-0 place-items-center rounded-lg bg-site-paper-2 font-display text-sm font-bold text-site-text-2">{number}</span>
        <p className={`min-w-0 flex-1 text-site-ink ${long ? 'text-lg leading-relaxed font-semibold' : 'font-display text-2xl leading-snug font-bold'}`} lang="en">
          {colored}
        </p>
        {listenButton}
      </div>
      {silentNote}

      {(speaking && canRecord) || ownButton ? (
        <div className="flex flex-wrap items-center gap-3">
          {firstChip}
          {ownButton}
          {speaking && canRecord
            ? recordButton(`${recording ? BTN_ORANGE : view.on && again ? BTN_PLAIN : BTN_NAVY} flex h-12 items-center gap-2 rounded-xl px-5 text-[15px] ${view.on ? 'ml-auto' : ''}`)
            : null}
          {announce}
        </div>
      ) : null}
      {wave}

      {errors}
      {scoreCard}
    </li>
  );
}
