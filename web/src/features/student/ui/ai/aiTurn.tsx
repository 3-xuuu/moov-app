'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { SparklesIcon } from '@/features/activities/story/icons';
import { isApiError } from '@/shared/api/http';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useStudentMe } from '../useStudentMe';
import { useAiStatus } from './ai';
import { AiTurnDialog, type TurnPrompt } from './AiTurnDialog';
import { agreedCost, dayOf, turnView, type Reason, type TurnSpec, type TurnView } from './turnRules';

/** Lượt đã qua cổng: `acceptedCost` chỉ có khi em đồng ý dùng Kim cương, gửi đúng con số đang ghi trên nút. */
export type Turn = { acceptedCost?: number };
type Ask = Omit<TurnPrompt, 'kind' | 'answer'> & { trigger: HTMLElement | null };

const focused = () => (document.activeElement instanceof HTMLElement ? document.activeElement : null);

/**
 * Chỗ DUY NHẤT quyết định một lượt AI của em: nút có ghi giá không (`view`), có phải hỏi trước khi dùng Kim cương không (`confirm`), và khi api báo 402 `AI_NEEDS_PAYMENT` thì hỏi rồi gửi lại (`send`).
 * `run` là `confirm` rồi `send`; đọc to tách hai bước vì phải hỏi TRƯỚC khi bật micro. Nơi dùng vẽ `dialog`, và `call` phải dùng lại cùng `requestId` (cùng bản ghi) khi bị gọi lần nữa.
 * Lỗi khác 402 không ném ra: nó nằm ở trạng thái mutation của nơi gọi.
 */
export function useAiTurn() {
  const status = useAiStatus().data;
  const studentId = useStudentMe().data?.student?.id;
  const t = useTranslations('student.ai.turn');
  const errorText = useErrorMessage();
  const [prompt, setPrompt] = useState<TurnPrompt | null>(null);
  const consentKey = `moov.aiPay.${studentId ?? ''}`;

  const view = (spec: TurnSpec): TurnView => turnView(spec, status);

  const open = (kind: TurnPrompt['kind'], { trigger, ...ask }: Ask) =>
    new Promise<boolean>((resolve) =>
      setPrompt({
        ...ask,
        kind,
        answer: (agreed) => {
          setPrompt(null);
          resolve(agreed);
          // Nút có thể vừa bị khoá lúc đang gửi nên trình duyệt không tự trả focus được.
          requestAnimationFrame(() => trigger?.focus());
        },
      }),
    );

  /** `again`: api vừa đòi trả tiền dù app tưởng không cần, nên hỏi lại cả khi hôm nay em đã đồng ý. */
  async function agree(ask: Ask, again: boolean): Promise<boolean> {
    if (ask.balance < ask.cost) {
      await open('broke', ask);
      return false;
    }
    const day = dayOf(new Date());
    let saved = 0;
    try {
      saved = agreedCost(window.localStorage.getItem(consentKey), day);
    } catch {
      // localStorage bị chặn: coi như chưa đồng ý
    }
    if (!again && saved >= ask.cost) return true;
    if (!(await open('ask', ask))) return false;
    try {
      window.localStorage.setItem(consentKey, JSON.stringify({ day, cost: Math.max(saved, ask.cost) }));
    } catch {
      // không lưu được thì lần sau hỏi lại
    }
    return true;
  }

  /** @returns null khi em không dùng (bấm "Để mai", không đủ Kim cương) */
  async function confirm(spec: TurnSpec, trigger = focused()): Promise<Turn | null> {
    const { on, price, reason } = view(spec);
    if (!on || price === null || reason === null) return {};
    const balance = 'balance' in spec ? spec.balance : (status?.balance ?? 0);
    const agreed = await agree({ what: spec.what, reason, cost: price, balance, freeDaily: status?.freeDaily ?? 0, trigger }, false);
    return agreed ? { acceptedCost: price } : null;
  }

  async function send(spec: TurnSpec, turn: Turn, call: (acceptedCost?: number) => Promise<unknown>, trigger = focused()): Promise<void> {
    try {
      await call(turn.acceptedCost);
    } catch (error) {
      if (!isApiError(error, 'AI_NEEDS_PAYMENT')) return;
      const cost = Number(error.details.cost ?? spec.cost);
      const ask: Ask = {
        what: spec.what,
        reason: (error.details.reason as Reason | undefined) ?? (spec.what === 'writing' ? 'WRITING' : spec.what === 'speaking' ? 'SPEAKING' : 'DAILY'),
        cost,
        balance: Number(error.details.balance ?? 0),
        freeDaily: Number(error.details.freeDaily ?? status?.freeDaily ?? 0),
        trigger,
      };
      if (await agree(ask, true)) await send(spec, { acceptedCost: cost }, call, trigger);
    }
  }

  async function run(spec: TurnSpec, call: (acceptedCost?: number) => Promise<unknown>): Promise<void> {
    const trigger = focused();
    const turn = await confirm(spec, trigger);
    if (turn) await send(spec, turn, call, trigger);
  }

  /** Lượt vừa gửi có dùng Kim cương không. `acceptedCost` là cái đã gửi kèm; công tắc tắt thì lượt nào có giá cũng dùng. */
  const paid = (acceptedCost: number | undefined, cost: number) => (status?.freeTurnsEnabled ? acceptedCost !== undefined : cost > 0);

  /** Câu báo lỗi của một lượt; null khi không cần báo (402 đã có hộp hỏi). Lượt miễn phí hỏng thì không nói chuyện hoàn Kim cương. */
  const failure = (error: unknown, wasPaid: boolean): string | null => {
    if (isApiError(error, 'AI_NEEDS_PAYMENT')) return null;
    if (!wasPaid && isApiError(error)) {
      const key = `free.${error.code}` as Parameters<typeof t>[0];
      if (t.has(key)) return t(key);
    }
    return errorText(error);
  };

  return { freeDaily: status?.freeDaily ?? 0, view, confirm, send, run, paid, failure, dialog: prompt ? <AiTurnDialog prompt={prompt} /> : null };
}

