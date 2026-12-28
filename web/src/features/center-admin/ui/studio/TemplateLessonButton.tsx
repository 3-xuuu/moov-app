'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { subjectTypes } from '@/shared/courseSubjects';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { courseKey, useCourseTree, type ModuleNode } from './courseTree';

type Template = components['schemas']['TemplateView'];
type Question = components['schemas']['TemplateQuestion'];
type Skill = 'WRITING' | 'SPEAKING';

const TITLE_MAX = 200;

/** Tên hệ thi của một mẫu: tên riêng, giống nhau ở cả hai ngôn ngữ. */
const SYSTEM_NAMES: Record<string, { name: string; level?: string }> = {
  STARTERS: { name: 'Starters', level: 'Cambridge Pre A1' },
  MOVERS: { name: 'Movers', level: 'Cambridge A1' },
  FLYERS: { name: 'Flyers', level: 'Cambridge A2' },
  KET: { name: 'KET', level: 'Cambridge A2 Key' },
  PET: { name: 'PET', level: 'Cambridge B1' },
  IELTS: { name: 'IELTS' },
  TOEIC: { name: 'TOEIC' },
};
const VARIANTS: Record<string, string> = { ACADEMIC: 'Academic', GENERAL: 'General' };

const systemName = (template: Template) => [SYSTEM_NAMES[template.system ?? '']?.name ?? template.system, VARIANTS[template.variant ?? ''] ?? null].filter(Boolean).join(' ');

const unique = <T,>(values: T[]) => [...new Set(values)];

/** Nút "Tạo đề từ mẫu" ở chương của Studio (mockup 82-06): chọn mẫu theo hệ thi, đặt tên, api dựng sẵn đúng số phần, câu, giờ rồi mở bài vừa tạo. */
export function TemplateLessonButton({ courseId, module, disabled }: { courseId: string; module: ModuleNode; disabled: boolean }) {
  const t = useTranslations('centerAdmin.practice.create');
  const [open, setOpen] = useState(false);
  const tree = useCourseTree(courseId);
  // Mẫu đề là đề luyện ngoại ngữ: môn không có bài viết, bài nói (Toán, Thể thao...) thì không mời.
  const types = subjectTypes(tree.data?.subject);
  if (!types.includes('WRITING') && !types.includes('TALK')) return null;
  return (
    <>
      <Button className="min-h-11" disabled={disabled} onClick={() => setOpen(true)}>
        {t('open')}
      </Button>
      {open ? <TemplateDialog courseId={courseId} module={module} onClose={() => setOpen(false)} /> : null}
    </>
  );
}

function TemplateDialog({ courseId, module, onClose }: { courseId: string; module: ModuleNode; onClose: () => void }) {
  const t = useTranslations('centerAdmin.practice.create');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const router = useRouter();
  const templates = useQuery({ queryKey: ['admin', 'practice-templates'], queryFn: () => api.get<Template[]>('/api/admin/practice-templates'), staleTime: 60_000 });
  const [skill, setSkill] = useState<Skill>('WRITING');
  const [picked, setPicked] = useState<string | null>(null);
  // null: chưa tự đặt tên, theo tên gợi ý của mẫu đang chọn.
  const [typed, setTyped] = useState<string | null>(null);
  const choices = (templates.data ?? []).filter((template) => template.skill === skill);
  const chosen = choices.find((template) => template.template === picked) ?? choices[0];
  const suggested = () => {
    if (!chosen) return '';
    const stem = t('defaultName', { system: systemName(chosen), skill: t(`skill.${skill}`) });
    const taken = (module.lessons ?? []).filter((lesson) => (lesson.title ?? '').startsWith(stem)).length;
    return t('numbered', { name: stem, n: taken + 1 });
  };
  const title = typed ?? suggested();

  const create = useMutation({
    mutationFn: () => api.post<components['schemas']['LessonNode']>(`/api/admin/courses/${courseId}/modules/${module.id ?? ''}/lessons/from-practice-template`, { template: chosen?.template, title: title.trim() }),
    onSuccess: async (lesson) => {
      await queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
      router.push(`/admin/courses/${courseId}/${lesson.kind === 'EXAM' ? 'exams' : 'lessons'}/${lesson.id ?? ''}`);
    },
  });

  return (
    <FormDialog
      wide
      title={t('open')}
      hint={t('locked')}
      submitLabel={t('submit')}
      cancelLabel={t('cancel')}
      pending={create.isPending || create.isSuccess}
      submitDisabled={!chosen || title.trim() === ''}
      error={create.isError ? errorText(create.error) : null}
      onSubmit={() => create.mutate()}
      onCancel={onClose}
    >
      {templates.isPending ? <p className="text-sm text-muted">{tCommon('loading')}</p> : null}
      {templates.isError ? <Notice tone="error">{errorText(templates.error)}</Notice> : null}
      {chosen ? (
        <div className="grid items-start gap-5 md:grid-cols-[14rem_minmax(0,1fr)]">
          <div className="flex min-w-0 flex-col gap-4">
            <fieldset>
              <legend className="mb-1.5 text-sm font-medium">{t('skillLabel')}</legend>
              <div className="grid grid-cols-2 gap-0.5 rounded-[var(--radius-control)] border border-control p-0.5">
                {(['WRITING', 'SPEAKING'] as const).map((value) => (
                  <label key={value}>
                    <input type="radio" name="skill" className="peer sr-only" checked={skill === value} onChange={() => setSkill(value)} />
                    <span className="flex min-h-11 cursor-pointer items-center justify-center rounded-[6px] text-sm font-semibold peer-checked:bg-primary peer-checked:text-white peer-focus-visible:outline-2 peer-focus-visible:outline-accent">{t(`skill.${value}`)}</span>
                  </label>
                ))}
              </div>
            </fieldset>
            <fieldset>
              <legend className="mb-1.5 text-sm font-medium">{t('systemLabel')}</legend>
              <div className="flex flex-col gap-1.5">
                {choices.map((template) => (
                  <label key={template.template} className="flex min-h-11 cursor-pointer items-center gap-2.5 rounded-[var(--radius-control)] border border-border px-3 text-sm has-checked:border-primary has-checked:bg-accent-soft">
                    <input type="radio" name="template" value={template.template} checked={chosen.template === template.template} onChange={() => setPicked(template.template ?? null)} />
                    <span className="flex-1 font-semibold">{systemName(template)}</span>
                    <span className="text-xs text-muted">{SYSTEM_NAMES[template.system ?? '']?.level}</span>
                  </label>
                ))}
              </div>
            </fieldset>
            <TextField label={t('name')} value={title} maxLength={TITLE_MAX} onChange={(event) => setTyped(event.target.value)} />
          </div>
          <TemplatePreview template={chosen} />
        </div>
      ) : null}
    </FormDialog>
  );
}

