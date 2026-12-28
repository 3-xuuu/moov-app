'use client';

import { GemCost } from '../ai/GemCost';
import { useQueryClient } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useCallback, useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { speak, stopIf, usePlayingId } from '@/features/activities/readAloud/readAloud';
import { ApiError, apiBytes, apiRequest } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useAiStatus } from '../ai/ai';
import { AI_KEY } from '../hub/keys';
import { StopIcon, Volume2Icon } from '../hub/icons';
import { FOCUS } from '../hub/styles';
import { CloseShape } from '../review/icons';
import { choicesFor, classify, contextAround, failureOf, fallbackOf, isTarget, MAX_SPEECH, MAX_TEXT, place, ResultCache, type Mode, type Target } from './model';

/** Kết quả một lần tra, tách khỏi trạng thái giao diện (đợt 2 sẽ có "Lưu vào sổ từ"). */
export type LookupResult = components['schemas']['AiLookupView'];

type Picked = { text: string; mode: Mode; context?: string; range: Range; host: Element };
type Outcome =
  | { kind: 'loading' }
  | { kind: 'tooLong' }
  | { kind: 'done'; result: LookupResult }
  | { kind: 'pay'; cost: number; freeDaily: number }
  | { kind: 'broke' }
  | { kind: 'expired' }
  | { kind: 'cap'; dailyCap: number }
  | { kind: 'retry'; accepted?: number };

const LANG_KEY = 'moov.lookupLang';
const SCOPE = '[data-lookup-scope]';
/** Ô nhập, trình soạn mã, sân khấu khối, iframe và chỗ tự khai: không bao giờ đọc chữ ở đây. */
const EXCLUDED = 'input, textarea, select, [contenteditable], iframe, .cm-editor, .injectionDiv, [data-no-lookup]';
const SETTLE_MS = 350;
/** Api chờ AI tối đa 15 giây; quá mốc này coi như mất mạng. */
const TIMEOUT_MS = 18_000;
/** Kéo chuột quá ngần này là chọn xong; ít hơn (bấm đúp) thì chờ, vì có thể còn cú bấm thứ ba chọn cả đoạn. */
const DRAG_PX = 8;

/** Chỗ có chữ em tự gõ: vùng chọn chỉ cần đi ngang qua là không gửi (ô nhập thường không cần: trình duyệt không đưa chữ trong ô vào vùng chọn). */
const PRIVATE = '[contenteditable], iframe, .cm-editor, .injectionDiv, [data-no-lookup]';
const VOICE = 'lookup';

const cache = new ResultCache<LookupResult>(100);
/** Lượt đang chạy theo khoá cache. Đóng popup KHÔNG huỷ: api vẫn tính lượt (có khi đã trừ Kim cương), nên để nó xong rồi giữ kết quả cho lần chọn lại. */
const flights = new Map<string, Promise<LookupResult>>();
/** `requestId` của lượt chưa biết api đã nhận chưa (mất mạng, cổng lỗi): lần sau gửi lại đúng mã đó để không bị tính hai lần. */
const unanswered = new ResultCache<string>(100);

/** Ngôn ngữ em đã chọn lần trước; chưa chọn thì theo ngôn ngữ giao diện (cả sáu đều có trong `TARGETS`). */
function savedTarget(ui: string): Target {
  const fallback: Target = isTarget(ui) ? ui : 'vi';
  try {
    const saved = window.localStorage.getItem(LANG_KEY);
    return isTarget(saved) ? saved : fallback;
  } catch {
    return fallback;
  }
}

const elementOf = (node: Node | null) => (node instanceof Element ? node : (node?.parentElement ?? null));

/** Vùng đang chọn nếu tra được. Đọc `Range` trước: chữ trong ô nhập không bao giờ nằm trong Range nên mật khẩu không lọt qua đây. */
function pick(selection: Selection): (Picked & { tooLong: boolean }) | null {
  if (selection.rangeCount === 0 || selection.isCollapsed) return null;
  const range = trimEnd(selection.getRangeAt(0));
  if (range.collapsed) return null;
  const ends = [elementOf(range.startContainer), elementOf(range.endContainer)];
  const scope = ends[0]?.closest(SCOPE);
  if (!scope || ends.some((end) => !end || end.closest(EXCLUDED) || end.closest(SCOPE) !== scope)) return null;
  if ([...scope.querySelectorAll(PRIVATE)].some((element) => range.intersectsNode(element))) return null;
  const found = classify(selection.toString());
  if (!found) return null;
  return {
    ...found,
    context: found.mode === 'word' ? contextOf(range) : undefined,
    range,
    // Trong hộp thoại (xem lại bài trên điện thoại) phần ngoài bị khoá: popup phải nằm trong chính hộp thoại đó.
    host: scope.closest('dialog') ?? document.body,
  };
}

