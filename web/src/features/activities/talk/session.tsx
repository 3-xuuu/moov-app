'use client';

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import type { AiPronunciation } from '@/features/student/ui/ai/ai';
import type { Room } from './parts';

/** Một bản ghi giữ trong bộ nhớ trình duyệt (`blob:`): rời bài là mất. */
export type Take = { url: string; seconds: number };
export type ReadTake = { result: AiPronunciation; take: Take };

type SpeakingSession = {
  room: Room;
  /** Câu nói tự do: theo id bài. */
  talks: Record<string, Take>;
  /** Câu đọc to đã chấm: theo id bài rồi id câu. */
  reads: Record<string, Record<string, ReadTake>>;
  saveTalk: (activityId: string, blob: Blob, seconds: number) => void;
  saveRead: (activityId: string, sentenceId: string, result: AiPronunciation, blob: Blob, seconds: number) => void;
  /** Câu nói tự do đang ghi âm (thanh trên hiện "Đang ghi âm" ở điện thoại). */
  recording: boolean;
  setRecording: (recording: boolean) => void;
  /** Sang bài khác; kèm id câu đọc to thì câu đó được chọn sẵn (`focus`). */
  goTo: (index: number, sentenceId?: string) => void;
  focus: { index: number; sentenceId: string } | null;
};

const Context = createContext<SpeakingSession | null>(null);

/** Null ngoài phòng nói (bài học thường, đề thi, xem trước ở Studio). */
export const useSpeakingSession = () => useContext(Context);

/**
 * Kho bản ghi của một lượt làm đề nói. Sống cùng phòng nói: rời bài (hay tải lại trang) là mọi bản ghi mất, URL được thu hồi. Không có gì ở đây được gửi đi: câu đọc to gửi âm thanh tới máy
 * chấm qua `useAiPronunciation` như cũ, kho này chỉ giữ bản sao để nghe lại.
 */
export function SpeakingSessionProvider({ room, goTo, children }: { room: Room; goTo: (index: number) => void; children: ReactNode }) {
  const [talks, setTalks] = useState<SpeakingSession['talks']>({});
  const [reads, setReads] = useState<SpeakingSession['reads']>({});
  const [recording, setRecording] = useState(false);
  // URL đang sống, theo khoá của bản ghi: thu hồi khi bị thay và khi rời phòng.
  const urls = useRef(new Map<string, string>());
  useEffect(() => {
    const live = urls.current;
    return () => {
      live.forEach((url) => URL.revokeObjectURL(url));
      live.clear();
    };
  }, []);

  const keep = useCallback((key: string, blob: Blob) => {
    const old = urls.current.get(key);
    if (old) URL.revokeObjectURL(old);
    const url = URL.createObjectURL(blob);
    urls.current.set(key, url);
    return url;
  }, []);
  const saveTalk = useCallback(
    (activityId: string, blob: Blob, seconds: number) => {
      const url = keep(activityId, blob);
      setTalks((old) => ({ ...old, [activityId]: { url, seconds } }));
    },
    [keep],
  );
  const saveRead = useCallback(
    (activityId: string, sentenceId: string, result: AiPronunciation, blob: Blob, seconds: number) => {
      const url = keep(`${activityId}/${sentenceId}`, blob);
      setReads((old) => ({ ...old, [activityId]: { ...old[activityId], [sentenceId]: { result, take: { url, seconds } } } }));
    },
    [keep],
  );

  const [focus, setFocus] = useState<SpeakingSession['focus']>(null);
  const jump = useCallback(
    (index: number, sentenceId?: string) => {
      setFocus(sentenceId ? { index, sentenceId } : null);
      goTo(index);
    },
    [goTo],
  );
  const value = useMemo(() => ({ room, talks, reads, saveTalk, saveRead, recording, setRecording, goTo: jump, focus }), [room, talks, reads, saveTalk, saveRead, recording, jump, focus]);
  return <Context value={value}>{children}</Context>;
}
