'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState, type ChangeEvent } from 'react';
import { ApiError } from '@/shared/api/http';
import { GemUsed, TurnLine, useAiTurn } from '@/features/student/ui/ai/aiTurn';
import { GemCost } from '@/features/student/ui/ai/GemCost';
import { useAiBuddy, useAiStatus, type BuddyAttachment } from '@/features/student/ui/ai/ai';
import { BTN_NAVY, FOCUS, KID_INPUT } from '@/features/student/ui/hub/styles';
import { ChatIcon, CloseIcon } from '../story/guideIcons';

/** Loại bài dự án có Buddy và đuôi file làm ngoài app của nó (Sân khấu Bé không nhận file: chỉ bản đã lưu và ảnh chụp). */
export type BuddyKind = 'BLOCK_STAGE' | 'BLOCK_JR' | 'APP_BUILDER';
const FILE_EXT: Record<BuddyKind, string | null> = { BLOCK_STAGE: '.sb3', BLOCK_JR: null, APP_BUILDER: '.aia' };

type Turn = { question: string; answer: string };

/**
 * "Hỏi Buddy" (K12): nút cạnh bóng đèn Gợi ý ở bài dự án (Sân khấu Bé, Sân khấu Khối, Xưởng App), mở một tờ hỏi đáp (hộp `<dialog>` gốc như tờ Gợi ý). Buddy đọc bản dự án em ĐÃ LƯU trong app
 * (tự lưu sau ít giây); em có thể gửi thêm file làm ngoài app (`.sb3`, `.aia`) hay ảnh chụp màn hình khi trung tâm nền tảng bật. Api tóm tắt CẤU TRÚC khối, không lưu file, không đưa lời giải.
 * Ẩn hẳn khi Buddy hay AI chưa bật hoặc phụ huynh không cho dùng. Mỗi câu hỏi dùng lượt miễn phí, hết lượt thì dùng Kim cương theo giá cấu hình (`useAiTurn`).
 * Các lượt hỏi đáp giữ trong lần làm bài này (api cũng đưa 2 lượt gần nhất cho Buddy để trả lời nối tiếp).
 */