/** Bấm ba lần chọn cả đoạn: Chrome đặt điểm cuối ở đầu khối KẾ TIẾP (có khi là ô nhập). Kéo điểm cuối về hết chữ thật sự được chọn. */
function trimEnd(selected: Range): Range {
  const range = selected.cloneRange();
  if (range.endOffset !== 0 || range.startContainer === range.endContainer) return range;
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  walker.currentNode = range.endContainer;
  for (let node = walker.previousNode(); node && range.comparePoint(node, node.textContent?.length ?? 0) >= 0; node = walker.previousNode()) {
    if (node.textContent?.trim()) {
      range.setEnd(node, node.textContent.length);
      break;
    }
  }
  return range;
}

function contextOf(range: Range): string | undefined {
  let block = elementOf(range.startContainer);
  while (block?.parentElement && getComputedStyle(block).display.startsWith('inline')) block = block.parentElement;
  if (!block || block.querySelector(EXCLUDED)) return undefined;
  const before = document.createRange();
  before.selectNodeContents(block);
  before.setEnd(range.startContainer, range.startOffset);
  return contextAround(block.textContent ?? '', before.toString().length, range.toString().length);
}

const codeOf = (error: unknown) => (error instanceof ApiError ? error.code : 'NETWORK');

async function send(what: Picked, lang: Target, fallbackLanguage: Target, key: string, accepted?: number): Promise<LookupResult> {
  const requestId = unanswered.get(key) ?? crypto.randomUUID();
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const result = await apiRequest<LookupResult>('/api/student/ai/lookup', {
      method: 'POST',
      json: { requestId, text: what.text, mode: what.mode, targetLanguage: lang, fallbackLanguage, context: what.context, allowPaid: accepted !== undefined, acceptedCost: accepted },
      signal: controller.signal,
    });
    cache.set(key, result);
    unanswered.delete(key);
    return result;
  } catch (error) {
    const failure = failureOf(codeOf(error));
    if (failure.kind === 'retry' && failure.sameRequest) unanswered.set(key, requestId);
    else unanswered.delete(key);
    throw error;
  } finally {
    clearTimeout(timer);
  }
}

async function loadSpeech(text: string, language: string, onNoFree: () => void): Promise<Blob> {
  const controller = new AbortController();
  // Không huỷ sớm: api vẫn tính lượt nghe (và Moov vẫn trả tiền cho Google) dù web đã bỏ đi.
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const { data, headers } = await apiBytes('/api/student/ai/lookup/speak', { method: 'POST', json: { text, language }, signal: controller.signal });
    return new Blob([data], { type: headers.get('Content-Type') ?? 'audio/mpeg' });
  } catch (error) {
    if (codeOf(error) === 'LOOKUP_SPEECH_NO_FREE') onNoFree();
    throw error;
  } finally {
    clearTimeout(timer);
  }
}

const sameRange = (a: Range | null, b: Range) =>
  !!a && a.startContainer === b.startContainer && a.startOffset === b.startOffset && a.endContainer === b.endContainer && a.endOffset === b.endOffset;

/**
 * Bôi đen chữ trong bài học để tra từ hoặc dịch (V152). Chỉ bắt vùng chọn trong phần tử có `data-lookup-scope`; không gắn ở phòng thi và bài kiểm tra.
 * Mỗi lần tra có thể tốn lượt của em, nên chỉ gửi khi vùng chọn đã đứng yên, và không bao giờ trừ Kim cương khi em chưa bấm đồng ý.
 */
export function SelectionLookup() {
  const status = useAiStatus();
  return status.data?.lookupEnabled ? <Active /> : null;
}

