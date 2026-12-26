'use client';

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import type { AiPronunciation } from '@/features/student/ui/ai/ai';
import type { Room } from './parts';

/** Một bản ghi giữ trong bộ nhớ trình duyệt (`blob:`): rời bài là mất. */
export type Take = { url: string; seconds: number };
/** Bản ghi câu nói tự do giữ thêm file gốc: chỉ rời máy khi em bấm "AI chấm bài nói". */
export type TalkTake = Take & { blob: Blob; durationMs: number };
export type ReadTake = { result: AiPronunciation; take: Take };

type SpeakingSession = {
  room: Room;
  courseId: string;
  /** Câu nói tự do: theo id bài. */
  talks: Record<string, TalkTake>;
  /** Câu đọc to đã chấm: theo id bài rồi id câu. */
  reads: Record<string, Record<string, ReadTake>>;
  saveTalk: (activityId: string, blob: Blob, seconds: number, durationMs: number) => void;
  /** Mã lượt chấm đang dở của một bản ghi: mất mạng rồi bấm lại CÙNG bản ghi thì gửi mã cũ, không tính lượt hai lần. Sống qua lúc em sang câu khác. */
  gradeRequest: (activityId: string, takeUrl: string) => string;
  /** Lượt đã có phản hồi (hay lỗi hẳn): lần bấm sau là lượt mới. `gradedUrl` khác null là bản ghi vừa được chấm điểm. */
  settleGrade: (activityId: string, gradedUrl: string | null) => void;
  /** Theo id bài: bản ghi (URL) được chấm điểm gần nhất, để không chấm lại cùng bản ghi và biết kết quả đang xem là của lần nói nào. */
  graded: Record<string, string>;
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
 * Kho bản ghi của một lượt làm đề nói. Sống cùng phòng nói: rời bài (hay tải lại trang) là mọi bản ghi mất, URL được thu hồi. Kho không tự gửi gì đi: câu đọc to gửi âm thanh tới máy chấm qua
 * `useAiPronunciation`, câu nói tự do chỉ gửi khi em bấm "AI chấm bài nói" (`useAiSpeaking`).
 */
export function SpeakingSessionProvider({ courseId, room, goTo, children }: { courseId: string; room: Room; goTo: (index: number) => void; children: ReactNode }) {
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
    (activityId: string, blob: Blob, seconds: number, durationMs: number) => {
      const url = keep(activityId, blob);
      setTalks((old) => ({ ...old, [activityId]: { url, seconds, blob, durationMs } }));
    },
    [keep],
  );
  const requests = useRef(new Map<string, { id: string; url: string }>());
  const gradeRequest = useCallback((activityId: string, takeUrl: string) => {
    let pending = requests.current.get(activityId);
    if (pending?.url !== takeUrl) {
      pending = { id: crypto.randomUUID(), url: takeUrl };
      requests.current.set(activityId, pending);
    }
    return pending.id;
  }, []);
  const [graded, setGraded] = useState<SpeakingSession['graded']>({});
  const settleGrade = useCallback((activityId: string, gradedUrl: string | null) => {
    requests.current.delete(activityId);
    if (gradedUrl) setGraded((old) => ({ ...old, [activityId]: gradedUrl }));
  }, []);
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
  const value = useMemo(
    () => ({ room, courseId, talks, reads, saveTalk, saveRead, gradeRequest, settleGrade, graded, recording, setRecording, goTo: jump, focus }),
    [room, courseId, talks, reads, saveTalk, saveRead, gradeRequest, settleGrade, graded, recording, jump, focus],
  );
  return <Context value={value}>{children}</Context>;
}
