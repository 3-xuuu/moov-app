'use client';

import { useCallback, useRef, useState } from 'react';
import { isRecord, type Answer } from '@/features/activities/types';
import type { ExamState } from './model';

function textsOf(answers: ExamState['answers']): Record<string, string> {
  return Object.fromEntries(
    Object.entries(answers ?? {}).flatMap(([id, answer]: [string, unknown]) => (isRecord(answer) && typeof answer.text === 'string' ? [[id, answer.text]] : [])),
  );
}

function minimumsOf(state: ExamState): Record<string, number> {
  return Object.fromEntries(
    (state.sections ?? [])
      .flatMap((section) => section.activities ?? [])
      .flatMap((activity) => (isRecord(activity.content) && typeof activity.content.minWords === 'number' ? [[activity.id ?? '', activity.content.minWords]] : [])),
  );
}

/**
 * Bài viết của em trong lần thi đang làm, theo id bài: để đếm chữ, hỏi lại lúc nộp thiếu, và để màn chờ chấm cho em đọc lại. Api không trả câu trả lời của lần thi đã nộp, nên `keep` gắn chữ đang có
 * (kèm số chữ tối thiểu) vào kết quả: chỉ trong bộ nhớ của trang, tải lại là mất.
 */
export function useEssays(initial: ExamState) {
  const [texts, setTexts] = useState(() => textsOf(initial.answers));
  const [savedAt, setSavedAt] = useState<number | null>(null);
  const latest = useRef(texts);
  const minimums = useRef(minimumsOf(initial));
  /** Chữ mới của một bài; câu trả lời không phải chữ (loại câu khác) thì bỏ qua. */
  const note = useCallback((id: string, answer: Answer | null) => {
    if (answer ? !('text' in answer) : !(id in latest.current)) return;
    latest.current = { ...latest.current, [id]: answer && 'text' in answer ? answer.text : '' };
    setTexts(latest.current);
  }, []);
  /** Trạng thái mới từ api (sang phần kế): nháp api gửi kèm chỉ lấy cho bài chưa có trên màn. */
  const merge = useCallback((state: ExamState) => {
    minimums.current = { ...minimums.current, ...minimumsOf(state) };
    latest.current = { ...textsOf(state.answers), ...latest.current };
    setTexts(latest.current);
  }, []);
  const saved = useCallback(() => setSavedAt(Date.now()), []);
  const keep = useCallback((state: ExamState): ExamState => {
    const written = Object.entries(latest.current).filter(([, text]) => text.trim());
    return state.answers || written.length === 0 ? state : { ...state, answers: Object.fromEntries(written.map(([id, text]) => [id, { text, minWords: minimums.current[id] }])) };
  }, []);
  return { text: (id: string) => texts[id] ?? '', savedAt, note, merge, saved, keep };
}
