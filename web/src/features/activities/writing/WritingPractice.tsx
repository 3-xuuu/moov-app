'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { deleteWriting, getWriting, putWriting } from '@/features/student/offline/store';
import { useOfflineStudentId } from '@/features/student/offline/useOfflineStudent';
import { WritingGradePanel } from '@/features/student/ui/ai/WritingGradePanel';
import type { LessonReview } from '@/features/student/ui/review/model';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import { api } from '@/shared/api/http';
import type { PlayerProps } from '../player';
import { parseAnswer, type Answer } from '../types';
import { WritingPlayer } from './Player';

type Kept = { text: string; from: 'draft' | 'submitted' } | null;

/**
 * Bài viết trong bài học thường, chữ của em không mất khi rời bài. Đang viết: mỗi lần gõ giữ ngay một bản trên máy (`offline/store`, theo học sinh và trung tâm, xoá khi đăng xuất).
 * Mở lại: có bản đang viết dở thì hiện bản đó, không thì hiện bài đã nộp GẦN NHẤT (`GET .../review`, lấy từ máy chủ nên máy khác cũng thấy). Nộp xong thì bỏ bản trên máy;
 * nộp lúc mất mạng thì vẫn giữ tới lần nộp sau. Phòng thi không dùng màn này (đã lưu nháp trên máy chủ).
 *
 * @param done em đã nộp bài này ít nhất một lần (`ActivityView.done`)
 * @param text chữ đang có trong ô viết (`answer` của màn làm bài)
 */
export function WritingPractice({
  courseId,
  lessonId,
  activityId,
  done,
  text,
  onChange,
  ...player
}: PlayerProps<'WRITING'> & { courseId: string; lessonId: string; activityId: string; done: boolean; text: string }) {
  const t = useTranslations('student.writingRoom.keep');
  const me = useStudentMe();
  const studentId = useOfflineStudentId();
  const [saved, setSaved] = useState<'none' | 'kept' | 'blocked'>('none');
  const kept = useQuery({
    queryKey: ['student', 'writing-kept', studentId, courseId, activityId],
    queryFn: async (): Promise<Kept> => {
      const draft = await getWriting(studentId ?? '', courseId, activityId);
      if (draft !== null) return { text: draft, from: 'draft' };
      if (!done) return null;
      const review = await api.get<LessonReview>(`/api/student/courses/${courseId}/lessons/${lessonId}/review`);
      const answer = parseAnswer(review.activities.find((item) => item.activityId === activityId)?.answer);
      return answer && 'text' in answer && answer.text.trim() ? { text: answer.text, from: 'submitted' } : null;
    },
    enabled: studentId !== undefined,
    // Đọc MỘT lần mỗi khi mở bài: đọc lại giữa chừng sẽ đè lên chữ em đang gõ.
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    networkMode: 'always',
  });
  const loaded = kept.data ?? null;

  const onChangeRef = useRef(onChange);
  useEffect(() => {
    onChangeRef.current = onChange;
  });
  // Chữ nạp lại phải thành câu trả lời của màn làm bài, để nút "Đã xong" và "AI chấm bài" dùng được ngay.
  // Chỉ một lần: truy vấn có bị làm mới giữa chừng thì cũng không thay chữ em đang gõ.
  const applied = useRef(false);
  useEffect(() => {
    if (!loaded || applied.current) return;
    applied.current = true;
    onChangeRef.current({ text: loaded.text });
  }, [loaded]);

  const submitted = player.feedback !== null;
  useEffect(() => {
    if (submitted && studentId) void deleteWriting(studentId, courseId, activityId);
  }, [submitted, studentId, courseId, activityId]);

  function change(next: Answer | null) {
    onChange(next);
    if (!studentId) return;
    if (next && 'text' in next) void putWriting(studentId, courseId, activityId, next.text).then((ok) => setSaved(ok ? 'kept' : 'blocked'));
    else void deleteWriting(studentId, courseId, activityId).then(() => setSaved('none'));
  }

  if (studentId ? kept.isPending || (kept.isError && kept.isFetching) : me.isPending) {
    return (
      <p role="status" className="py-8 text-center text-base text-site-text-2">
        {t('opening')}
      </p>
    );
  }
  const line = submitted ? null : saved === 'kept' ? t('kept') : saved === 'blocked' ? t('blocked') : loaded ? t(loaded.from) : null;
  return (
    <>
      <WritingPlayer {...player} onChange={change} initial={loaded ? { text: loaded.text } : undefined} room />
      {kept.isError && !text && !submitted ? (
        <p role="alert" className="flex flex-wrap items-center gap-x-3 text-[15px] text-site-orange-ink">
          {t('failed')}
          <button type="button" onClick={() => void kept.refetch()} className="min-h-11 touch-manipulation font-semibold underline underline-offset-2">
            {t('retry')}
          </button>
        </p>
      ) : null}
      {/* Chỉ đọc lên khi chữ đổi loại (mở bài, bắt đầu lưu), không đọc mỗi lần gõ. */}
      <p role="status" className={`text-[15px] empty:hidden ${saved === 'blocked' ? 'text-site-orange-ink' : 'text-site-text-2'}`}>
        {line}
      </p>
      <WritingGradePanel courseId={courseId} activityId={activityId} text={text} />
    </>
  );
}
