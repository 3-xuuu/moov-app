'use client';

import { useSyncExternalStore, type ReactNode } from 'react';
import { useOfflineStudentId } from '@/features/student/offline/useOfflineStudent';
import { useAiStatus } from '@/features/student/ui/ai/ai';
import type { Guide } from '../types';
import { GuideCard } from './GuideCard';
import { guideKey, isGuideSeen, markGuideSeen, subscribeGuideSeen, type GuideKind } from './guide';
import { HintLadder, type AiRung } from './HintLadder';

/**
 * Cổng Bí kíp của bài thực hành (BLOCK_JR, BLOCK_STAGE, APP_BUILDER, CODE_GRID): bài có `guide` và em chưa xem trong phiên thì hiện thẻ "Bí kíp" TRƯỚC, bấm "Bắt đầu làm" mới vào bài
 * (`children`); đã xem rồi thì vào thẳng (nhớ theo bài, `guide.ts`). Bài không có `guide` (hay loại khác) đi thẳng vào `children` như cũ.
 */
export function GuideGate({ courseId, activityId, guide, kind, children }: { courseId: string; activityId: string; guide: Guide | undefined; kind: GuideKind | null; children: ReactNode }) {
  const studentId = useOfflineStudentId();
  const key = guideKey(courseId, activityId, studentId);
  const seen = useSyncExternalStore(subscribeGuideSeen, () => isGuideSeen(key), () => false);
  if (!guide || !kind || seen) return <>{children}</>;
  return <GuideCard guide={guide} kind={kind} id={activityId} onStart={() => markGuideSeen(key)} />;
}

/**
 * Nút "Gợi ý" trong lúc làm bài có Bí kíp. Bậc AI chỉ có khi giáo viên bật gợi ý cho bài (`hintAvailable`), AI bật và phụ huynh cho dùng (cùng điều kiện với `HintPanel`); đã nộp sai thì khung
 * gợi ý AI đang hiện dưới phần kết quả (`wrong`).
 */
export function ProjectHint({ guide, kind, id, hintAvailable, wrong }: { guide: Guide; kind: GuideKind; id: string; hintAvailable: boolean; wrong: boolean }) {
  const status = useAiStatus();
  const aiOn = hintAvailable && !!status.data?.hintEnabled && !!status.data.parentAllowed;
  const ai: AiRung = !aiOn ? 'off' : wrong ? 'after' : 'before';
  return <HintLadder guide={guide} kind={kind} id={id} ai={ai} />;
}
