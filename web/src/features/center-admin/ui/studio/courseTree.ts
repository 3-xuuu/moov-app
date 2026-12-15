import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { isMaterial } from '@/features/activities/types';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

/**
 * Hành trình của khoá (Nhóm 13, api V120): độ tuổi, số tuần, lời mở đầu. Khai tay vì `schema.d.ts` (gen:api) chưa có các trường này; khi sinh lại, kiểu sinh ra sẽ khớp và phép giao này vô hại.
 */
type CourseJourney = {
  ageMin?: number | null;
  ageMax?: number | null;
  durationWeeks?: number | null;
  intro?: { say?: string | null; imageMediaId?: string | null; mood?: string | null }[] | null;
};

export type CourseTree = components['schemas']['CourseTree'] & CourseJourney;
export type ModuleNode = components['schemas']['ModuleNode'];
export type LessonNode = components['schemas']['LessonNode'];
export type ActivityNode = components['schemas']['ActivityNode'];
type PublishResult = components['schemas']['PublishResult'];

/** Tên phần của bài tập trong đề thi: api `@Size(max = 60)`. */
export const SECTION_MAX = 60;

/** Cây nháp của một khoá: chung cho Studio, màn soạn đề và màn soạn bài tập. Mọi lần ghi trả cả cây, ghi đè cache này một lần. */
export const courseKey = (courseId: string) => ['admin', 'course', courseId] as const;

export const fetchCourseTree = (courseId: string) => api.get<CourseTree>(`/api/admin/courses/${courseId}`);

export function useCourseTree(courseId: string, enabled = true) {
  return useQuery({ queryKey: courseKey(courseId), queryFn: () => fetchCourseTree(courseId), enabled });
}

/** Trạng thái xuất bản của khoá: chưa xuất bản, đã xuất bản, có thay đổi chưa xuất bản. */
export function courseStatus(tree: CourseTree): 'draft' | 'published' | 'changed' {
  return tree.publishedVersion == null ? 'draft' : tree.hasUnpublishedChanges ? 'changed' : 'published';
}

/**
 * Ghi vào cây và xuất bản, chung cho Studio và màn soạn đề. Mỗi lần ghi trả cả cây mới và thay cache một lần; lỗi bất kỳ thì tải lại
 * (thứ tự vừa kéo là lạc quan). `run` trả `true` khi lưu được, để form nhỏ chờ kết quả rồi mới đóng. `busy` khoá kéo thả và các nút
 * ghi: hai lệnh chồng nhau thì kết quả về sau có thể là của lệnh cũ.
 */
export function useCourseEdit(courseId: string) {
  const queryClient = useQueryClient();
  const key = courseKey(courseId);
  const [publishedVersion, setPublishedVersion] = useState<number | null>(null);

  const edit = useMutation({
    mutationFn: (call: () => Promise<CourseTree>) => call(),
    onSuccess: (tree) => queryClient.setQueryData(key, tree),
    onError: () => void queryClient.invalidateQueries({ queryKey: key }),
  });
  const publish = useMutation({
    mutationFn: () => api.post<PublishResult>(`/api/admin/courses/${courseId}/publish`),
    onSuccess: (result) => {
      setPublishedVersion(result.version ?? 0);
      void queryClient.invalidateQueries({ queryKey: key });
    },
  });

  function run(call: () => Promise<CourseTree>): Promise<boolean> {
    setPublishedVersion(null);
    publish.reset();
    // Lỗi hiện ở `error` của màn hình, không ném tiếp.
    return edit.mutateAsync(call).then(
      () => true,
      () => false,
    );
  }

  function startPublish() {
    setPublishedVersion(null);
    edit.reset();
    publish.mutate();
  }

  return {
    key,
    run,
    startPublish,
    publishedVersion,
    editing: edit.isPending,
    publishing: publish.isPending,
    busy: edit.isPending || publish.isPending,
    error: edit.isError ? edit.error : publish.isError ? publish.error : null,
  };
}

export function findLesson(tree: CourseTree | undefined, lessonId: string): { module: ModuleNode; lesson: LessonNode } | null {
  for (const parent of tree?.modules ?? []) {
    const lesson = (parent.lessons ?? []).find((entry) => entry.id === lessonId);
    if (lesson) return { module: parent, lesson };
  }
  return null;
}

export type ExamSection = { name: string | null; activities: ActivityNode[] };

/**
 * Các phần của đề thi, gom ĐÚNG như phòng thi của học sinh (`ExamService`: theo tên phần, thứ tự lần xuất hiện đầu; bài không có
 * phần gom chung một phần không tên, học sinh thấy "Phần N"). Bài của cùng phần nằm rải rác vẫn về một thẻ, nên màn soạn đề hiện
 * đúng thứ học sinh thấy.
 */
export function examSections(activities: ActivityNode[]): ExamSection[] {
  const sections = new Map<string, ExamSection>();
  for (const activity of activities) {
    const name = activity.section ?? null;
    const key = name ?? '';
    const section = sections.get(key) ?? { name, activities: [] };
    section.activities.push(activity);
    sections.set(key, section);
  }
  return [...sections.values()];
}

/** Tên các phần đã có (không gồm phần không tên), để gợi ý ở ô Phần của bài tập. */
export function sectionNames(activities: ActivityNode[]): string[] {
  return examSections(activities).flatMap((section) => (section.name ? [section.name] : []));
}

/** Số câu hỏi (không gồm tài liệu), như phòng thi đếm. */
export const questionCount = (activities: ActivityNode[]) => activities.filter((activity) => !isMaterial(activity.type)).length;

/**
 * Link về màn soạn đề mở sẵn một phần. `section` luôn có mặt: chuỗi rỗng là phần không tên (không có tham số thì màn mở phần đầu).
 */
export function examHref(courseId: string, lessonId: string, section: string): string {
  return `/admin/courses/${courseId}/exams/${lessonId}?${new URLSearchParams({ section: section.trim() }).toString()}`;
}
