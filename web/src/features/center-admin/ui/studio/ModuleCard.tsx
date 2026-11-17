"use client";

import { useTranslations } from "next-intl";
import Link from "next/link";
import { useState } from "react";
import { Button } from "@/shared/ui/Button";
import { ChevronDownIcon } from "@/shared/ui/icons";
import { StatusPill } from "@/shared/ui/StatusPill";
import { ActivityList } from "./ActivityList";
import {
  examSections,
  questionCount,
  type LessonNode,
  type ModuleNode,
} from "./courseTree";
import { InlineForm } from "./InlineForm";
import { SortableItem, SortableList } from "./SortableList";

export const LESSON_KINDS = ["STANDARD", "EXAM"] as const;
const TITLE_MAX = 200;

type Props = {
  courseId: string;
  module: ModuleNode;
  /** Số thứ tự của chặng (từ 0) trong khoá, để hiện "Chặng N". */
  index: number;
  /** Tay cầm kéo module, do danh sách module đưa xuống. */
  handle: React.ReactNode;
  pending: boolean;
  onRename: (title: string) => void;
  onDelete: () => void;
  onAddLesson: (title: string, kind: string) => void;
  onUpdateLesson: (lessonId: string, title: string, kind: string) => void;
  onDeleteLesson: (lessonId: string) => void;
  onReorderLessons: (ids: string[]) => void;
  onDeleteActivity: (activityId: string) => void;
  onReorderActivities: (lessonId: string, ids: string[]) => void;
};

