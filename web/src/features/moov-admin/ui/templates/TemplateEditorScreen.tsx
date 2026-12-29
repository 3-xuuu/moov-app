'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { useEffect, useState } from 'react';
import { SubjectPicker } from '@/features/center-admin/ui/SubjectPicker';
import { subjectOf, type CourseSubject } from '@/shared/courseSubjects';
import { ACTIVITY_TYPES } from '@/features/activities/editor/model';
import { OutlineForm } from '@/features/center-admin/ui/studio/ai/OutlineEditor';
import type { Outline } from '@/features/center-admin/ui/studio/ai/aiCourse';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useCourseDraft, useSaveTemplate, useTemplateDetail, useWorldList, type TemplateDraft } from './queries';

/** Trần gợi ý bài tập của một khung (api: 60 bài học × 30 gợi ý). */
const MAX_ACTIVITIES = 60 * 30;
const EMPTY_OUTLINE: Outline = { title: '', description: null, modules: [{ title: '', lessons: [{ title: '', objective: null, plan: [] }] }] };

/**
 * Soạn một mẫu khoá học (C2): thông tin chung (tên, mô tả, thế giới, ngôn ngữ dạy, cấp độ) và khung chương, bài học, gợi ý loại bài tập ({@link OutlineForm}, dùng chung với bước sửa
 * dàn bài AI). Ba nguồn: mẫu có sẵn (`/templates/<id>`), khung lấy từ khoá của trung tâm MOOV (`/templates/new?fromCourse=<id>`, chưa lưu gì), hoặc khung trống. Lưu xong ở lại
 * trang để sửa tiếp; xuất bản ở danh sách.
 */
export function TemplateEditorScreen({ templateId }: { templateId: string | null }) {
  const t = useTranslations('moovAdmin.templates.editor');
  const tCommon = useTranslations('common');
  const params = useSearchParams();
  const fromCourse = templateId ? null : params.get('fromCourse');
  const detail = useTemplateDetail(templateId);
  const draft = useCourseDraft(fromCourse);
  const worlds = useWorldList();

  const pending = (templateId != null && detail.isPending) || (fromCourse != null && draft.isPending) || worlds.isPending;
  if (pending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  const loadError = detail.error ?? draft.error ?? worlds.error;
  if (loadError) {
    return (
      <div className="flex flex-col items-start gap-3">
        <LoadError
          error={loadError}
          onRetry={() => {
            if (detail.isError) void detail.refetch();
            if (draft.isError) void draft.refetch();
            if (worlds.isError) void worlds.refetch();
          }}
        />
        <Link href="/moov-admin/templates" className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('back')}
        </Link>
      </div>
    );
  }
  const initial: TemplateDraft | null = detail.data
    ? {
        title: detail.data.summary.title ?? '',
        description: detail.data.summary.description ?? null,
        world: detail.data.summary.world ?? '',
        teachingLanguage: detail.data.summary.teachingLanguage ?? 'en',
        subject: detail.data.summary.subject,
        levels: detail.data.summary.levels ?? [],
        outline: detail.data.outline,
      }
    : (draft.data ?? null);
  // `key`: dữ liệu khác nguồn thì dựng lại form (state khởi tạo một lần); lưu xong không đổi key nên sửa dở không bị ghi đè.
  return <Editor key={templateId ?? fromCourse ?? 'blank'} templateId={templateId} initial={initial} worldSlugs={(worlds.data ?? []).map((w) => w.slug ?? '').filter(Boolean)} />;
}

/** Mẫu vừa tạo: trang sửa của nó dựng form mới nên phải nhận lại câu "Đã lưu mẫu" từ form cũ. */
let justCreated: string | null = null;

