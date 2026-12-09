'use client';

import { useCallback, useRef, useState } from 'react';
import { useTranslations } from 'next-intl';
import { JrFrame, type JrPhase } from '@/features/activities/jr/JrFrame';
import { importProject, type JrState } from '@/features/activities/jr/jrProject';
import { ApiError, apiBytes } from '@/shared/api/http';

/**
 * Chơi một dự án Sân khấu Bé chỉ để xem (phòng trưng bày, dự án tự do; J2): cùng khung cách ly của bài (`JrFrame`, chế độ `look`: vào thẳng màn chơi, không sửa, không nút nhà),
 * nạp file "moov-jr v1" từ `fileUrl` (api `/file` của học sinh hay của giáo viên). Em bấm cờ xanh trong khung; không có gì được lưu lại (chế độ `look` không gọi `onChanged`, trang này không PUT gì).
 */
export function JrViewer({ fileUrl }: { fileUrl: string }) {
  const t = useTranslations('showcase.stage');
  const [phase, setPhase] = useState<JrPhase>('loading');
  const [reason, setReason] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const reasonRef = useRef<string | null>(null);

  const load = useCallback(
    async (cancelled: () => boolean): Promise<JrState | null> => {
      reasonRef.current = null;
      try {
        const { data } = await apiBytes(fileUrl);
        if (cancelled()) return null;
        const state = importProject(data);
        if (!state) throw new Error('JR_PROJECT_UNREADABLE');
        return state;
      } catch (error) {
        reasonRef.current = error instanceof ApiError ? error.code : null;
        throw error;
      }
    },
    [fileUrl],
  );

  const onPhase = (next: JrPhase) => {
    setPhase(next);
    setReason(next === 'failed' ? reasonRef.current : null);
  };

  return (
    <section aria-label={t('stage')} className="flex flex-col gap-2">
      {/* `key`: đổi file (sang mục khác) thì dựng lại khung; JrFrame giữ `load` qua ref nên không tự nạp lại khi chỉ `load` đổi. */}
      <JrFrame key={fileUrl} mode="look" load={load} reloadKey={attempt} onPhase={onPhase} />
      <div role="status" aria-live="polite" className="flex flex-wrap items-center gap-3 text-sm">
        {phase === 'failed' ? (
          <>
            <span className="text-negative">{reason === 'SHOWCASE_OFF' ? t('off') : t('failed')}</span>
            <button type="button" onClick={() => setAttempt((n) => n + 1)} className="min-h-11 rounded-lg border border-control px-3 font-semibold hover:bg-raised">
              {t('retry')}
            </button>
          </>
        ) : null}
      </div>
    </section>
  );
}
