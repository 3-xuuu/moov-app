'use client';

import { useTranslations } from 'next-intl';
import { useCallback, useRef, useState } from 'react';
import { api } from '@/shared/api/http';

/** Một tiêu chí của bài dự án theo bản ĐÃ LƯU (gợi ý tất định, Nhóm 10 H1): api chấm `facts` của file vừa lưu, không ghi lần nộp. */
export type ProjectCheck = { kind: string; name: string; ok: boolean };

/**
 * Tiêu chí theo bản đã lưu gần nhất của em (Sân khấu Khối, Sân khấu Bé). Player gọi `refresh` mỗi khi nạp dự án từ máy chủ (mở bài, thử lại, lấy bản mới sau xung đột:
 * bản đó có thể do tab hay máy khác lưu) và `report` với `checks` của phản hồi `PUT` sau mỗi lần lưu. Chỉ kết quả của lượt gọi sau cùng được dùng (một lượt đọc chậm không đè
 * kết quả của lần lưu mới hơn). Sau khi nộp, phản hồi chấm (`feedback.appChecks`) được ưu tiên ở nơi gọi.
 */
export function useSavedChecks(): { checks: ProjectCheck[] | null; report: (checks: ProjectCheck[] | undefined) => void; refresh: (base: string) => void } {
  const [checks, setChecks] = useState<ProjectCheck[] | null>(null);
  const seq = useRef(0);
  const apply = useCallback((next: ProjectCheck[] | undefined) => setChecks(next && next.length > 0 ? next : null), []);
  const report = useCallback(
    (next: ProjectCheck[] | undefined) => {
      seq.current += 1;
      apply(next);
    },
    [apply],
  );
  const refresh = useCallback(
    (base: string) => {
      seq.current += 1;
      const mine = seq.current;
      api
        .get<{ checks?: ProjectCheck[] }>(`${base}/project`)
        .then((meta) => {
          if (seq.current === mine) apply(meta.checks);
        })
        .catch(() => undefined);
    },
    [apply],
  );
  return { checks, report, refresh };
}

/** Một dòng dưới danh sách tiêu chí khi các dấu ✓ ✗ đến từ bản đã lưu (chưa nộp): còn thiếu bao nhiêu, hay đã đủ để nộp. */
export function SavedChecksNote({ checks }: { checks: ProjectCheck[] }) {
  const t = useTranslations('student.learn.projectChecks');
  const missing = checks.filter((check) => !check.ok).length;
  return (
    <p role="status" className="mt-2 text-sm text-muted">
      {missing === 0 ? t('allMet') : t('missing', { n: missing })}
    </p>
  );
}