function Active() {
  const t = useTranslations('student.lookup');
  const queryClient = useQueryClient();
  const [picked, setPicked] = useState<Picked | null>(null);
  // Tiếng gốc của đoạn đang chọn: lúc đổi ngôn ngữ (đang tra lại, hỏi trả, lỗi) ô chọn vẫn không mời lại tiếng đó.
  const [origin, setOrigin] = useState<{ of: Picked; source: LookupResult['sourceLanguage'] } | null>(null);
  const [outcome, setOutcome] = useState<Outcome>({ kind: 'loading' });
  const locale = useLocale();
  const [target, setTarget] = useState<Target>(() => savedTarget(locale));
  const targetRef = useRef(target);
  const popup = useRef<HTMLDivElement>(null);
  const open = useRef(false);
  const turn = useRef(0);
  const langTimer = useRef<ReturnType<typeof setTimeout>>(undefined);

  /** Bỏ kết quả của lượt trước khỏi màn hình (lượt đó vẫn chạy tiếp, xem `flights`). */
  const cancel = useCallback(() => {
    clearTimeout(langTimer.current);
    turn.current++;
  }, []);

  const close = useCallback(() => {
    if (!open.current) return;
    open.current = false;
    cancel();
    stopIf(VOICE);
    setPicked(null);
  }, [cancel]);

  /** `accepted`: giá em vừa bấm đồng ý trả; không có thì chỉ dùng lượt miễn phí. */
  const look = useCallback(
    async (what: Picked, accepted?: number) => {
      cancel();
      stopIf(VOICE);
      const mine = turn.current;
      const lang = targetRef.current;
      const fallback = fallbackOf(lang, locale);
      const key = `${what.mode}|${lang}|${fallback}|${what.text}|${what.context ?? ''}`;
      const show = (result: LookupResult) => {
        setOrigin({ of: what, source: result.sourceLanguage });
        setOutcome({ kind: 'done', result });
      };
      const known = cache.get(key);
      if (known) {
        show(known);
        return;
      }
      setOutcome({ kind: 'loading' });
      let flight = flights.get(key);
      if (!flight) {
        flight = send(what, lang, fallback, key, accepted).then((result) => {
          if (result.paid) void queryClient.invalidateQueries({ queryKey: AI_KEY });
          return result;
        });
        flights.set(key, flight);
        const landed = () => flights.delete(key);
        flight.then(landed, landed);
      }
      try {
        const result = await flight;
        if (mine === turn.current) show(result);
      } catch (error) {
        if (mine !== turn.current) return;
        const failure = failureOf(codeOf(error));
        const details = error instanceof ApiError ? error.details : {};
        if (failure.kind === 'off') {
          // Đọc lại công tắc: đang tắt thì cả tính năng gỡ xuống (`SelectionLookup`), bật lại thì dùng được ngay, khỏi tải lại trang.
          void queryClient.invalidateQueries({ queryKey: AI_KEY });
          close();
        } else if (failure.kind === 'expired') {
          setOutcome({ kind: 'expired' });
        } else if (failure.kind === 'pay') {
          // Câu hỏi trả tiền phải biết còn tổng theo mã không: đọc lại trạng thái.
          void queryClient.invalidateQueries({ queryKey: AI_KEY });
          setOutcome({ kind: 'pay', cost: Number(details.cost ?? 1), freeDaily: Number(details.freeDaily ?? 0) });
        } else if (failure.kind === 'cap') {
          setOutcome({ kind: 'cap', dailyCap: Number(details.dailyCap ?? 0) });
        } else if (failure.kind === 'broke') {
          setOutcome({ kind: 'broke' });
        } else {
          setOutcome({ kind: 'retry', accepted });
        }
      }
    },
    [cancel, close, locale, queryClient],
  );

  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    let dragging = false;
    let from = { x: 0, y: 0 };
    let inside = false; // cú chạm gần nhất nằm trong popup: vùng chọn ngoài bài có mất cũng giữ popup
    let last: Range | null = null; // vùng đã xử lý: phím hay chuột nhả sau đó không tra lại lần nữa

    const read = () => {
      clearTimeout(timer);
      const selection = document.getSelection();
      if (dragging || !selection || popup.current?.contains(selection.anchorNode)) return;
      const next = pick(selection);
      if (!next || sameRange(last, next.range)) return;
      last = next.range;
      open.current = true;
      setPicked(next);
      if (next.tooLong) {
        cancel();
        setOutcome({ kind: 'tooLong' });
      } else {
        void look(next);
      }
    };
    const settle = () => {
      clearTimeout(timer);
      timer = setTimeout(read, SETTLE_MS);
    };
    const onSelection = () => {
      if (document.getSelection()?.isCollapsed ?? true) {
        clearTimeout(timer);
        last = null;
        if (!inside && !popup.current?.contains(document.activeElement)) close();
        return;
      }
      settle();
    };
    const onDown = (event: PointerEvent) => {
      inside = !!popup.current?.contains(event.target as Node);
      if (inside) return;
      dragging = true;
      from = { x: event.clientX, y: event.clientY };
      close();
    };
    const onUp = (event: PointerEvent) => {
      if (!dragging) return;
      dragging = false;
      // Chờ một nhịp: trình duyệt chốt vùng chọn sau `pointerup`.
      if (event.type === 'pointerup' && Math.hypot(event.clientX - from.x, event.clientY - from.y) > DRAG_PX) setTimeout(read, 0);
      else settle();
    };
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || !open.current) return;
      // Chỉ đóng popup, không đóng luôn hộp thoại xem lại bài đang chứa nó.
      event.preventDefault();
      event.stopPropagation();
      close();
    };
    document.addEventListener('selectionchange', onSelection);
    document.addEventListener('pointerdown', onDown, true);
    document.addEventListener('pointerup', onUp, true);
    document.addEventListener('pointercancel', onUp, true);
    document.addEventListener('keydown', onKey, true);
    return () => {
      clearTimeout(timer);
      document.removeEventListener('selectionchange', onSelection);
      document.removeEventListener('pointerdown', onDown, true);
      document.removeEventListener('pointerup', onUp, true);
      document.removeEventListener('pointercancel', onUp, true);
      document.removeEventListener('keydown', onKey, true);
      open.current = false;
      cancel();
      stopIf(VOICE);
    };
  }, [cancel, close, look]);

  // Vị trí: tính lại khi cuộn, đổi cỡ, và khi nội dung popup cao lên.
  useLayoutEffect(() => {
    const element = popup.current;
    if (!picked || !element) return;
    const move = () => {
      const lines = [...picked.range.getClientRects()].filter((rect) => rect.width > 0 && rect.height > 0);
      if (lines.length === 0) return;
      const first = lines[0];
      const end = lines[lines.length - 1];
      if (end.bottom < 0 || first.top > window.innerHeight) {
        close();
        return;
      }
      const at = place(first, end, { width: element.offsetWidth, height: element.offsetHeight }, { width: document.documentElement.clientWidth, height: window.innerHeight }, window.matchMedia('(pointer: coarse)').matches);
      element.style.left = `${at.left}px`;
      element.style.top = `${at.top}px`;
    };
    move();
    const observer = new ResizeObserver(move);
    observer.observe(element);
    const onScroll = (event: Event) => {
      if (!element.contains(event.target as Node)) move();
    };
    window.addEventListener('scroll', onScroll, { capture: true, passive: true });
    window.addEventListener('resize', move);
    return () => {
      observer.disconnect();
      window.removeEventListener('scroll', onScroll, true);
      window.removeEventListener('resize', move);
    };
  }, [picked, close]);

  if (!picked) return null;

  const changeTarget = (next: Target) => {
    targetRef.current = next;
    setTarget(next);
    try {
      window.localStorage.setItem(LANG_KEY, next);
    } catch {
      // không lưu được thì chỉ đổi trong lần mở này
    }
    if (outcome.kind === 'tooLong') return;
    // Phím mũi tên đi qua từng ngôn ngữ: chờ em dừng lại rồi mới tra, không tốn một lượt cho mỗi nấc.
    cancel();
    setOutcome({ kind: 'loading' });
    langTimer.current = setTimeout(() => void look(picked), SETTLE_MS);
  };

  const result = outcome.kind === 'done' ? outcome.result : null;
  // Chữ vốn đã ở ngôn ngữ em chọn thì kết quả ở ngôn ngữ khác (`fallbackOf`): ô chọn hiện ngôn ngữ đang dịch sang.
  const shown = isTarget(result?.targetLanguage) ? result.targetLanguage : target;

  return createPortal(
    <div
      ref={popup}
      role="dialog"
      aria-label={t('title')}
      data-no-lookup
      className="fixed top-0 left-0 z-50 flex max-h-[50vh] w-[min(360px,calc(100vw-16px))] flex-col overflow-hidden rounded-2xl border-2 border-site-lift bg-white text-left text-site-ink shadow-[0_4px_0_var(--site-lift),0_12px_32px_rgb(0_0_0/0.18)]"
    >
      <div className="flex shrink-0 items-center gap-2 border-b-2 border-site-lift py-1.5 pr-1.5 pl-3">
        <span className="font-display text-sm font-bold">{t('title')}</span>
        <select
          aria-label={t('language')}
          value={shown}
          onChange={(event) => changeTarget(event.target.value as Target)}
          className={`ml-auto h-11 min-w-0 rounded-xl border-2 border-site-lift bg-site-paper-2 px-2 text-base font-semibold ${FOCUS}`}
        >
          {choicesFor(origin?.of === picked ? origin.source : undefined, shown).map(([code, name]) => (
            <option key={code} value={code} lang={code}>
              {name}
            </option>
          ))}
        </select>
        <button type="button" aria-label={t('close')} onClick={close} className={`grid size-11 shrink-0 touch-manipulation place-items-center rounded-full hover:bg-site-paper-2 ${FOCUS}`}>
          <CloseShape size={20} />
        </button>
      </div>
      <div aria-live="polite" className="min-h-0 overflow-y-auto overscroll-contain px-4 py-3 text-[15px] leading-relaxed">
        <Body outcome={outcome} target={shown} onPay={(cost) => void look(picked, cost)} onRetry={(accepted) => void look(picked, accepted)} />
      </div>
    </div>,
    picked.host,
  );
}

