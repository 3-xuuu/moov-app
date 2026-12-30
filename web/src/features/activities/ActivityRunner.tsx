'use client';

import { HintPanel } from '@/features/student/ui/ai/HintPanel';
import { HintToggle, type HintDock } from '@/features/student/ui/ai/HintToggle';
import { GemCost } from '@/features/student/ui/ai/GemCost';
import { useAiHints, useAiStatus } from '@/features/student/ui/ai/ai';
import { turnView } from '@/features/student/ui/ai/turnRules';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useTranslations } from 'next-intl';
import { ApiError, api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { lessonKey } from '@/features/student/ui/LessonScreen';
import { BTN_ORANGE, FOCUS } from '@/features/student/ui/hub/styles';
import { useOnline } from '@/features/student/ui/pwa/pwa';
import { StudentError } from '@/features/student/ui/StudentError';
import { queueAttempt } from '@/features/student/offline/sync';
import { useOfflineStudentId } from '@/features/student/offline/useOfflineStudent';
import { CheckIcon, CloseIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { MathText } from './MathText';
import { CodeGridPlayer } from './code-grid/Player';
import { CodeTextPlayer } from './code-text/Player';
import { AppBuilderPlayer } from '../workshop/AppBuilderPlayer';
import { BlockStagePlayer } from './stage/Player';
import { BlockJrPlayer } from './jr/Player';
import { ContentPlayer } from './content/Player';
import { DialoguePlayer } from './dialogue/Player';
import { FillBlankPlayer } from './fill-blank/Player';
import { FlashcardPlayer } from './flashcard/Player';
import { MatchPlayer } from './match/Player';
import { McqPlayer } from './mcq/Player';
import { NumericPlayer } from './numeric/Player';
import { OrderPlayer } from './order/Player';
import { PassagePlayer } from './passage/Player';
import { ListeningPlayer } from './listening/Player';
import { lessonPlays, resetLessonPlays } from './listening/plays';
import { SpeakingPlayer } from './speaking/Player';
import { SpeakingSubmit } from './speaking/SpeakingSubmit';
import { TalkPlayer } from './talk/Player';
import { WritingPractice } from './writing/WritingPractice';
import { WritingSubmit } from './writing/WritingSubmit';
import { defaultAnswer } from './player';
import { isStory } from './story/scenes';
import { BuddyButton } from './buddy/BuddyButton';
import { GuideGate, ProjectHint } from './story/GuideGate';
import { guideOf, GUIDE_TYPES, parseActivity, parseFeedback, type Activity, type Answer, type Feedback } from './types';
import { Confetti } from '@/features/student/ui/fx/Confetti';
import { sfx } from '@/features/student/ui/fx/sfx';

type ActivityView = components['schemas']['ActivityView'];
type AttemptResult = components['schemas']['AttemptResult'];
type LessonView = components['schemas']['LessonView'];

/** Tóm tắt một lần nộp cho màn hoàn thành bài học (XP, đúng sai, chuỗi ngày). */
export type AttemptSummary = {
  graded: boolean;
  counted: boolean;
  correct: boolean;
  xpGained: number;
  streak: number | null;
  /** Rương chặng vừa mở ở lần nộp này (bài tập cuối của chặng, lần làm đầu); chưa nhận, nhận ở màn hoàn thành hay `/quests`. */
  chest: { moduleId: string; energy: number } | null;
};

/**
 * Một bài tập: hiện player, nộp, hiện kết quả. Điểm do server chấm; đáp án đúng và lời giải chỉ có trong phản hồi sau khi
 * nộp (AGENTS.md, quy tắc 6). Mỗi lần nộp có `clientAttemptId` (uuid) sinh ở lần bấm đầu và GIỮ NGUYÊN khi mạng lỗi, để gửi
 * lại không bị tính hai lần (plan mục 4.9). Làm lại là một lần nộp mới với id mới.
 */
export function ActivityRunner({
  courseId,
  lessonId,
  activity,
  isLast,
  onNext,
  onResult,
  language,
  hintDock,
  fullHeight = false,
}: {
  courseId: string;
  lessonId: string;
  /** Chỗ đặt nút và khung gợi ý AI của câu hỏi (`HintToggle`); bài dự án không dùng, khung của nó gập ở góc dưới. */
  hintDock?: HintDock;
  /** Ngôn ngữ chữ của bài đang làm (`LessonView.language`): gửi lại khi nộp để chấm đúng bản đã phát, dù em vừa đổi ngôn ngữ ở máy khác. */
  language?: string;
  activity: ActivityView;
  isLast: boolean;
  onNext: () => void;
  onResult?: (summary: AttemptSummary) => void;
  /** Bài lập trình thực hành: cho trình soạn chiếm hết chiều cao khung làm bài. */
  fullHeight?: boolean;
}) {
  const [round, setRound] = useState(0);
  const parsed = parseActivity(activity.type, activity.content);
  const t = useTranslations('student.learn');
  if (!parsed || !activity.id) return <Notice tone="error">{t('unsupported')}</Notice>;
  const guideKind = GUIDE_TYPES.find((type) => type === parsed.type) ?? null;
  return (
    // Bí kíp (Nhóm 13): bài thực hành có `guide` hiện thẻ "Bí kíp" trước khi vào bài; không có `guide` thì đi thẳng như cũ.
    <GuideGate courseId={courseId} activityId={activity.id} guide={guideOf(parsed)} kind={guideKind}>
      <Attempt
        key={round}
        courseId={courseId}
        lessonId={lessonId}
        activityId={activity.id}
        activity={parsed}
        points={activity.points ?? 0}
        hintAvailable={activity.hintAvailable ?? false}
        done={activity.done ?? false}
        isLast={isLast}
        onNext={onNext}
        onRetry={() => setRound(round + 1)}
        onResult={onResult}
        language={language}
        hintDock={hintDock}
        fullHeight={fullHeight}
      />
    </GuideGate>
  );
}

function Attempt({
  courseId,
  lessonId,
  activityId,
  activity,
  points,
  hintAvailable,
  done,
  isLast,
  onNext,
  onRetry,
  onResult,
  language,
  hintDock,
  fullHeight,
}: {
  courseId: string;
  lessonId: string;
  hintDock?: HintDock;
  language?: string;
  activityId: string;
  activity: Activity;
  points: number;
  /** Giáo viên bật gợi ý AI cho bài này (api chỉ bật cho trắc nghiệm, điền chỗ trống, nhập số ngoài đề thi). */
  hintAvailable: boolean;
  /** Em đã nộp bài này ít nhất một lần. */
  done: boolean;
  isLast: boolean;
  onNext: () => void;
  onRetry: () => void;
  onResult?: (summary: AttemptSummary) => void;
  fullHeight?: boolean;
}) {
  const t = useTranslations('student.learn');
  const queryClient = useQueryClient();
  const [answer, setAnswer] = useState<Answer | null>(null);
  const [result, setResult] = useState<AttemptResult | null>(null);
  // Mất mạng lúc nộp (U17): lần nộp được GIỮ trên máy và gửi lại khi có mạng, em làm tiếp được; điểm và XP có sau khi gửi xong.
  const [queued, setQueued] = useState(false);
  // Luyện nói: số câu em chưa đọc lần nào.
  const [unread, setUnread] = useState(0);
  const studentId = useOfflineStudentId();
  const attemptId = useRef<string | null>(null);
  // Sân khấu Khối và Sân khấu Bé: player đăng ký hàm "lưu nốt" ở đây; nộp bài lưu dự án rồi mới nộp (server chấm trên file đã lưu, không nhận gì từ trình duyệt).
  const flushStage = useRef<(() => Promise<void>) | null>(null);
  const graded = activity.type !== 'CONTENT' && activity.type !== 'FLASHCARD' && activity.type !== 'WRITING' && activity.type !== 'TALK';
  // Bài dẫn chuyện (CONTENT có SAY, STEP): nút ở màn cuối của truyện là nút "xong" (không chấm), nên không có thanh Xong ghim đáy cho tới khi nộp.
  const story = activity.type === 'CONTENT' && isStory(activity.blocks);
  const online = useOnline();

  const submit = useMutation({
    // Mặc định TanStack TẠM DỪNG mutation khi trình duyệt báo mất mạng (không gửi gì, không lỗi): phải cho chạy để lỗi NETWORK tới `onError` và lần nộp được giữ trên máy.
    networkMode: 'always',
    mutationFn: async (body: Answer) => {
      if (activity.type === 'BLOCK_STAGE' || activity.type === 'BLOCK_JR') {
        await flushStage.current?.();
        // Không có `clientAttemptId`: nộp lại cùng file là chấm lại, chỉ lần đầu tính điểm (api). Kết quả không có chuỗi ngày và rương chặng.
        const path = activity.type === 'BLOCK_STAGE' ? 'stage' : 'jr';
        return api.post<AttemptResult>(`/api/student/courses/${courseId}/activities/${activityId}/${path}/submit`, {});
      }
      attemptId.current ??= crypto.randomUUID();
      return api.post<AttemptResult>(`/api/student/courses/${courseId}/activities/${activityId}/attempts`, { clientAttemptId: attemptId.current, answer: body, language });
    },
    onError: (error, body) => {
      // Bài Sân khấu Khối và Sân khấu Bé không có hàng đợi ngoại tuyến: em cần mạng để lưu và nộp (bản nháp vẫn nằm trên máy).
      if (activity.type === 'BLOCK_STAGE' || activity.type === 'BLOCK_JR') return;
      if (!(error instanceof ApiError) || error.code !== 'NETWORK' || !studentId || attemptId.current === null) return;
      const clientAttemptId = attemptId.current;
      void queueAttempt(studentId, { clientAttemptId, courseId, activityId, answer: body, language }).then((stored) => {
        // Kho ngoại tuyến bị chặn (trình duyệt riêng tư, hết chỗ): giữ lỗi để em bấm lại khi có mạng, như trước.
        if (!stored) return;
        attemptId.current = null;
        setQueued(true);
        submit.reset();
        onResult?.({ graded: false, counted: false, correct: false, xpGained: 0, streak: null, chest: null });
        queryClient.setQueryData<LessonView>(lessonKey(courseId, lessonId), (old) =>
          old ? { ...old, activities: old.activities?.map((item) => (item.id === activityId ? { ...item, done: true } : item)) } : old);
      });
    },
    onSuccess: (data) => {
      attemptId.current = null;
      setResult(data);
      if (activity.type === 'LISTENING') resetLessonPlays(activityId);
      // Âm thanh của kết quả (tắt được ở menu Em). Phát trong callback, không trong effect: chỉ một lần mỗi lần nộp.
      if (!graded) sfx.done();
      else if (data.correct) sfx.correct();
      else if ((data.fraction ?? 0) > 0) sfx.partial();
      else sfx.wrong();
      // Kể cả `replay`: gửi lại cùng id chỉ xảy ra khi phản hồi lần trước không tới máy (sau khi tới, id đã bỏ), nên lần nộp
      // đó chưa được tính ở màn hoàn thành.
      onResult?.({ graded, counted: data.counted ?? false, correct: data.correct ?? false, xpGained: data.xpGained ?? 0, streak: data.streak ?? null,
        chest: data.chest?.moduleId ? { moduleId: data.chest.moduleId, energy: data.chest.energy ?? 0 } : null });
      // Sườn khoá: chỉ đánh dấu cũ, không tải lại ngay. Màn làm bài đang theo dõi key này (tên khoá, bài tiếp theo), tải lại sau
      // mỗi câu là một lượt qua cổng máy đang học vô ích; bản đồ tự tải khi mở lại.
      void queryClient.invalidateQueries({ queryKey: ['student', 'course', courseId], refetchType: 'none' });
      // Trang chủ (học tiếp, tiến độ) và chuỗi ngày, XP ở thanh trên đổi sau mỗi lần nộp.
      void queryClient.invalidateQueries({ queryKey: ['student', 'practice', 'summary'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'practice'], exact: false, refetchType: 'none' });
      void queryClient.invalidateQueries({ queryKey: ['student', 'home'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'progress'] });
      // Nhiệm vụ, rương tuần và rương chặng đổi theo lần nộp.
      void queryClient.invalidateQueries({ queryKey: ['student', 'quests'] });
      // Lịch sử học (một dòng mỗi bài học mỗi ngày) và hộp thư đổi theo lần nộp.
      void queryClient.invalidateQueries({ queryKey: ['student', 'history'] });
      void queryClient.invalidateQueries({ queryKey: ['student', 'notifications'] });
      // Thẻ từ ghi từ vào Sổ tay (và "Ôn lại" đánh dấu từ hay sai).
      if (activity.type === 'FLASHCARD') void queryClient.invalidateQueries({ queryKey: ['student', 'vocab'] });
      // Đánh dấu đã làm ngay trong cache của bài học (không tải lại: tải lại sẽ xáo ORDER/MATCH). Có dòng tiến độ nghĩa là đã
      // làm, đúng hay sai. Không có bước này thì vào lại bài trong 30 phút sẽ bắt đầu lại từ bài đầu.
      queryClient.setQueryData<LessonView>(lessonKey(courseId, lessonId), (old) =>
        old ? { ...old, activities: old.activities?.map((item) => (item.id === activityId ? { ...item, done: true } : item)) } : old);
    },
  });

  const current = answer ?? defaultAnswer(activity);
  const feedback: Feedback | null = result ? parseFeedback(result.feedback) : null;
  // Đổi câu trả lời là một lần nộp mới: id cũ chỉ để gửi lại CÙNG nội dung khi mạng lỗi. Nếu giữ id thì server trả kết quả của
  // câu trả lời cũ (`replay`) cho câu trả lời mới, và màn hình hiện đúng sai của câu đã bỏ.
  const changeAnswer = (next: Answer | null) => {
    attemptId.current = null;
    setAnswer(next);
  };
  const props = { feedback, onChange: changeAnswer };

  // Nút bóng đèn "Gợi ý" (thang gợi ý của Bí kíp): chỉ bài thực hành có `guide`.
  const guide = guideOf(activity);
  const guideKind = GUIDE_TYPES.find((type) => type === activity.type);
  // "Hỏi Buddy" (K12): ba loại bài dự án, không có trong phòng thi (phòng thi dùng ActivityPlayer, api cũng từ chối bài thuộc đề thi).
  const buddyKind = activity.type === 'BLOCK_STAGE' || activity.type === 'BLOCK_JR' || activity.type === 'APP_BUILDER' ? activity.type : null;
  // Bài đang có Buddy thì không bán thêm gợi ý Moov AI (chủ dự án 24/12): một bài một trợ lý. Buddy tắt hay phụ huynh không cho thì gợi ý hiện như cũ.
  const ai = useAiStatus().data;
  const hintOn = !!ai?.hintEnabled && !!ai.parentAllowed;
  const buddyOn = !!buddyKind && !!ai?.buddyEnabled && !!ai.parentAllowed && ai.buddyCost !== undefined;
  const moovHint = hintAvailable && !buddyOn;
  // Còn lượt miễn phí thì đầu khung gợi ý không ghi giá.
  const hintPrice = turnView({ what: 'hint', cost: ai?.hintCost ?? 0 }, ai).price;
  // Gợi ý em đã trả Kim cương từ trước vẫn phải xem lại được, kể cả khi bài đã có Buddy (khung chỉ đọc, không có nút mua thêm).
  const paid = useAiHints(courseId, activityId, hintAvailable && buddyOn && hintOn);
  const showHints = hintOn && (moovHint || (buddyOn && (paid.data?.hints?.length ?? 0) > 0));
  const toolCount = (guide && guideKind ? 1 : 0) + (buddyOn ? 1 : 0);
  return (
    <div className={fullHeight ? `relative flex h-full min-h-0 flex-col gap-2 ${toolCount === 2 ? 'md:[--tools-w:25rem]' : buddyOn ? 'md:[--tools-w:14rem]' : toolCount === 1 ? 'md:[--tools-w:11rem]' : ''}` : 'flex flex-col gap-5'}>
      {guide || buddyKind ? (
        // Bài thực hành toàn màn hình: nút Gợi ý, Hỏi Buddy nằm cùng dòng với "Đề bài" (ProjectWorkspace chừa chỗ qua --tools-w), không chiếm thêm một dòng cao.
        <div className={`flex flex-wrap items-end justify-end gap-2 empty:hidden ${fullHeight ? 'md:absolute md:top-0 md:right-0 md:z-10 md:flex-nowrap' : ''}`}>
          {guide && guideKind ? <ProjectHint guide={guide} kind={guideKind} id={activityId} hintAvailable={moovHint} wrong={!!result && graded && !result.correct} /> : null}
          {buddyKind ? <BuddyButton courseId={courseId} activityId={activityId} type={buddyKind} /> : null}
        </div>
      ) : null}
      {activity.type === 'CONTENT' ? <ContentPlayer {...props} activity={activity} storyFinished={Boolean(result || queued)} onStoryDone={() => (!result && !queued && !submit.isPending ? submit.mutate({}) : undefined)} /> : null}
      {activity.type === 'FLASHCARD' ? <FlashcardPlayer {...props} activity={activity} rating /> : null}
      {activity.type === 'MCQ' ? <McqPlayer {...props} activity={activity} /> : null}
      {activity.type === 'FILL_BLANK' ? <FillBlankPlayer {...props} activity={activity} /> : null}
      {activity.type === 'MATCH' ? <MatchPlayer {...props} activity={activity} /> : null}
      {activity.type === 'ORDER' ? <OrderPlayer {...props} activity={activity} /> : null}
      {activity.type === 'NUMERIC' ? <NumericPlayer {...props} activity={activity} /> : null}
      {activity.type === 'DIALOGUE' ? <DialoguePlayer {...props} activity={activity} /> : null}
      {activity.type === 'WRITING' ? (
        <WritingPractice {...props} activity={activity} courseId={courseId} lessonId={lessonId} activityId={activityId} done={done} text={answer && 'text' in answer ? answer.text : ''} />
      ) : null}
      {activity.type === 'SPEAKING' ? <SpeakingPlayer {...props} activity={activity} speaking={{ courseId, activityId }} onUnread={setUnread} /> : null}
      {activity.type === 'TALK' ? <TalkPlayer {...props} activity={activity} activityId={activityId} submitting={submit.isPending} submitted={!!result || queued} isLast={isLast} onFinish={(body) => submit.mutate(body, { onSuccess: onNext })} onSkip={onNext} /> : null}
      {activity.type === 'CODE_GRID' ? <CodeGridPlayer {...props} activity={activity} /> : null}
      {activity.type === 'PASSAGE' ? <PassagePlayer {...props} activity={activity} /> : null}
      {activity.type === 'LISTENING' ? <ListeningPlayer {...props} activity={activity} plays={lessonPlays(activityId)} onSkip={onNext} /> : null}
      {activity.type === 'APP_BUILDER' ? <AppBuilderPlayer {...props} activity={activity} context={{ courseId, activityId }} fill={fullHeight} /> : null}
      {activity.type === 'BLOCK_STAGE' ? <BlockStagePlayer {...props} activity={activity} context={{ courseId, activityId }} flushRef={flushStage} fill={fullHeight} /> : null}
      {activity.type === 'BLOCK_JR' ? <BlockJrPlayer {...props} activity={activity} context={{ courseId, activityId }} flushRef={flushStage} fill={fullHeight} /> : null}
      {activity.type === 'CODE_TEXT' ? <CodeTextPlayer {...props} activity={activity} context={{ courseId, activityId }} /> : null}

      {submit.isError && !queued ? <StudentError error={submit.error} onResolved={() => submit.reset()} /> : null}

      {/* Vùng đọc kết quả luôn có trong trang từ lúc mở bài, chỉ đổi chữ: trình đọc màn hình hay bỏ qua vùng live chèn vào kèm
          sẵn nội dung (dải phản hồi xuất hiện cùng lúc với chữ của nó). */}
      <p role="status" className="sr-only">
        {result ? resultTitle(result, graded, t) : ''}
      </p>

      {/* Gợi ý AI (U12): ở bài giáo viên bật gợi ý, ẩn khi AI chưa bật hay phụ huynh không cho dùng. Câu hỏi: có nút bóng đèn ngay từ đầu (em xin gợi ý trước khi nộp,
          api nhận), bấm mới mở khung, và ẩn khi đã đúng; bài dự án chỉ hiện sau khi nộp chưa đạt (cần bài làm để chỉ chỗ còn thiếu). */}
      {showHints && (EARLY_HINT_TYPES.has(activity.type) ? !(result && graded && result.correct) : !!result && graded && !result.correct) ? (
        fullHeight ? (
          <details className="fixed right-3 bottom-[calc(var(--action-bar,0px)+0.75rem)] z-30 w-[min(380px,calc(100vw-1.5rem))] rounded-2xl border border-control bg-white shadow-xl">
            <summary className="min-h-11 cursor-pointer px-4 py-3 font-display text-base font-bold text-site-ink">{t('aiHint')}
              {moovHint && hintPrice !== null ? (
                <span className="ml-2 inline-flex align-middle">
                  <GemCost cost={hintPrice} />
                </span>
              ) : null}
            </summary>
            <div className="max-h-[55dvh] overflow-y-auto px-2 pb-2">
              <HintPanel courseId={courseId} activityId={activityId} reveal={!!result} readOnly={buddyOn} />
            </div>
          </details>
        ) : hintDock ? (
          <HintToggle courseId={courseId} activityId={activityId} wrong={!!result && graded && !result.correct} dock={hintDock} />
        ) : null
      ) : null}

      {/* Pháo giấy khi đúng: nằm ngoài dải kết quả (dải tự cuộn nên cắt mất mảnh bay lên), bung ngay trên mép dải. */}
      {result && graded && result.correct ? (
        <span aria-hidden="true" className="pointer-events-none fixed bottom-[var(--action-bar,140px)] left-1/2 z-30">
          <Confetti count={24} spread={170} />
        </span>
      ) : null}
      {result ? (
        <FeedbackBar
          result={result}
          graded={graded}
          points={points}
          explanation={feedback?.explanation ?? null}
          isLast={isLast}
          onNext={onNext}
          onRetry={graded && !result.correct ? onRetry : null}
        />
      ) : queued ? (
        <ActionBar tone="bg-site-orange-soft border-site-orange">
          <div className="mr-auto min-w-0">
            <p role="status" className="font-display text-lg font-bold text-site-orange-ink">
              {t('queuedTitle')}
            </p>
            <p className="text-[15px] text-site-orange-ink">{t('queuedText')}</p>
          </div>
          <button type="button" onClick={onNext} className={`${BTN_ORANGE} w-full sm:w-auto sm:min-w-64`}>
            {isLast ? t('finish') : t('next')}
          </button>
        </ActionBar>
      ) : story || activity.type === 'TALK' || (activity.type === 'LISTENING' && !activity.audioUrl) ? null : activity.type === 'WRITING' ? (
        <ActionBar>
          <WritingSubmit text={current && 'text' in current ? current.text : ''} minWords={activity.minWords} label={online ? t('done') : t('submitOffline')} disabled={current === null || submit.isPending} onSubmit={() => (current ? submit.mutate(current) : undefined)} />
        </ActionBar>
      ) : activity.type === 'SPEAKING' ? (
        <ActionBar>
          <SpeakingSubmit
            unread={unread}
            total={activity.sentences.length}
            label={online ? t('submit') : t('submitOffline')}
            disabled={current === null || submit.isPending}
            busy={submit.isPending}
            onSubmit={() => (current ? submit.mutate(current) : undefined)}
          />
        </ActionBar>
      ) : (
        <ActionBar>
          {/* Mất mạng (U17): vẫn nộp được. Lần nộp được giữ trên máy và gửi lại với cùng `clientAttemptId` khi có mạng; nút không chặn nữa. */}
          <button
            type="button"
            disabled={current === null || submit.isPending}
            aria-busy={submit.isPending}
            onClick={() => (current ? submit.mutate(current) : undefined)}
            className={`${BTN_ORANGE} w-full disabled:opacity-50 sm:w-auto sm:min-w-64`}
          >
            {online ? (graded ? t('submit') : t('done')) : t('submitOffline')}
          </button>
        </ActionBar>
      )}
    </div>
  );
}

/**
 * Thanh nút ghim đáy màn hình (V1-06): trên điện thoại ngón cái với tới, chừa safe-area. Cao tối đa 60% màn hình, nội dung
 * dài (lời giải) thì cuộn trong thanh. Chiều cao đo bằng ResizeObserver và đặt vào biến CSS `--action-bar` của trang;
 * `LessonScreen` chừa đúng khoảng đó dưới bài, để đáp án cuối và nhãn "Đáp án đúng" không bao giờ nằm dưới thanh.
 */
function ActionBar({ children, tone = 'bg-white border-site-lift', motion = '' }: { children: ReactNode; tone?: string; motion?: string }) {
  const bar = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const node = bar.current;
    if (!node) return;
    const root = document.documentElement.style;
    const observer = new ResizeObserver(() => root.setProperty('--action-bar', `${node.offsetHeight}px`));
    observer.observe(node);
    return () => {
      observer.disconnect();
      root.removeProperty('--action-bar');
    };
  }, []);
  return (
    <>
      <div ref={bar} className={`fixed inset-x-0 bottom-0 z-20 max-h-[60dvh] overflow-y-auto overscroll-contain border-t-2 pb-[max(env(safe-area-inset-bottom),1rem)] ${tone} ${motion}`}>
        <div className="mx-auto flex w-full max-w-[1180px] flex-wrap items-center justify-end gap-3 px-4 pt-4 sm:px-7">{children}</div>
      </div>
    </>
  );
}

