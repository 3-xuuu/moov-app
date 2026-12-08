'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { tokenize, type CodeLanguage, type TokenKind } from './highlight';

const COLORS: Record<TokenKind, string> = {
  comment: 'text-muted italic',
  string: 'text-positive',
  number: 'text-warning-ink',
  keyword: 'font-semibold text-accent-ink',
  plain: '',
};

const LANGUAGES: CodeLanguage[] = ['javascript', 'python'];

/**
 * "Xem code" (L1): hiện chương trình khối của em dưới dạng JavaScript hay Python, CHỈ ĐỂ ĐỌC (mã không chạy được và không gửi đi đâu), để em thấy khối nào ứng với dòng mã nào.
 * `sources` là mã đã sinh sẵn cho từng ngôn ngữ; nguồn rỗng thì hiện câu "chưa có khối nào".
 */
export function CodeViewDialog({ title, sources, onClose }: { title: string; sources: Record<CodeLanguage, string>; onClose: () => void }) {
  const t = useTranslations('student.learn.codeView');
  const dialog = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const [language, setLanguage] = useState<CodeLanguage>('javascript');
  const [copied, setCopied] = useState(false);
  const copiedTimer = useRef<number | undefined>(undefined);
  const code = sources[language];
  const tokens = useMemo(() => tokenize(code, language), [code, language]);

  useEffect(() => {
    // Không đóng trong cleanup: React (chế độ dev) chạy effect hai lần, và `close()` bắn sự kiện `close` sau đó làm cha tắt hộp ngay khi vừa mở.
    // Gỡ phần tử khỏi DOM đã đủ để đóng hộp.
    const element = dialog.current;
    if (element && !element.open) element.showModal();
    return () => window.clearTimeout(copiedTimer.current);
  }, []);

  async function copy() {
    try {
      await navigator.clipboard.writeText(code);
      setCopied(true);
      window.clearTimeout(copiedTimer.current);
      copiedTimer.current = window.setTimeout(() => setCopied(false), 1500);
    } catch {
      // Không chép được (trình duyệt chặn): em vẫn bôi đen chọn tay được.
    }
  }

  return (
    <dialog ref={dialog} onClose={onClose} aria-labelledby={titleId} className="m-auto w-[min(92vw,640px)] rounded-2xl border border-control bg-surface p-0 text-ink backdrop:bg-black/40">
      <div className="flex max-h-[85vh] flex-col gap-3 p-4">
        <h2 id={titleId} className="text-lg font-bold">{title}</h2>
        <p className="text-sm text-muted">{t('note')}</p>
        <div role="tablist" aria-label={t('languages')} className="flex gap-1">
          {LANGUAGES.map((id) => (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={language === id}
              onClick={() => setLanguage(id)}
              className={`min-h-11 rounded-lg border-b-4 px-4 text-sm font-semibold ${language === id ? 'border-primary bg-accent-soft text-accent-ink' : 'border-transparent hover:bg-raised'}`}
            >
              {t(id)}
            </button>
          ))}
        </div>
        {code.trim() === '' ? (
          <p className="rounded-lg border border-dashed border-control p-4 text-sm text-muted">{t('empty')}</p>
        ) : (
          <pre tabIndex={0} aria-label={t(language)} className="min-h-24 overflow-auto rounded-lg border border-control bg-white p-3 font-mono text-[13px] leading-relaxed whitespace-pre">
            <code>
              {tokens.map((token, index) => (
                <span key={index} className={COLORS[token.kind]}>
                  {token.text}
                </span>
              ))}
            </code>
          </pre>
        )}
        <div className="flex flex-wrap justify-end gap-2">
          <button type="button" disabled={code.trim() === ''} onClick={() => void copy()} className="min-h-11 rounded-lg border border-control bg-surface px-4 text-sm font-semibold hover:bg-raised disabled:opacity-50">
            {copied ? t('copied') : t('copy')}
          </button>
          <button type="button" onClick={() => dialog.current?.close()} className="min-h-11 rounded-lg bg-primary px-4 text-sm font-semibold text-on-primary">
            {t('close')}
          </button>
        </div>
      </div>
    </dialog>
  );
}