/** Một module: tên, các bài học kéo thả được, thêm bài. Xoá hai bước để bấm nhầm không mất cả module. */
export function ModuleCard({
  courseId,
  module,
  index,
  handle,
  pending,
  onRename,
  onDelete,
  onAddLesson,
  onUpdateLesson,
  onDeleteLesson,
  onReorderLessons,
  onDeleteActivity,
  onReorderActivities,
}: Props) {
  const t = useTranslations("centerAdmin.studio");
  const lessons = module.lessons ?? [];
  // Thu gọn chặng hay một bài học cho gọn khi khoá dài; mặc định mở hết.
  const [open, setOpen] = useState(true);
  const [collapsedLessons, setCollapsedLessons] = useState<ReadonlySet<string>>(
    new Set(),
  );
  const [renaming, setRenaming] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [editingLesson, setEditingLesson] = useState<string | null>(null);
  const [addingLesson, setAddingLesson] = useState(false);
  const [newKind, setNewKind] = useState<string>("STANDARD");
  const [editKind, setEditKind] = useState<string>("STANDARD");

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface">
      <header
        className={`flex items-center gap-1 rounded-t-[var(--radius-card)] bg-raised px-2 py-1 ${open ? "border-b border-rule" : "rounded-b-[var(--radius-card)]"}`}
      >
        {handle}
        <button
          type="button"
          aria-expanded={open}
          aria-label={t(open ? "collapseModule" : "expandModule", {
            title: module.title ?? "",
          })}
          onClick={() => setOpen(!open)}
          className="grid size-11 flex-none place-items-center rounded-[var(--radius-control)] text-muted hover:bg-border/50 hover:text-ink focus-visible:outline-2 focus-visible:outline-accent lg:size-9"
        >
          <span
            aria-hidden="true"
            className={`transition-transform duration-150 ${open ? "" : "-rotate-90"}`}
          >
            <ChevronDownIcon />
          </span>
        </button>
        {renaming ? (
          <div className="min-w-0 flex-1 py-1">
            <InlineForm
              label={t("moduleTitle")}
              initial={module.title}
              maxLength={TITLE_MAX}
              submitLabel={t("save")}
              pending={pending}
              autoFocus
              onSubmit={(title) => {
                onRename(title);
                setRenaming(false);
              }}
              onCancel={() => setRenaming(false)}
            />
          </div>
        ) : (
          <>
            <h3 className="min-w-0 flex-1 truncate text-base font-bold">
              <span className="font-semibold text-muted">
                {t("chapter", { n: index + 1 })} ·{" "}
              </span>
              <span>{module.title}</span>
            </h3>
            <span className="num hidden text-[13px] text-muted sm:inline">
              {t("lessonsCount", { count: lessons.length })}
            </span>
            <Button
              variant="ghost"
              className="h-11"
              onClick={() => setRenaming(true)}
            >
              {t("rename")}
            </Button>
            {confirmDelete ? (
              <>
                <Button
                  variant="danger"
                  className="h-11"
                  pending={pending}
                  onClick={() => {
                    setConfirmDelete(false);
                    onDelete();
                  }}
                >
                  {t("confirmDeleteModule", {
                    title: module.title ?? "",
                    count: lessons.length,
                  })}
                </Button>
                <Button
                  className="h-11"
                  onClick={() => setConfirmDelete(false)}
                >
                  {t("cancel")}
                </Button>
              </>
            ) : (
              <Button
                variant="ghost"
                className="h-11 text-negative"
                onClick={() => setConfirmDelete(true)}
              >
                {t("delete")}
              </Button>
            )}
          </>
        )}
      </header>

      {/* Bài học thụt vào so với dòng chặng (Figma `.tles`) để phân biệt hai cấp. */}
      <div className={`py-2 pr-2 pl-3 sm:pl-6 ${open ? "" : "hidden"}`}>
        {lessons.length === 0 ? (
          <p className="px-2 py-2 text-sm text-muted">{t("lessonsEmpty")}</p>
        ) : null}
        <SortableList
          ids={lessons.map((lesson) => lesson.id ?? "")}
          onReorder={onReorderLessons}
          disabled={pending}
        >
          <ul className="flex flex-col">
            {lessons.map((lesson, lessonIndex) => {
              const id = lesson.id ?? "";
              return (
                <SortableItem key={id} id={id} title={lesson.title ?? ""}>
                  {(lessonHandle) => (
                    <>
                      <div className="flex items-center gap-1 rounded-[var(--radius-control)] bg-surface">
                        {lessonHandle}
                        {lesson.kind === "EXAM" ? null : (
                          <button
                            type="button"
                            aria-expanded={!collapsedLessons.has(id)}
                            aria-label={t(
                              collapsedLessons.has(id)
                                ? "expandLesson"
                                : "collapseLesson",
                              { title: lesson.title ?? "" },
                            )}
                            onClick={() =>
                              setCollapsedLessons(toggled(collapsedLessons, id))
                            }
                            className="grid size-11 flex-none place-items-center rounded-[var(--radius-control)] text-muted hover:bg-raised hover:text-ink focus-visible:outline-2 focus-visible:outline-accent lg:size-8"
                          >
                            <span
                              aria-hidden="true"
                              className={`transition-transform duration-150 ${collapsedLessons.has(id) ? "-rotate-90" : ""}`}
                            >
                              <ChevronDownIcon />
                            </span>
                          </button>
                        )}
                        {editingLesson === id ? (
                          <div className="min-w-0 flex-1 py-1">
                            <InlineForm
                              label={t("lessonTitle")}
                              initial={lesson.title}
                              maxLength={TITLE_MAX}
                              submitLabel={t("save")}
                              pending={pending}
                              autoFocus
                              extra={
                                <KindSelect
                                  value={editKind}
                                  onChange={setEditKind}
                                />
                              }
                              onSubmit={(title) => {
                                onUpdateLesson(id, title, editKind);
                                setEditingLesson(null);
                              }}
                              onCancel={() => setEditingLesson(null)}
                            />
                          </div>
                        ) : (
                          <>
                            <span
                              aria-hidden="true"
                              className="num grid size-[22px] flex-none place-items-center rounded-[6px] bg-raised text-[11px] font-bold text-muted"
                            >
                              {lessonIndex + 1}
                            </span>
                            <span className="min-w-0 flex-1 truncate text-sm">
                              {lesson.title}
                            </span>
                            {lesson.kind === "EXAM" ? (
                              <StatusPill tone="accent">
                                {t("kind.EXAM")}
                              </StatusPill>
                            ) : null}
                            {(lesson.activities ?? []).length === 0 ? (
                              <StatusPill tone="warning">
                                {t("noActivities")}
                              </StatusPill>
                            ) : (
                              <span className="num hidden text-[13px] text-muted sm:inline">
                                {t("activitiesCount", {
                                  count: (lesson.activities ?? []).length,
                                })}
                              </span>
                            )}
                            <Button
                              variant="ghost"
                              className="h-11"
                              onClick={() => {
                                setEditKind(lesson.kind ?? "STANDARD");
                                setEditingLesson(id);
                              }}
                            >
                              {t("rename")}
                            </Button>
                            <Button
                              variant="ghost"
                              className="h-11 text-negative"
                              onClick={() => onDeleteLesson(id)}
                            >
                              {t("delete")}
                            </Button>
                          </>
                        )}
                      </div>
                      {lesson.kind === "EXAM" ? (
                        <ExamSummary courseId={courseId} lesson={lesson} />
                      ) : collapsedLessons.has(id) ? null : (
                        <ActivityList
                          courseId={courseId}
                          lessonId={id}
                          activities={lesson.activities ?? []}
                          pending={pending}
                          onDelete={onDeleteActivity}
                          onReorder={(ids) => onReorderActivities(id, ids)}
                        />
                      )}
                    </>
                  )}
                </SortableItem>
              );
            })}
          </ul>
        </SortableList>

        <div className="mt-2 px-2">
          {addingLesson ? (
            <InlineForm
              label={t("lessonTitle")}
              maxLength={TITLE_MAX}
              submitLabel={t("addLesson")}
              pending={pending}
              autoFocus
              extra={<KindSelect value={newKind} onChange={setNewKind} />}
              onSubmit={(title) => {
                onAddLesson(title, newKind);
                setAddingLesson(false);
              }}
              onCancel={() => setAddingLesson(false)}
            />
          ) : (
            <Button onClick={() => setAddingLesson(true)}>
              {t("addLesson")}
            </Button>
          )}
        </div>
      </div>
    </section>
  );
}