function Editor({ templateId, initial, worldSlugs }: { templateId: string | null; initial: TemplateDraft | null; worldSlugs: string[] }) {
  const t = useTranslations('moovAdmin.templates.editor');
  const tWorld = useTranslations('student.worlds');
  const router = useRouter();
  const save = useSaveTemplate(templateId);
  const [description, setDescription] = useState(initial?.description ?? '');
  const [world, setWorld] = useState(initial?.world && worldSlugs.includes(initial.world) ? initial.world : (worldSlugs[0] ?? ''));
  const [language, setLanguage] = useState<'en' | 'vi'>(initial?.teachingLanguage === 'vi' ? 'vi' : 'en');
  const [subject, setSubject] = useState<CourseSubject>(subjectOf(initial?.subject));
  const [levels, setLevels] = useState((initial?.levels ?? []).join(', '));
  const [saved, setSaved] = useState(() => templateId !== null && justCreated === templateId);
  useEffect(() => {
    justCreated = null;
  }, []);
  const levelList = levels.split(',').map((level) => level.trim()).filter(Boolean);
  const levelsInvalid = levelList.length > 6 || levelList.some((level) => level.length > 20);

  function touch() {
    save.reset();
    setSaved(false);
  }

  return (
    <div className="flex flex-col gap-6">
      <div>
        <Link href="/moov-admin/templates" className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('back')}
        </Link>
        <h1 className="mt-2 text-2xl leading-8 font-semibold tracking-[-0.01em]">{templateId ? t('editTitle') : t('newTitle')}</h1>
        <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>
      </div>
      {saved ? <Notice tone="success">{t('saved')}</Notice> : null}

      <section aria-labelledby="template-info" className="grid max-w-3xl gap-4 rounded-[var(--radius-card)] border border-border bg-surface p-4 sm:grid-cols-2">
        <h2 id="template-info" className="text-base font-semibold sm:col-span-2">
          {t('info')}
        </h2>
        <div className="sm:col-span-2">
          <label htmlFor="template-description" className="mb-2 block text-sm font-medium">
            {t('description')}
          </label>
          <textarea
            id="template-description"
            rows={3}
            maxLength={2000}
            value={description}
            onChange={(event) => {
              touch();
              setDescription(event.target.value);
            }}
            className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track"
          />
        </div>
        <div>
          <label htmlFor="template-world" className="mb-2 block text-sm font-medium">
            {t('world')}
          </label>
          <select
            id="template-world"
            value={world}
            onChange={(event) => {
              touch();
              setWorld(event.target.value);
            }}
            className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
          >
            {worldSlugs.map((slug) => (
              <option key={slug} value={slug}>
                {tWorld.has(slug) ? tWorld(slug) : slug}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="template-language" className="mb-2 block text-sm font-medium">
            {t('language')}
          </label>
          <select
            id="template-language"
            value={language}
            onChange={(event) => {
              touch();
              setLanguage(event.target.value === 'vi' ? 'vi' : 'en');
            }}
            className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
          >
            <option value="en">{t('languages.en')}</option>
            <option value="vi">{t('languages.vi')}</option>
          </select>
        </div>
        <div className="sm:col-span-2">
          <SubjectPicker
            value={subject}
            onChange={(next) => {
              touch();
              setSubject(next);
            }}
          />
        </div>
        <TextField
          className="sm:col-span-2"
          label={t('levels')}
          hint={t('levelsHint')}
          value={levels}
          error={levelsInvalid ? t('levelsInvalid') : undefined}
          onChange={(event) => {
            touch();
            setLevels(event.target.value);
          }}
        />
      </section>

      <OutlineForm
        outline={initial?.outline ?? EMPTY_OUTLINE}
        maxActivities={MAX_ACTIVITIES}
        types={[...ACTIVITY_TYPES]}
        allowEmpty
        pending={save.isPending}
        error={save.isError ? save.error : null}
        reset={touch}
        copy={{ titleLabel: t('outline.titleLabel'), title: t('outline.title'), hint: t('outline.hint'), actionTitle: t('outline.actionTitle'), submit: t('save'), pending: t('saving'), once: null }}
        submit={async (outline) => {
          if (levelsInvalid || !world) return;
          const result = await save.mutateAsync({ title: outline.title, description: description.trim() || null, world, teachingLanguage: language, subject, levels: levelList, outline });
          setSaved(true);
          // Mẫu mới đã có id: sang trang sửa của nó (không để lưu lần nữa tạo mẫu thứ hai).
          if (!templateId && result.summary.id) {
            justCreated = result.summary.id;
            router.replace(`/moov-admin/templates/${result.summary.id}`);
          }
        }}
      />
    </div>
  );
}