const ACTION = `mt-3 inline-flex min-h-11 touch-manipulation items-center justify-center rounded-xl px-4 font-display text-[15px] font-bold ${FOCUS}`;
const PRIMARY = `${ACTION} bg-site-navy text-white`;
const QUIET = `${ACTION} bg-site-paper-2 text-site-ink hover:bg-site-lift`;

function Body({ outcome, target, onPay, onRetry }: { outcome: Outcome; target: Target; onPay: (cost: number) => void; onRetry: (accepted?: number) => void }) {
  const t = useTranslations('student.lookup');
  const poolEmpty = useAiStatus().data?.freePoolLeft === 0;
  switch (outcome.kind) {
    case 'loading':
      return (
        <div>
          <p className="text-site-muted">{t('loading')}</p>
          <div aria-hidden="true" className="mt-2 space-y-2 motion-safe:animate-pulse">
            <div className="h-5 w-2/5 rounded bg-site-lift" />
            <div className="h-4 w-4/5 rounded bg-site-lift" />
          </div>
        </div>
      );
    case 'tooLong':
      return <p>{t('tooLong', { max: MAX_TEXT })}</p>;
    case 'pay':
      return (
        <div>
          <p>{poolEmpty ? t('poolUsed') : t('freeUsed', { count: outcome.freeDaily })}</p>
          <button type="button" onClick={() => onPay(outcome.cost)} className={PRIMARY}>
            <GemCost label={t('payAndLook')} cost={outcome.cost} />
          </button>
        </div>
      );
    case 'broke':
      return <p>{t('noCredit')}</p>;
    case 'expired':
      return <p>{t('expired')}</p>;
    case 'cap':
      return <p>{t('dailyCap', { count: outcome.dailyCap })}</p>;
    case 'retry':
      return (
        <div>
          <p>{t('failed')}</p>
          <button type="button" onClick={() => onRetry(outcome.accepted)} className={PRIMARY}>
            {t('retry')}
          </button>
        </div>
      );
    case 'done':
      return <Result key={outcome.result.requestId} result={outcome.result} target={target} />;
  }
}