/** Bản sao của tập với một phần tử bật hoặc tắt. */
function toggled(set: ReadonlySet<string>, id: string): ReadonlySet<string> {
  const next = new Set(set);
  if (!next.delete(id)) next.add(id);
  return next;
}

function KindSelect({
  value,
  onChange,
}: {
  value: string;
  onChange: (kind: string) => void;
}) {
  const t = useTranslations("centerAdmin.studio");
  return (
    <select
      aria-label={t("lessonKind")}
      value={value}
      onChange={(event) => onChange(event.target.value)}
      className="h-10 rounded-[var(--radius-control)] border border-control bg-surface px-2 text-base"
    >
      {LESSON_KINDS.map((kind) => (
        <option key={kind} value={kind}>
          {t(`kind.${kind}`)}
        </option>
      ))}
    </select>
  );
}

/** Đề thi soạn ở màn riêng (giờ làm bài, các phần): trong cây chỉ tóm tắt và lối vào. */
function ExamSummary({
  courseId,
  lesson,
}: {
  courseId: string;
  lesson: LessonNode;
}) {
  const t = useTranslations("centerAdmin.studio");
  const activities = lesson.activities ?? [];
  return (
    <div className="ml-9 mt-1 mb-2 flex flex-wrap items-center gap-x-3 gap-y-1 border-l-2 border-accent-track py-1 pl-3 text-sm">
      <span className="text-muted">
        {activities.length === 0
          ? t("examEmpty")
          : t("examSummary", {
              minutes: lesson.timeLimitMinutes ?? 0,
              questions: questionCount(activities),
              sections: examSections(activities).length,
            })}
      </span>
      <Link
        href={`/admin/courses/${courseId}/exams/${lesson.id ?? ""}`}
        aria-label={t("openExamLabel", { title: lesson.title ?? "" })}
        className="inline-flex min-h-11 items-center font-medium text-accent-ink underline-offset-2 hover:underline"
      >
        {t("openExam")}
      </Link>
    </div>
  );
}
