'use client';

import { useQuery } from '@tanstack/react-query';
import { useSyncExternalStore } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentMe } from '../useStudentMe';

export type StudentHomeData = components['schemas']['Home'];
export type StudentProgress = components['schemas']['Progress'];
export type StudentCenter = components['schemas']['StudentCenter'];
export type Enrollment = components['schemas']['Enrollment'];

/**
 * Ba API của các màn chính. Cả ba chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (api `HomeService`, `Gamification`):
 * mở trang chủ không giành chỗ học của máy khác. Chỉ gọi khi đã đăng nhập (chưa đăng nhập thì 401 vô ích).
 * Key bắt đầu bằng 'student' để đăng xuất xoá hết (`removeQueries({ queryKey: ['student'] })`).
 */
export function useStudentHome() {
  const me = useStudentMe();
  return useQuery({ queryKey: ['student', 'home'], queryFn: () => api.get<StudentHomeData>('/api/student/home'), enabled: !!me.data });
}

/**
 * Mọi khoá đã kích hoạt ở trung tâm này, kể cả khoá chưa xuất bản bản nào. `/api/student/home` bỏ qua khoá chưa xuất bản
 * (không có sườn để tính tiến độ), nên trang chủ cần danh sách này để em vừa nhập mã vẫn thấy khoá của mình.
 */
export function useStudentEnrollments(enabled = true) {
  const me = useStudentMe();
  return useQuery({ queryKey: ['student', 'enrollments'], queryFn: () => api.get<Enrollment[]>('/api/student/enrollments'), enabled: enabled && !!me.data });
}

/** Khoá đã kích hoạt nhưng chưa có bản xuất bản: không nằm trong `home.courses`. */
export function preparingCourses(home: StudentHomeData, enrollments: Enrollment[]): Enrollment[] {
  const published = new Set((home.courses ?? []).map((item) => item.course?.courseId));
  return enrollments.filter((item) => item.courseId && !published.has(item.courseId));
}

export function useStudentProgress() {
  const me = useStudentMe();
  return useQuery({ queryKey: ['student', 'progress'], queryFn: () => api.get<StudentProgress>('/api/student/progress'), enabled: !!me.data });
}

export function useStudentCenters(enabled = true) {
  const me = useStudentMe();
  return useQuery({
    queryKey: ['student', 'centers'],
    queryFn: () => api.get<StudentCenter[]>('/api/student/centers'),
    enabled: enabled && !!me.data,
    staleTime: 5 * 60_000,
  });
}

export type HomeCourseSummary = NonNullable<NonNullable<StudentHomeData['courses']>[number]['course']> & { courseId: string };

/** Khoá đang học ở trang chủ (đã xuất bản, có id), theo thứ tự api trả. Một chỗ cho bảng xếp hạng và hồ sơ để hai bên không lệch. */
export function studentCourses(home: StudentHomeData | undefined): HomeCourseSummary[] {
  return (home?.courses ?? []).flatMap((item) => {
    const courseId = item.course?.courseId;
    return item.course && courseId ? [{ ...item.course, courseId }] : [];
  });
}

/** Khoá để mở "Bản đồ": khoá đang học tiếp, không có thì khoá đầu danh sách (api đã xếp khoá học gần nhất lên đầu). */
export function mapCourseId(home: StudentHomeData | undefined): string | undefined {
  return home?.resume?.courseId ?? home?.courses?.[0]?.course?.courseId;
}

const noop = () => () => {};
// Làm tròn theo phút để mỗi lần đọc trong cùng phút ra cùng một số (useSyncExternalStore đòi snapshot ổn định).
const minuteNow = () => Math.floor(Date.now() / 60_000) * 60_000;

/**
 * Giờ hiện tại cho các số "còn N ngày", null lúc render ở server và lần hydrate đầu: không đọc Date.now() khi render
 * (AGENTS.md, mục Hydration). Dữ liệu học sinh chỉ có ở trình duyệt nên không có gì hiện sai.
 */
export function useNow(): number | null {
  return useSyncExternalStore(noop, minuteNow, () => null);
}

const DAY = 86_400_000;

/** Số ngày còn học được (làm tròn lên), null nếu chưa biết giờ hoặc không có hạn. */
export function daysLeft(accessEnd: string | undefined, now: number | null): number | null {
  if (!accessEnd || now === null) return null;
  return Math.max(0, Math.ceil((new Date(accessEnd).getTime() - now) / DAY));
}