type Pos = 'noun' | 'verb' | 'adjective' | 'adverb' | 'pronoun' | 'preposition' | 'conjunction' | 'interjection' | 'determiner' | 'numeral' | 'particle' | 'classifier' | 'phrase';

function Result({ result, target }: { result: LookupResult; target: Target }) {
  const t = useTranslations('student.lookup');
  const locale = useLocale();
  const nameOf = (code: string) => {
    try {
      return new Intl.DisplayNames([locale], { type: 'language' }).of(code) ?? code;
    } catch {
      return code;
    }
  };
  const source = result.sourceLanguage ?? 'und';
  const sourceLang = source === 'und' ? undefined : source;

  if (result.kind === 'same_language') return <p>{t('sameLanguage', { language: nameOf(target) })}</p>;

  const word = result.word;
  if (word) {
    const label = (pos?: string | null) => (pos ? t(`pos.${pos as Pos}`) : null);
    const senses = (word.senses ?? []).map((sense) => ({ label: label(sense.partOfSpeech), meanings: (sense.meanings ?? []).join(', ') }));
    const under = [word.phonetic, senses[0]?.label].filter(Boolean).join(' · ');
    return (
      <div>
        <Heading>
          <span lang={sourceLang} className="font-display text-xl font-bold break-words">
            {word.headword}
          </span>
          <Listen text={word.headword ?? ''} lang={source} />
        </Heading>
        {under ? <p className="text-site-muted">{under}</p> : null}
        <ul className="mt-2 space-y-1">
          {senses.map((sense, i) => (
            <li key={i}>
              {sense.label ? <strong className="font-bold">{sense.label}: </strong> : null}
              <span lang={target}>{sense.meanings}</span>
            </li>
          ))}
        </ul>
        {word.examples?.length ? (
          <ul className="mt-3 space-y-2 border-l-4 border-site-lift pl-3">
            {word.examples.map((example, i) => (
              <li key={i}>
                <span lang={sourceLang}>{example.text}</span>
                <span lang={target} className="block text-site-muted italic">
                  {example.translation}
                </span>
              </li>
            ))}
          </ul>
        ) : null}
        <Copy text={[word.headword, ...senses.map((sense) => (sense.label ? `${sense.label}: ${sense.meanings}` : sense.meanings))].join('\n')} />
      </div>
    );
  }

  return (
    <div>
      <Heading>
        <span className="text-[13px] font-semibold text-site-muted">{sourceLang ? t('original', { language: nameOf(source) }) : t('originalUnknown')}</span>
        <Listen text={result.text ?? ''} lang={source} />
      </Heading>
      <Original text={result.text ?? ''} lang={sourceLang} />
      <p className="mt-3 text-[13px] font-semibold text-site-muted">{t('translation', { language: nameOf(target) })}</p>
      <p lang={target} className="font-semibold break-words whitespace-pre-wrap">
        {result.translation}
      </p>
      <Copy text={result.translation ?? ''} />
    </div>
  );
}

