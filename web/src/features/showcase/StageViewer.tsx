'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { StageLicense } from '@/features/activities/stage/StageLicense';
import { connectStage, stageUrl, type StageHost } from '@/features/activities/stage/stageHost';
import { ApiError, apiBytes } from '@/shared/api/http';

/**
 * Chạy một dự án Sân khấu Khối chỉ để xem (phòng trưng bày, G2): cùng trình chạy cách ly của Sân khấu Khối (`stageHost`, iframe `sandbox="allow-scripts"`),
 * chế độ `run` (không sửa được), nạp file từ `fileUrl` (api `/file` của học sinh hay của giáo viên). Em bấm cờ xanh để chạy; không có gì được lưu lại.
 */
export function StageViewer({ fileUrl }: { fileUrl: string }) {
  const t = useTranslations('showcase.stage');
  const locale = useLocale();
  const frame = useRef<HTMLIFrameElement>(null);
  const host = useRef<StageHost | null>(null);
  const [phase, setPhase] = useState<'loading' | 'ready' | 'failed'>('loading');
  const [reason, setReason] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const element = frame.current;
    if (!element) return;
    let cancelled = false;
    setPhase('loading');
    setReason(null);
    const connection = connectStage(element, { onChanged: () => undefined });
    (async () => {
      try {
        const [stage, file] = await Promise.all([connection.ready, apiBytes(fileUrl)]);
        if (cancelled) return;
        host.current = stage;
        await stage.load(file.data);
        if (!cancelled) setPhase('ready');
      } catch (error) {
        if (cancelled) return;
        setReason(error instanceof ApiError ? error.code : null);
        setPhase('failed');
      }
    })();
    return () => {
      cancelled = true;
      host.current = null;
      connection.destroy();
    };
  }, [fileUrl, attempt]);

  return (
    <section aria-label={t('stage')} className="flex flex-col gap-2">
      <div className="relative overflow-hidden rounded-[var(--radius-card)] border border-control bg-surface">
        {phase === 'loading' ? <div className="absolute inset-0 z-10 flex items-center justify-center bg-surface text-sm text-muted motion-safe:animate-pulse">{t('loading')}</div> : null}
        {/* sandbox="allow-scripts" KHÔNG kèm allow-same-origin: origin mờ, không cookie, không chạm được trang này. */}
        <iframe
          key={attempt}
          ref={frame}
          title={t('frameTitle')}
          src={stageUrl('run', locale)}
          sandbox="allow-scripts"
          allow=""
          referrerPolicy="no-referrer"
          className="block h-[min(70vh,520px)] min-h-[320px] w-full"
        />
      </div>
      <div role="status" aria-live="polite" className="flex flex-wrap items-center gap-3 text-sm">
        {phase === 'failed' ? (
          <>
            <span className="text-negative">{reason === 'SHOWCASE_OFF' ? t('off') : t('failed')}</span>
            <button type="button" onClick={() => setAttempt((n) => n + 1)} className="min-h-11 rounded-lg border border-control px-3 font-semibold hover:bg-raised">
              {t('retry')}
            </button>
          </>
        ) : null}
        {phase === 'ready' ? (
          <button type="button" onClick={() => host.current?.flag()} className="min-h-11 rounded-lg bg-primary px-4 font-semibold text-on-primary">
            {t('flag')}
          </button>
        ) : null}
      </div>
      <StageLicense />
    </section>
  );
}
