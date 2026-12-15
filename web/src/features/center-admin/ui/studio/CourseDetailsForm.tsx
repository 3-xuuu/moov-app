'use client';

import { useTranslations } from 'next-intl';
import { useState, type FormEvent } from 'react';
import { Button } from '@/shared/ui/Button';
import { subjectOf, type CourseSubject } from '@/shared/courseSubjects';
import { TextField } from '@/shared/ui/TextField';
import { SubjectPicker } from '../SubjectPicker';
import { CourseJourneyFields } from './CourseJourneyFields';
import { journeyFromTree, journeyPatch, journeyProblem, type JourneyPatch } from './journey';
import type { CourseTree } from './courseTree';

const TITLE_MAX = 200;
const DESCRIPTION_MAX = 2000;
/** Khớp `CourseTreeController.MAX_LEVELS` và `MAX_LEVEL_LENGTH` của api (V35). */
const LEVELS_MAX = 6;
const LEVEL_LENGTH = 20;
const LANGUAGES = ['en', 'vi'] as const;

/** Phần hành trình (`JourneyPatch`: độ tuổi, số tuần, lời mở đầu) chỉ có khi giáo viên đã đổi chúng. */
export type CourseDetails = { title: string; description: string; teachingLanguage: string; subject: CourseSubject; levels: string[] } & JourneyPatch;

/**
 * Tên, mô tả, ngôn ngữ dạy và cấp độ hiển thị của khoá (Figma V6-02). Lưu một lần bằng nút Lưu; thế giới của khoá chọn riêng và lưu
 * ngay. Cấp độ là các nhãn ngắn ("A1", "Movers") giáo viên tự thêm, bỏ nhãn trùng ở api.
 */
export function CourseDetailsForm({ tree, pending, onSave }: { tree: CourseTree; pending: boolean; onSave: (details: CourseDetails) => void }) {
  const t = useTranslations('centerAdmin.studio');
  const [language, setLanguage] = useState(tree.teachingLanguage ?? 'en');
  const [subject, setSubject] = useState<CourseSubject>(subjectOf(tree.subject));
  const [levels, setLevels] = useState<string[]>(tree.levels ?? []);
  const [draft, setDraft] = useState('');
  const [levelError, setLevelError] = useState<string | null>(null);
  // Độ tuổi, số tuần và lời mở đầu của khoá (Nhóm 13).
  const [journey, setJourney] = useState(() => journeyFromTree(tree, () => crypto.randomUUID()));
  const [journeyError, setJourneyError] = useState(false);

  /** Thêm nhãn đang gõ vào danh sách; trả danh sách mới, hoặc null và báo lỗi nếu nhãn trùng. */
  function withDraft(): string[] | null {
    const level = draft.trim();
    if (!level) return levels;
    if (levels.some((existing) => existing.toLowerCase() === level.toLowerCase())) {
      setLevelError(t('levelDuplicate', { level }));
      return null;
    }
    return [...levels, level];
  }

  function addLevel() {
    const next = withDraft();
    if (!next) return;
    setLevels(next);
    setDraft('');
    setLevelError(null);
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    // Nhãn đang gõ dở mà chưa bấm Thêm vẫn được lưu, thay vì lặng lẽ mất.
    const next = withDraft();
    if (!next) return;
    // Hành trình sai thì không lưu (hộp lỗi ở phần đó đã nói rõ chỗ sai); chỉ gửi phần đã đổi để khoá cũ lưu y như trước.
    if (journeyProblem(journey)) {
      setJourneyError(true);
      return;
    }
    setJourneyError(false);
    onSave({ title: String(form.get('title')).trim(), description: String(form.get('description')), teachingLanguage: language, subject, levels: next, ...journeyPatch(journey, tree) });
  }

  return (
    <form onSubmit={submit} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <TextField label={t('courseTitle')} name="title" defaultValue={tree.title} maxLength={TITLE_MAX} required autoComplete="off" />
      <div className="mt-4">
        <label htmlFor="course-description" className="mb-2 block text-sm font-medium">
          {t('courseDescription')}
        </label>
        <textarea
          id="course-description"
          name="description"
          defaultValue={tree.description ?? ''}
          maxLength={DESCRIPTION_MAX}
          rows={3}
          className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
        />
      </div>

      <div className="mt-4">
        <SubjectPicker value={subject} onChange={setSubject} />
      </div>

      <fieldset className="mt-4 min-w-0">
        <legend className="mb-2 text-sm font-medium">{t('language')}</legend>
        <div className="inline-flex gap-0.5 rounded-[9px] bg-raised p-[3px]">
          {LANGUAGES.map((code) => (
            <label
              key={code}
              className={`inline-flex h-10 cursor-pointer items-center rounded-[7px] px-4 text-sm font-semibold has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-accent ${
                language === code ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'
              }`}
            >
              <input type="radio" name="teachingLanguage" value={code} checked={language === code} onChange={() => setLanguage(code)} className="sr-only" />
              {t(`languages.${code}`)}
            </label>
          ))}
        </div>
      </fieldset>

      <fieldset className="mt-4 min-w-0">
        <legend className="mb-2 text-sm font-medium">{t('levels')}</legend>
        {levels.length > 0 ? (
          <ul className="mb-3 flex flex-wrap gap-2">
            {levels.map((level) => (
              <li key={level} className="inline-flex h-8 items-center gap-1 rounded-[8px] bg-primary pr-1 pl-3 text-[13px] font-bold text-white">
                {level}
                <button
                  type="button"
                  aria-label={t('levelRemove', { level })}
                  onClick={() => setLevels(levels.filter((existing) => existing !== level))}
                  className="grid size-6 place-items-center rounded-[6px] text-white/80 hover:bg-white/15 hover:text-white focus-visible:outline-2 focus-visible:outline-white"
                >
                  <span aria-hidden="true">×</span>
                </button>
              </li>
            ))}
          </ul>
        ) : null}
        {levels.length < LEVELS_MAX ? (
          <div className="flex gap-2">
            <input
              type="text"
              value={draft}
              maxLength={LEVEL_LENGTH}
              aria-label={t('levelInput')}
              placeholder={t('levelInput')}
              aria-invalid={levelError ? true : undefined}
              aria-describedby={levelError ? 'level-error' : undefined}
              onChange={(event) => {
                setDraft(event.target.value);
                setLevelError(null);
              }}
              onKeyDown={(event) => {
                // Enter thêm nhãn, không gửi cả form.
                if (event.key === 'Enter') {
                  event.preventDefault();
                  addLevel();
                }
              }}
              className="h-10 min-w-0 flex-1 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track sm:text-sm"
            />
            <Button onClick={addLevel} disabled={draft.trim() === ''}>
              {t('levelAdd')}
            </Button>
          </div>
        ) : (
          <p className="text-[13px] text-muted">{t('levelsMax', { max: LEVELS_MAX })}</p>
        )}
        {levelError ? (
          <p id="level-error" role="alert" className="mt-1.5 text-[13px] text-negative">
            {levelError}
          </p>
        ) : null}
      </fieldset>

      <CourseJourneyFields draft={journey} onChange={(next) => { setJourney(next); setJourneyError(false); }} newKey={() => crypto.randomUUID()} />
      {journeyError ? <p role="alert" className="mt-2 text-sm text-negative">{t('guide.journey.saveBlocked')}</p> : null}

      <div className="mt-5 flex justify-end">
        <Button type="submit" variant="primary" pending={pending}>
          {t('saveCourse')}
        </Button>
      </div>
    </form>
  );
}