export function BuddyButton({ courseId, activityId, type }: { courseId: string; activityId: string; type: BuddyKind }) {
  const t = useTranslations('student.ai.buddy');
  const status = useAiStatus();
  const ask = useAiBuddy(courseId, activityId);
  const turn = useAiTurn();
  const id = useId();
  const dialog = useRef<HTMLDialogElement>(null);
  const picker = useRef<HTMLInputElement>(null);
  const [open, setOpen] = useState(false);
  const [question, setQuestion] = useState('');
  const [turns, setTurns] = useState<Turn[]>([]);
  const [attachment, setAttachment] = useState<BuddyAttachment | null>(null);
  const [fileError, setFileError] = useState(false);
  // Mã của lượt đang gửi: giữ lại khi mạng lỗi (bấm lại trả đúng câu trả lời cũ, không tính hai lần), đổi khi câu hỏi hay file đổi hoặc api đã trả lời lỗi (lượt lỗi lưu cùng mã sẽ trả lại đúng lỗi đó mãi).
  const requestId = useRef<string | null>(null);

  useEffect(() => {
    const node = dialog.current;
    if (!node) return;
    if (open && !node.open) node.showModal();
    if (!open && node.open) node.close();
  }, [open]);

  const s = status.data;
  if (!s?.buddyEnabled || !s.parentAllowed || s.buddyCost === undefined) {
    // Nút biến mất (admin tắt Buddy lúc em đang hỏi) thì tờ cũng đóng hẳn, không tự bật lên khi nút hiện lại.
    if (open) setOpen(false);
    return null;
  }

  const ext = FILE_EXT[type];
  const imageOn = !!s.buddyImageEnabled;
  const maxChars = s.buddyQuestionMaxChars ?? 300;
  const uses = attachment?.kind === 'image' ? Math.max(1, s.buddyImageUses ?? 1) : 1;
  const cost = s.buddyCost * uses;
  const balance = s.balance ?? 0;
  const spec = { what: 'buddy', cost, uses } as const;
  const view = turn.view(spec);
  // Công tắc lượt miễn phí bật thì nút gửi luôn bấm được: hết Kim cương đã có hộp hỏi.
  const noCredit = !view.on && balance < cost;
  const wasPaid = turn.paid(ask.variables?.acceptedCost, s.buddyCost * (ask.variables?.attachment?.kind === 'image' ? Math.max(1, s.buddyImageUses ?? 1) : 1));
  const failure = ask.isError ? turn.failure(ask.error, wasPaid) : null;
  const openPrice = turn.view({ what: 'buddy', cost: s.buddyCost }).price;
  const accept = [ext, imageOn ? 'image/png,image/jpeg' : null].filter(Boolean).join(',');
  const canAttach = accept !== '';
  const canSend = question.trim().length > 0 && !ask.isPending && !noCredit;

  const pick = (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    setFileError(false);
    requestId.current = null;
    if (!file) return setAttachment(null);
    const image = file.type === 'image/png' || file.type === 'image/jpeg';
    if (image && imageOn) return setAttachment({ kind: 'image', file });
    if (ext && file.name.toLowerCase().endsWith(ext)) return setAttachment({ kind: 'file', file });
    setAttachment(null);
    setFileError(true);
    event.target.value = '';
  };
  const clearAttachment = () => {
    requestId.current = null;
    setAttachment(null);
    setFileError(false);
    if (picker.current) picker.current.value = '';
  };

  const send = () => {
    const asked = question.trim();
    // Báo "sai loại file" chỉ nói về lần chọn file vừa rồi; hỏi tiếp (không kèm file) thì bỏ nó.
    setFileError(false);
    const id = (requestId.current ??= crypto.randomUUID());
    const attached = attachment ?? undefined;
    void turn.run(spec, (acceptedCost) =>
      ask.mutateAsync(
        { requestId: id, question: asked, attachment: attached, acceptedCost },
        {
          onError: (error) => {
            if (!(error instanceof ApiError) || error.code !== 'NETWORK') requestId.current = null;
          },
          onSuccess: (data) => {
            requestId.current = null;
            setTurns((list) => [...list, { question: asked, answer: data.answer ?? '' }]);
            setQuestion('');
            clearAttachment();
          },
        },
      ),
    );
  };

  const pickLabel = ext && imageOn ? t('attachFile', { ext }) : ext ? t('attachFileOnly', { ext }) : t('attachImageOnly');

  return (
    <>
      <button
        type="button"
        aria-haspopup="dialog"
        onClick={() => setOpen(true)}
        className={`inline-flex h-12 touch-manipulation items-center gap-2 self-end rounded-2xl border-2 border-site-cyan bg-site-cyan-soft px-4 font-display text-base font-bold text-site-cyan-ink transition-transform duration-[120ms] active:translate-y-0.5 motion-reduce:transition-none ${FOCUS}`}
      >
        <ChatIcon />
        {openPrice === null ? t('button') : <GemCost label={t('button')} cost={openPrice} />}
      </button>
      <dialog
        ref={dialog}
        onClose={() => setOpen(false)}
        aria-labelledby={`${id}-title`}
        className="m-auto mb-0 max-h-[90dvh] w-full max-w-[760px] overflow-y-auto rounded-t-3xl border-[3px] border-site-lift bg-white p-0 text-site-text backdrop:bg-black/50 sm:mb-auto sm:rounded-3xl"
      >
        {open ? (
          <div className="flex flex-col gap-4 p-4 pb-[max(env(safe-area-inset-bottom),1rem)] sm:p-6">
            <div className="flex items-center justify-between gap-3">
              <h2 id={`${id}-title`} className="flex items-center gap-2 font-display text-2xl font-bold text-site-ink">
                <span className="grid size-10 place-items-center rounded-full bg-site-cyan-soft text-site-cyan-ink">
                  <ChatIcon />
                </span>
                {t('title')}
              </h2>
              <button type="button" aria-label={t('close')} onClick={() => setOpen(false)} className={`grid size-12 shrink-0 touch-manipulation place-items-center rounded-full text-site-text-2 hover:bg-site-paper-2 ${FOCUS}`}>
                <CloseIcon />
              </button>
            </div>
            <p className="text-[15px] text-site-text-2">{t('intro')}</p>
            {view.on ? null : <p className="text-[15px] font-medium text-site-ink">{t('perAsk', { cost, balance })}</p>}

            {turns.length > 0 ? (
              <ol className="flex flex-col gap-3" aria-live="polite">
                {turns.map((turn, index) => (
                  <li key={index} className="flex flex-col gap-2">
                    <p data-no-lookup className="self-end rounded-2xl bg-site-paper-2 px-4 py-2 text-base text-site-ink">
                      <span className="block text-sm font-semibold text-site-text-2">{t('you')}</span>
                      {turn.question}
                    </p>
                    <p className="rounded-2xl bg-site-cyan-soft px-4 py-3 text-base text-site-ink">
                      <span className="block text-sm font-semibold text-site-cyan-ink">{t('buddy')}</span>
                      <span className="whitespace-pre-wrap">{turn.answer}</span>
                    </p>
                  </li>
                ))}
              </ol>
            ) : null}

            <div className="flex flex-col gap-2">
              <label htmlFor={`${id}-q`} className="font-display text-base font-bold text-site-ink">
                {t('label')}
              </label>
              <textarea
                id={`${id}-q`}
                value={question}
                onChange={(e) => {
                  requestId.current = null;
                  setQuestion(e.target.value);
                }}
                maxLength={maxChars}
                rows={3}
                aria-describedby={`${id}-privacy`}
                className={`${KID_INPUT} h-auto min-h-24 py-3`}
              />
              <p id={`${id}-privacy`} className="text-sm text-site-text-2">
                {t('privacy')}
              </p>
            </div>

            {canAttach ? (
              <div className="flex flex-col gap-2">
                <p className="text-[15px] font-semibold text-site-ink">{t('attach')}</p>
                <div className="flex flex-wrap items-center gap-3">
                  {/* Ô chọn file gốc của trình duyệt có chữ tiếng Anh theo máy: ẩn nó, nhãn bên dưới là nút bấm có chữ của app (vẫn là chính ô đó với bàn phím và trình đọc màn hình). */}
                  <input ref={picker} id={`${id}-f`} type="file" accept={accept} onChange={pick} className="peer sr-only" />
                  <label htmlFor={`${id}-f`} className="inline-flex min-h-11 cursor-pointer touch-manipulation items-center rounded-xl bg-site-paper-2 px-4 text-[15px] font-semibold text-site-ink peer-focus-visible:outline-3 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-site-navy">
                    {pickLabel}
                  </label>
                  {attachment ? <span className="min-w-0 max-w-full truncate text-[15px] text-site-text-2">{attachment.file.name}</span> : null}
                  {attachment ? (
                    <button type="button" onClick={clearAttachment} className={`min-h-11 rounded-xl px-3 text-[15px] font-semibold text-site-navy underline ${FOCUS}`}>
                      {t('remove')}
                    </button>
                  ) : null}
                </div>
                <p className="text-sm text-site-text-2">{attachment?.kind === 'image' ? t('imageNote', { n: uses }) : t('attachNote')}</p>
                {fileError ? (
                  <p role="alert" className="text-sm text-site-red-ink">
                    {t('wrongFile', { ext: ext ?? 'PNG, JPEG' })}
                  </p>
                ) : null}
              </div>
            ) : null}

            {noCredit ? <p role="status" className="text-[15px] font-medium text-site-text-2">{t('noCredit')}</p> : null}
            {failure ? (
              <p role="alert" className="text-[15px] text-site-red-ink">
                {failure}
              </p>
            ) : null}

            <button type="button" disabled={!canSend} onClick={send} className={`${BTN_NAVY} h-14 w-full text-lg disabled:opacity-60`}>
              {ask.isPending ? t('thinking') : view.price === null ? t('button') : <GemCost label={t('button')} cost={view.price} />}
            </button>
            <TurnLine view={view} freeDaily={turn.freeDaily} quiet className="-mt-2 justify-center" />
            {ask.data && wasPaid ? <GemUsed cost={ask.variables.acceptedCost ?? cost} balance={ask.data.balance ?? 0} className="-mt-2 text-center" /> : null}
          </div>
        ) : null}
      </dialog>
      {turn.dialog}
    </>
  );
}
