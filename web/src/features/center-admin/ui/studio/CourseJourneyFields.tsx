'use client';

import { useTranslations } from 'next-intl';
import { ItemCard, MediaPicker, MoodSelect, RowControls, TextArea, TextInput, moved } from '@/features/activities/editor/fields';
import { Button } from '@/shared/ui/Button';
import { AGE_HIGH, AGE_LOW, INTRO_MAX, INTRO_SAY_MAX, WEEKS_MAX, journeyProblem, type JourneyDraft } from './journey';

/**
 * Hành trình của bé trong màn sửa khoá (Nhóm 13): độ tuổi (tối thiểu và tối đa, 3 đến 18, đủ cặp), số tuần (1 đến 104), mỗi chỗ có nút Xoá; và lời mở đầu 1 đến 4 khung (nên 3 đến 4): lời robot
 * tối đa 160 ký tự có đếm, ảnh từ thư viện media, cảm xúc chọn trong 7 cảm xúc. Chỉ giữ bản nháp; `CourseDetailsForm` kiểm (`journeyProblem`) và gửi phần đã đổi (`journeyPatch`) cùng nút Lưu.
 */
export function CourseJourneyFields({ draft, onChange, newKey }: { draft: JourneyDraft; onChange: (draft: JourneyDraft) => void; newKey: () => string }) {
  const t = useTranslations('centerAdmin.studio.guide');
  const problem = journeyProblem(draft);
  const frameCount = draft.intro.length;

  return (
    <fieldset className="mt-4 min-w-0 rounded-[var(--radius-card)] border border-border p-4">
      <legend className="px-1 text-sm font-medium">{t('journey.title')}</legend>
      <p className="mb-3 text-xs text-muted">{t('journey.hint')}</p>

      <div className="grid gap-3 sm:grid-cols-[1fr_1fr_auto] sm:items-end">
        <TextInput label={t('journey.ageMin')} inputMode="numeric" maxLength={2} value={draft.ageMin} onChange={(ageMin) => onChange({ ...draft, ageMin })} hint={t('journey.ageRange', { min: AGE_LOW, max: AGE_HIGH })} />
        <TextInput label={t('journey.ageMax')} inputMode="numeric" maxLength={2} value={draft.ageMax} onChange={(ageMax) => onChange({ ...draft, ageMax })} />
        <Button onClick={() => onChange({ ...draft, ageMin: '', ageMax: '' })} disabled={draft.ageMin === '' && draft.ageMax === ''}>
          {t('journey.clearAge')}
        </Button>
      </div>
      <div className="mt-3 grid gap-3 sm:grid-cols-[1fr_auto] sm:items-end">
        <TextInput label={t('journey.weeks')} inputMode="numeric" maxLength={3} value={draft.weeks} onChange={(weeks) => onChange({ ...draft, weeks })} hint={t('journey.weeksRange', { max: WEEKS_MAX })} />
        <Button onClick={() => onChange({ ...draft, weeks: '' })} disabled={draft.weeks === ''}>
          {t('journey.clearWeeks')}
        </Button>
      </div>

      <div className="mt-4">
        <h3 className="text-sm font-medium">{t('intro.title', { n: frameCount, max: INTRO_MAX })}</h3>
        <p className="mb-2 text-xs text-muted">{t('intro.hint')}</p>
        {frameCount > 0 ? (
          <ul className="mb-2 flex flex-col gap-2">
            {draft.intro.map((frame, index) => {
              const set = (patch: Partial<typeof frame>) => onChange({ ...draft, intro: draft.intro.map((entry) => (entry._k === frame._k ? { ...entry, ...patch } : entry)) });
              const title = t('intro.frame', { n: index + 1 });
              return (
                <ItemCard key={frame._k} title={title} controls={<RowControls index={index} length={frameCount} label={title} minLength={0} onMove={(from, to) => onChange({ ...draft, intro: moved(draft.intro, from, to) })} onRemove={() => onChange({ ...draft, intro: draft.intro.filter((entry) => entry._k !== frame._k) })} />}>
                  <TextArea
                    label={t('intro.say', { n: index + 1 })}
                    hint={<span className="num">{t('count', { n: frame.say.length, max: INTRO_SAY_MAX })}</span>}
                    value={frame.say}
                    maxLength={INTRO_SAY_MAX}
                    rows={2}
                    onChange={(say) => set({ say })}
                  />
                  <MediaPicker kind="IMAGE" label={t('intro.image')} value={frame.imageMediaId} onChange={(imageMediaId) => set({ imageMediaId })} />
                  <MoodSelect value={frame.mood} onChange={(mood) => set({ mood })} />
                </ItemCard>
              );
            })}
          </ul>
        ) : null}
        {frameCount < INTRO_MAX ? <Button onClick={() => onChange({ ...draft, intro: [...draft.intro, { _k: newKey(), say: '', imageMediaId: '', mood: 'HAPPY' }] })}>{t('intro.add')}</Button> : null}
      </div>

      {problem ? (
        <p role="alert" className="mt-3 text-sm text-negative">
          {t(`journey.problem.${problem.code}`, { n: 'n' in problem ? problem.n : 0 })}
        </p>
      ) : null}
    </fieldset>
  );
}