/** Đề sẽ có gì: số câu, giờ, thang điểm, từng phần và câu nào cần hình. */
function TemplatePreview({ template }: { template: Template }) {
  const t = useTranslations('centerAdmin.practice.create');
  const tWriting = useTranslations('centerAdmin.writings.ai.taskType');
  const tTalk = useTranslations('centerAdmin.talk.taskType');
  const sections = template.sections ?? [];
  const questions = sections.flatMap((section) => section.questions ?? []);
  const writing = template.skill === 'WRITING';
  const exam = template.lessonKind === 'EXAM';
  const ielts = template.system === 'IELTS';
  // Một phần duy nhất (Viết Cambridge, IELTS) thì liệt kê từng câu; nhiều phần thì mỗi phần một dòng.
  const rows =
    sections.length === 1
      ? questions.map((question, index) => ({ name: writing && ielts ? `Task ${index + 1}` : t('question', { n: index + 1 }), questions: [question], minutes: question.suggestedMinutes }))
      : sections.map((section) => ({ name: section.name ?? '', questions: section.questions ?? [], minutes: section.minutes }));

  function taskLabel(question: Question): string {
    if (question.activityType === 'SPEAKING') return t('readAloud');
    const type = question.taskType ?? '';
    if (question.activityType === 'TALK') return tTalk.has(type as 'ANSWER_QUESTION') ? tTalk(type as 'ANSWER_QUESTION') : type;
    return tWriting.has(type as 'EMAIL') ? tWriting(type as 'EMAIL') : type;
  }

  return (
    <section aria-label={t('preview')} aria-live="polite" className="flex min-w-0 flex-col gap-3 rounded-[var(--radius-card)] bg-raised/60 p-4">
      <h3 className="text-base font-bold">{t('will', { system: systemName(template), skill: t(`skill.${template.skill as Skill}`) })}</h3>
      <ul className="flex flex-wrap gap-2 text-[13px] font-semibold">
        {[
          t('questions', { count: questions.length }),
          template.totalMinutes ? t('minutes', { n: template.totalMinutes }) : t('untimed'),
          t(`scale.${(template.scoreScale === 'IELTS_BAND' || template.scoreScale === 'TOEIC_RAW' ? template.scoreScale : writing ? 'CAMBRIDGE' : 'NONE') as 'NONE'}`),
        ].map((item) => (
          <li key={item} className="rounded-full border border-border bg-surface px-3 py-1">
            {item}
          </li>
        ))}
      </ul>
      <ul className="divide-y divide-rule rounded-[var(--radius-control)] border border-border bg-surface text-sm">
        {rows.map((row) => {
          const images = row.questions.filter((question) => question.needsImage).length;
          const words = unique(row.questions.flatMap((question) => (question.minWords ? [question.minWords] : [])));
          const tasks = unique(row.questions.map(taskLabel));
          const timing = unique(row.questions.flatMap((question) => (question.talkSeconds != null ? [t('timing', { prep: question.prepSeconds ?? 0, talk: question.talkSeconds })] : [])));
          const facts = [
            row.questions.length > 1 ? t('questions', { count: row.questions.length }) : null,
            words.length ? t('minWords', { n: words.join(', ') }) : null,
            row.minutes ? t(exam ? 'minutes' : 'suggested', { n: row.minutes }) : null,
            timing.join('; ') || null,
            writing && ielts && row.questions[0]?.weight ? t('weight', { n: row.questions[0].weight }) : null,
          ].filter(Boolean);
          return (
            <li key={row.name} className="px-3 py-2">
              <p className="flex flex-wrap items-baseline gap-x-2">
                <span className="font-semibold">{row.name}</span>
                <span className="text-muted">{tasks.join(', ')}</span>
                {images > 0 ? <span className="ml-auto rounded-full bg-pill-warning-bg px-2 py-0.5 text-xs font-semibold text-pill-warning-ink">{t('needsImage', { n: images })}</span> : null}
              </p>
              <p className="num text-[13px] text-muted">{facts.join(' · ')}</p>
            </li>
          );
        })}
      </ul>
      {writing && ielts ? <p className="rounded-[var(--radius-control)] bg-accent-soft px-3 py-2 text-[13px] text-accent-ink">{t('ieltsBand')}</p> : null}
      {template.scoreScale === 'TOEIC_RAW' ? <p className="rounded-[var(--radius-control)] bg-accent-soft px-3 py-2 text-[13px] text-accent-ink">{t('toeicRaw')}</p> : null}
      <p className="rounded-[var(--radius-control)] bg-pill-warning-bg px-3 py-2 text-[13px] text-pill-warning-ink">{t('empty')}</p>
    </section>
  );
}
