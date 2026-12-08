'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { ApiError, api } from '@/shared/api/http';
import type { Asset } from '@/features/workshop/Designer';
import type { Project } from '@/features/workshop/model';
import { RunnerView } from '@/features/workshop/RunnerView';
import { loadAssets, type RunView } from '@/features/workshop/publish/PublishedAppScreen';

type State = { phase: 'loading' } | { phase: 'ready'; project: Project; assets: Asset[] } | { phase: 'error'; code: string };

/**
 * Chạy một mục APP của phòng trưng bày bằng chính `RunnerView` của Xưởng App (cùng dạng `AppRunView` với app đã cài). `runUrl` là `/run` của học sinh hay của giáo viên;
 * ảnh và âm thanh tải bằng fetch rồi dùng blob URL (giống `PublishedAppScreen`). `storage` đặt riêng theo mục để TinyDB của tác phẩm không lẫn với app khác.
 */
export function AppViewer({ runUrl, storage }: { runUrl: string; storage: string }) {
  const t = useTranslations('showcase.app');
  const [state, setState] = useState<State>({ phase: 'loading' });
  const [attempt, setAttempt] = useState(0);
  const urls = useRef<string[]>([]);

  useEffect(() => {
    let cancelled = false;
    const release = () => {
      for (const url of urls.current) URL.revokeObjectURL(url);
      urls.current = [];
    };
    void (async () => {
      try {
        const view = await api.get<RunView>(runUrl);
        const assets = await loadAssets(view);
        const blobs = assets.flatMap((asset) => (asset.url ? [asset.url] : []));
        if (cancelled) {
          for (const url of blobs) URL.revokeObjectURL(url);
          return;
        }
        release();
        urls.current = blobs;
        setState({ phase: 'ready', project: { design: view.design, blocks: view.blocks }, assets });
      } catch (error) {
        if (!cancelled) setState({ phase: 'error', code: error instanceof ApiError ? error.code : 'NETWORK' });
      }
    })();
    return () => {
      cancelled = true;
      release();
    };
  }, [runUrl, attempt]);

  if (state.phase === 'loading') return <div className="mx-auto h-[60vh] max-w-sm animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none" aria-busy="true" />;
  if (state.phase === 'error') {
    return (
      <div role="alert" className="mx-auto flex max-w-sm flex-col items-center gap-3 text-center">
        <p className="text-negative">{state.code === 'SHOWCASE_OFF' ? t('off') : t('failed')}</p>
        <button type="button" onClick={() => { setState({ phase: 'loading' }); setAttempt((n) => n + 1); }} className="min-h-11 rounded-lg border border-control px-4 font-semibold hover:bg-raised">
          {t('retry')}
        </button>
      </div>
    );
  }
  return (
    <div className="mx-auto w-full max-w-sm">
      <RunnerView project={state.project} assets={state.assets} storage={storage} />
    </div>
  );
}