function Heading({ children }: { children: ReactNode }) {
  return <div className="flex min-h-11 items-center justify-between gap-2">{children}</div>;
}

/** Chữ gốc rút gọn 3 dòng; nút chỉ có khi chữ đủ dài để bị cắt. */
function Original({ text, lang }: { text: string; lang?: string }) {
  const t = useTranslations('student.lookup');
  const [full, setFull] = useState(false);
  const long = text.length > 120 || text.split('\n').length > 3;
  return (
    <>
      <p lang={lang} className={`break-words whitespace-pre-wrap ${long && !full ? 'line-clamp-3' : ''}`}>
        {text}
      </p>
      {long ? (
        <button type="button" aria-expanded={full} onClick={() => setFull(!full)} className={`min-h-11 touch-manipulation font-semibold text-site-navy underline ${FOCUS}`}>
          {full ? t('less') : t('more')}
        </button>
      ) : null}
    </>
  );
}

/** Nghe bằng giọng Google của server, lỗi thì báo. Đoạn dài hay ngôn ngữ server không đọc thì không hiện nút. Dùng bộ phát chung nên đoạn đang đọc của bài dừng lại. */
function Listen({ text, lang }: { text: string; lang: string }) {
  const t = useTranslations('student.lookup');
  const [failed, setFailed] = useState<'listenFailed' | 'listenNoFree' | null>(null);
  const playing = usePlayingId() === VOICE;
  if (!text || !isTarget(lang) || text.length > MAX_SPEECH) return null;
  const listen = () => {
    setFailed(null);
    let noFree = false;
    void speak({ id: VOICE, audio: { key: `lookup|${lang}|${text}`, load: () => loadSpeech(text, lang, () => (noFree = true)) }, onSilent: () => setFailed(noFree ? 'listenNoFree' : 'listenFailed') });
  };
  return (
    <span className="flex shrink-0 items-center gap-2">
      {failed ? <span role="status" className="text-[13px] text-site-muted">{t(failed)}</span> : null}
      <button
        type="button"
        aria-label={t('listen')}
        aria-pressed={playing}
        onClick={() => (playing ? stopIf(VOICE) : listen())}
        className={`grid size-11 shrink-0 touch-manipulation place-items-center rounded-full bg-site-cyan-soft text-site-cyan-ink hover:bg-site-lift ${FOCUS}`}
      >
        {playing ? <StopIcon size={20} /> : <Volume2Icon size={20} />}
      </button>
    </span>
  );
}

function Copy({ text }: { text: string }) {
  const t = useTranslations('student.lookup');
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => setCopied(false), 2_000);
    return () => clearTimeout(timer);
  }, [copied]);
  if (typeof navigator === 'undefined' || !navigator.clipboard) return null;
  return (
    <button type="button" onClick={() => void navigator.clipboard.writeText(text).then(() => setCopied(true), () => {})} className={QUIET}>
      {copied ? t('copied') : t('copy')}
    </button>
  );
}