/** Loại bài xin gợi ý AI được ngay từ đầu, chưa cần nộp (khớp `HintService.EARLY_TYPES` của api). */
const EARLY_HINT_TYPES: ReadonlySet<string> = new Set(['MCQ', 'FILL_BLANK', 'NUMERIC', 'MATCH', 'ORDER', 'PASSAGE', 'DIALOGUE']);

const TONES = {
  right: { bar: 'bg-pill-positive-bg border-positive', title: 'text-pill-positive-ink', button: 'bg-positive text-white shadow-[0_5px_0_var(--site-edge-ink)]', mascot: '/site/mascot-celebrate.webp' },
  partial: { bar: 'bg-site-orange-soft border-site-orange', title: 'text-site-orange-ink', button: 'bg-site-orange text-site-night shadow-[0_5px_0_var(--site-orange-edge)]', mascot: '/site/mascot-hint.webp' },
  wrong: { bar: 'bg-pill-negative-bg border-negative', title: 'text-pill-negative-ink', button: 'bg-negative text-white shadow-[0_5px_0_var(--site-edge-ink)]', mascot: '/site/mascot-sad.webp' },
} as const;

function resultKind(result: AttemptResult, graded: boolean): 'right' | 'partial' | 'wrong' {
  if (!graded || result.correct) return 'right';
  return (result.fraction ?? 0) > 0 ? 'partial' : 'wrong';
}