/**
 * Dòng số lượt dưới nút AI hay đầu màn đọc to. Luôn nằm trong trang khi công tắc bật để trình đọc màn hình được báo lúc số đổi.
 * `quiet`: hết lượt thì chỉ trình đọc màn hình nghe (nút đã ghi giá, mockup 90 khung D và F).
 */
export function TurnLine({ view, freeDaily, unit = 'turns', quiet = false, className = '' }: { view: TurnView; freeDaily: number; unit?: 'turns' | 'today' | 'writing' | 'speaking'; quiet?: boolean; className?: string }) {
  const t = useTranslations('student.ai.turn');
  if (!view.on) return null;
  const text = view.left !== null ? t(`left.${unit}`, { n: view.left }) : view.reason ? t(`reason.${view.reason}`, { n: freeDaily }) : '';
  return (
    <p role="status" data-turn-line className={!text || (quiet && view.reason) ? 'sr-only' : `flex items-center gap-1.5 text-sm font-semibold text-site-text-2 ${className}`}>
      {unit === 'today' && text ? <SparklesIcon size={18} /> : null}
      {text}
    </p>
  );
}

/** Số Kim cương vừa dùng, ghi nhỏ dưới kết quả. */
export function GemUsed({ cost, balance, className = '' }: { cost: number; balance: number; className?: string }) {
  const t = useTranslations('student.ai.turn');
  return (
    <p className={`text-sm font-semibold text-site-text-2 ${className}`}>
      {t('used', { cost, balance })} <img src="/site/icon-gem.webp" alt="" width={20} height={20} className="inline-block size-5 align-text-bottom" />
    </p>
  );
}
