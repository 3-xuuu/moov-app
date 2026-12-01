'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useId, useLayoutEffect, useRef, useState, type ChangeEvent, type CompositionEvent, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { CODE_LENGTH, cleanCode, groupCode } from '@/shared/passCode';
import { centerUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { ArrowRightIcon, InfoIcon, ScanIcon } from './icons';

/**
 * Ô Pass Code ở màn đầu trang chủ (`.pc-card` của V0-07, `.m-pc` của V0-08). Api cho biết mã thuộc trung tâm nào, rồi
 * trang chuyển sang `<slug>.app.moovpark.com/activate?code=...`: học sinh đăng nhập và kích hoạt ở app của trung tâm,
 * không có tài khoản nào ở app.moovpark.com. Nút "Quét QR" chỉ hướng dẫn dùng camera điện thoại: QR trên thẻ đã là link
 * thẳng tới app trung tâm, nên không cần trình quét trong trang.
 */
export function PassCodeCard() {
  const t = useTranslations('site.home');
  const origin = useOrigin();
  const [code, setCode] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const [qrOpen, setQrOpen] = useState(false);
  const inputId = useId();
  const helpId = useId();
  const errorId = useId();
  const qrId = useId();
  const input = useRef<HTMLInputElement>(null);
  // Vị trí con trỏ tính theo số ký tự mã đứng trước nó (gạch không tính): gạch do ô tự chèn nên chỉ số trong chuỗi hiển thị đổi theo.
  const caret = useRef<number | null>(null);
  const [tick, setTick] = useState(0);
  // Bộ gõ đang soạn chữ (Telex/VNI trên máy tính, bàn phím điện thoại như Gboard, Laban Key): chữ còn gạch chân chưa chốt.
  // Lúc đó ô hiện nguyên chữ đang gõ (`draft`); viết hoa và chèn gạch giữa chừng làm bộ gõ mất trạng thái và nuốt phím.
  // Chỉ chuẩn hoá khi bộ gõ chốt chữ (compositionend).
  const composing = useRef(false);
  const [draft, setDraft] = useState<string | null>(null);

  // Quay lại bằng nút Back: trình duyệt khôi phục trang từ bộ nhớ đệm với `pending` còn true, nút Vào học ngay sẽ kẹt.
  useEffect(() => {
    const reset = (event: PageTransitionEvent) => {
      if (event.persisted) setPending(false);
    };
    window.addEventListener('pageshow', reset);
    return () => window.removeEventListener('pageshow', reset);
  }, []);

  useLayoutEffect(() => {
    const el = input.current;
    if (caret.current === null || !el) return;
    const text = groupCode(code);
    let left = caret.current;
    let at = 0;
    while (at < text.length && left > 0) {
      if (text[at] !== '-') left -= 1;
      at += 1;
    }
    el.setSelectionRange(at, at);
    caret.current = null;
  }, [code, tick]);

  /** Chuẩn hoá chữ trong ô thành mã (bỏ ký tự lạ, viết hoa, tối đa 16 ký tự) và giữ con trỏ ở đúng chỗ. */
  function apply(typed: string, position: number, deleteBackward: boolean) {
    let next = cleanCode(typed);
    let before = cleanCode(typed.slice(0, position)).length;
    // Backspace ngay sau một dấu gạch chỉ xoá gạch: ô sẽ chèn lại gạch nên phím như "chết". Xoá luôn ký tự đứng trước gạch.
    if (next === code && before > 0 && deleteBackward) {
      next = code.slice(0, before - 1) + code.slice(before);
      before -= 1;
    }
    caret.current = before;
    setDraft(null);
    setCode(next);
    setTick((value) => value + 1);
    if (error) setError(null);
  }

  function change(event: ChangeEvent<HTMLInputElement>) {
    const typed = event.target.value;
    const native = event.nativeEvent;
    if (composing.current || (native instanceof InputEvent && native.isComposing)) {
      setDraft(typed);
      return;
    }
    apply(typed, event.target.selectionStart ?? typed.length, native instanceof InputEvent && native.inputType === 'deleteContentBackward');
  }

  // Chrome bắn compositionend sau lần input cuối, Safari bắn trước: chuẩn hoá ở đây cho cả hai; lần input đến sau (nếu
  // có) chạy lại `apply` trên cùng chữ nên kết quả không đổi.
  function compositionEnd(event: CompositionEvent<HTMLInputElement>) {
    composing.current = false;
    const typed = event.currentTarget.value;
    apply(typed, event.currentTarget.selectionStart ?? typed.length, false);
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (code.length !== CODE_LENGTH) {
      setError(t('pcIncomplete'));
      return;
    }
    setPending(true);
    setError(null);
    try {
      const { slug, origin: appOrigin } = await api.post<components['schemas']['LookupResult']>('/api/public/codes/lookup', { code });
      if (!slug) throw new Error('lookup without slug');
      // Tên miền riêng đã xác minh của trung tâm (C5) nếu có, không thì subdomain dựng từ origin đang mở.
      const activate = `/activate?code=${groupCode(code)}`;
      window.location.assign(appOrigin ? `${appOrigin}${activate}` : centerUrl(origin ?? window.location.origin, slug, activate));
    } catch (err) {
      setPending(false);
      if (isApiError(err, 'CODE_INVALID') || isApiError(err, 'VALIDATION_FAILED')) setError(t('pcInvalid'));
      else if (isApiError(err, 'RATE_LIMITED')) setError(t('pcLimited'));
      else setError(t('pcError'));
    }
  }

  return (
    <form id="pass-code" onSubmit={submit} noValidate className="mt-5 w-full scroll-mt-28 max-w-[600px] rounded-[22px] bg-white p-4 text-site-text shadow-[0_8px_0_rgba(0,0,0,0.25)] md:mt-[26px] md:rounded-[26px] md:p-5 md:shadow-[0_12px_0_rgba(0,0,0,0.25)]">
      <div className="mb-2.5 flex justify-between gap-3 font-display text-xs leading-none font-bold text-site-text-2 md:text-[13px]">
        <label htmlFor={inputId}>
          <span className="md:hidden">{t('pcLabelShort')}</span>
          <span className="hidden md:inline">{t('pcLabel')}</span>
        </label>
        <span aria-hidden="true" className="font-body font-medium text-site-muted">
          <span className="md:hidden">{t('pcHintShort')}</span>
          <span className="hidden md:inline">{t('pcHint')}</span>
        </span>
      </div>
      <div className="flex gap-2.5 md:gap-3">
        <input
          id={inputId}
          name="code"
          ref={input}
          value={draft ?? groupCode(code)}
          onChange={change}
          onCompositionStart={() => {
            composing.current = true;
          }}
          onCompositionEnd={compositionEnd}
          placeholder="XXXX-XXXX-XXXX-XXXX"
          autoComplete="off"
          autoCapitalize="characters"
          autoCorrect="off"
          spellCheck={false}
          enterKeyHint="go"
          aria-invalid={error ? true : undefined}
          aria-describedby={`${error ? errorId : ''} ${helpId}`.trim()}
          className="h-[60px] w-full min-w-0 flex-1 rounded-[14px] border-[3px] border-site-navy px-3 font-display text-base font-extrabold tracking-[0.02em] min-[400px]:text-[19px] min-[400px]:tracking-[0.03em] text-site-text shadow-[0_0_0_5px_rgba(47,111,224,0.14)] outline-none placeholder:text-[#b9c3d6] focus:border-site-orange focus-visible:shadow-[0_0_0_5px_rgba(245,132,64,0.25)] aria-[invalid=true]:border-[#c62828] md:h-[78px] md:rounded-[18px] md:px-5 md:text-[26px]"
        />
        <button
          type="button"
          aria-expanded={qrOpen}
          aria-controls={qrId}
          onClick={() => setQrOpen((open) => !open)}
          className="flex size-[60px] shrink-0 flex-col items-center justify-center gap-1 rounded-[14px] bg-site-night font-display text-[11px] leading-none font-bold text-white shadow-[0_5px_0_#050f26] focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy active:translate-y-0.5 md:size-[78px] md:rounded-[18px]"
        >
          <ScanIcon size={24} className="md:size-[30px]" />
          <span className="md:hidden">{t('pcQrShort')}</span>
          <span className="hidden md:inline">{t('pcQr')}</span>
        </button>
      </div>
      <p id={qrId} hidden={!qrOpen} className="mt-3 rounded-xl bg-site-paper-2 px-3.5 py-3 text-sm leading-[1.5] text-site-text-2">
        {t('pcQrHelp')}
      </p>
      {error ? (
        <p id={errorId} role="alert" className="mt-3 text-sm leading-[1.5] font-semibold text-[#b42318]">
          {error}
        </p>
      ) : null}
      <button
        type="submit"
        disabled={pending}
        className="mt-3.5 flex h-[60px] w-full items-center justify-center gap-2.5 rounded-[18px] bg-site-orange font-display text-[19px] font-extrabold text-site-night shadow-[0_4px_0_var(--site-orange-edge)] transition-transform duration-150 hover:-translate-y-px focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy active:translate-y-1 active:shadow-[0_0_0_var(--site-orange-edge)] disabled:cursor-wait disabled:opacity-80 md:mt-4 md:h-16 md:text-[21px]"
      >
        {t('pcSubmit')}
        <ArrowRightIcon size={22} stroke={3} />
      </button>
      <p id={helpId} className="mt-3.5 hidden gap-2 text-[13.5px] leading-[1.5] text-site-muted md:flex">
        <InfoIcon className="mt-0.5 shrink-0" />
        <span>{t('pcHelp')}</span>
      </p>
    </form>
  );
}