function resultTitle(result: AttemptResult, graded: boolean, t: (key: string) => string): string {
  return graded ? t(`result.${resultKind(result, graded)}`) : t('result.done');
}

/**
 * Dải phản hồi sau khi nộp (V1-08, V3-10): đúng, gần đúng hay sai bằng chữ và icon (không chỉ màu), điểm, lời giải, robot
 * Moov; nút đi tiếp mang màu của kết quả, có "Làm lại" khi chưa đúng. Lần làm lại không tính điểm nên nói rõ.
 */
function FeedbackBar({
  result,
  graded,
  points,
  explanation,
  isLast,
  onNext,
  onRetry,
}: {
  result: AttemptResult;
  graded: boolean;
  points: number;
  explanation: string | null;
  isLast: boolean;
  onNext: () => void;
  onRetry: (() => void) | null;
}) {
  const t = useTranslations('student.learn');
  const kind = resultKind(result, graded);
  const tone = TONES[kind];
  const title = resultTitle(result, graded, t);
  return (
    // Dải trồi lên từ đáy; sai thì lắc nhẹ, đúng thì bung pháo giấy và robot nảy (motion-safe: tắt khi giảm chuyển động).
    <ActionBar tone={tone.bar} motion={`motion-safe:animate-[kid-rise_220ms_ease-out] ${kind === 'wrong' ? 'motion-safe:[&>div]:animate-[kid-shake_420ms_ease-in-out_220ms]' : ''}`}>
      <div className="relative flex min-w-0 flex-1 basis-[22rem] items-start gap-3 lg:gap-5">
        {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh trong public/site */}
        <img src={tone.mascot} alt="" width={96} height={110} className="hidden h-[110px] w-auto shrink-0 -translate-y-6 motion-safe:animate-[kid-pop_380ms_ease-out] sm:block" />
        <div className="min-w-0">
          <p className={`flex items-center gap-2 font-display text-2xl font-bold ${tone.title}`}>
            {kind === 'wrong' ? <CloseIcon /> : <CheckIcon />}
            {title}
          </p>
          {graded ? (
            <p className="num mt-0.5 text-[15px] text-site-text">
              {result.counted
                ? t('result.points', { earned: result.pointsEarned ?? 0, total: result.pointsPossible ?? points })
                : result.improved
                  ? t('result.newBest', { earned: result.pointsEarned ?? 0, total: result.pointsPossible ?? points })
                  : t('result.keptBest', { earned: result.pointsEarned ?? 0, best: result.bestPoints ?? 0, total: result.pointsPossible ?? points })}
              {(result.xpGained ?? 0) > 0 ? ` · ${t('result.xp', { xp: result.xpGained ?? 0 })}` : ''}
            </p>
          ) : null}
          {explanation ? (
            <p className="mt-1.5 max-w-[46rem] text-[15px] leading-relaxed whitespace-pre-line text-site-text">
              <span className="font-semibold">{t('result.explanation')} </span>
              <MathText text={explanation} />
            </p>
          ) : null}
        </div>
      </div>
      <div className="flex w-full gap-3 sm:w-auto">
        {onRetry ? (
          <button type="button" onClick={onRetry} className={`h-14 flex-1 touch-manipulation rounded-2xl border-2 border-current bg-white px-5 font-display text-lg font-bold sm:flex-none ${tone.title} ${FOCUS}`}>
            {t('retry')}
          </button>
        ) : null}
        <button
          type="button"
          onClick={onNext}
          className={`h-14 flex-[2] touch-manipulation rounded-2xl px-7 font-display text-lg font-bold transition-transform duration-[120ms] active:translate-y-0.5 motion-reduce:transition-none sm:flex-none sm:min-w-56 ${tone.button} ${FOCUS}`}
        >
          {isLast ? t('finish') : t('next')}
        </button>
      </div>
    </ActionBar>
  );
}
