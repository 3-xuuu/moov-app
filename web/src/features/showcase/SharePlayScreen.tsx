'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useEffect, useState } from 'react';
import { ApiError, api } from '@/shared/api/http';
import { isKind, type ShowcaseKind } from './kinds';
import { ShowcasePreview } from './ShowcasePreview';

type Meta = { kind: string; title: string; expiresAt: string };
type State = { phase: 'loading' } | { phase: 'ready'; kind: ShowcaseKind; title: string; expiresAt: Date } | { phase: 'gone' } | { phase: 'error' };

/**
 * Chạy thử sản phẩm của con từ link trong email (K7b): CHỈ CHƠI, không có nút lưu, nộp hay sửa. Hỏi `meta` trước để biết loại và tên bài, rồi phát bằng đúng bộ phát của phòng trưng bày
 * (`ShowcasePreview`: Xưởng App chạy bằng `RunnerView`, Sân khấu Khối và Sân khấu Bé chạy chỉ xem). 404 là mọi lý do không mở được (hết hạn, thu hồi, sai host): cùng một lời nhắn.
 */
export function SharePlayScreen({ token }: { token: string }) {
  const t = useTranslations('sharePlay');
  const format = useFormatter();
  const [state, setState] = useState<State>({ phase: 'loading' });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let cancelled = false;
    void api
      .get<Meta>(`/api/public/project-shares/${encodeURIComponent(token)}`)
      .then((meta) => {
        if (cancelled) return;
        setState(isKind(meta.kind) ? { phase: 'ready', kind: meta.kind, title: meta.title, expiresAt: new Date(meta.expiresAt) } : { phase: 'error' });
      })
      .catch((error: unknown) => {
        if (!cancelled) setState(error instanceof ApiError && error.status === 404 ? { phase: 'gone' } : { phase: 'error' });
      });
    return () => {
      cancelled = true;
    };
  }, [token, attempt]);

  if (state.phase === 'loading') return <div className="mx-auto mt-8 h-[60vh] max-w-3xl animate-pulse rounded-2xl bg-site-paper-2 motion-reduce:animate-none" aria-busy="true" />;
  if (state.phase === 'gone') {
    return (
      <main className="mx-auto max-w-xl px-4 py-16">
        <h1 className="font-display text-2xl font-bold text-site-ink">{t('goneTitle')}</h1>
        <p role="status" className="mt-3 text-lg text-site-text-2">{t('gone')}</p>
      </main>
    );
  }
  if (state.phase === 'error') {
    return (
      <main className="mx-auto max-w-xl px-4 py-16">
        <p role="alert" className="text-lg text-site-ink">{t('failed')}</p>
        <button type="button" onClick={() => { setState({ phase: 'loading' }); setAttempt((n) => n + 1); }} className="mt-4 h-12 rounded-xl border-2 border-site-lift bg-white px-5 font-display font-bold text-site-ink">{t('retry')}</button>
      </main>
    );
  }
  return (
    <main className="mx-auto flex min-h-dvh max-w-3xl flex-col gap-3 px-3 py-4">
      <header>
        <h1 className="font-display text-xl font-bold text-site-ink">{state.title || t('title')}</h1>
        <p className="text-sm text-site-muted">{t('note', { date: format.dateTime(state.expiresAt, { dateStyle: 'long' }) })}</p>
      </header>
      <ShowcasePreview kind={state.kind} base={`/api/public/project-shares/${encodeURIComponent(token)}`} storage={`share:${token}`} />
    </main>
  );
}
