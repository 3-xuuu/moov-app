'use client';

import { useTranslations } from 'next-intl';
import { useId } from 'react';
import { BlocksEditor, TextArea, TextInput } from '../editor/fields';
import type { EditorProps } from '../editor/model';
import { TALK_CUES_MAX, TALK_CUE_LENGTH, TALK_PREP_MAX, TALK_RUBRICS, TALK_SECONDS_MAX, TALK_TASKS, talkHasCues, talkHasInfo, talkTask } from './talkTasks';

const SELECT = 'block h-11 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base';

/**
 * TALK (Nhóm 15, mockup 82-07): một câu nói tự do của đề Speaking. Không có đáp án, không chấm máy: em ghi âm và nghe lại trên máy của em. Hệ thi và dạng đề quyết định ô nào hiện (ý gợi, thông
 * tin cho sẵn, mô tả tranh).
 */
export function TalkEditor({ content, onChange }: EditorProps<'TALK'>) {
  const t = useTranslations('centerAdmin.talk');
  const id = useId();
  const [rubric = '', taskType = ''] = content.task.split('/');
  const tasks = TALK_TASKS.filter((task) => task.rubric === rubric);
  const picture = talkTask(rubric, taskType)?.picture === true;
  const hasImage = content.prompt.some((block) => block.type === 'IMAGE' && block.mediaId !== '');

  return (
    <div className="flex flex-col gap-4">
      <p className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-3 text-sm text-accent-ink">{t('noMachine')}</p>
      <div className="grid gap-3 sm:grid-cols-2">
        <div>
          <label htmlFor={`${id}-rubric`} className="mb-1.5 block text-sm font-medium">{t('rubric')}</label>
          <select
            id={`${id}-rubric`}
            value={rubric}
            onChange={(event) => {
              const first = TALK_TASKS.find((task) => task.rubric === event.target.value);
              onChange({ ...content, task: first ? `${first.rubric}/${first.taskType}` : '' });
            }}
            className={SELECT}
          >
            {rubric ? null : <option value="" />}
            {TALK_RUBRICS.map((value) => (
              <option key={value} value={value}>{t(`rubricNames.${value as 'TOEIC_SW'}`)}</option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor={`${id}-task`} className="mb-1.5 block text-sm font-medium">{t('task')}</label>
          <select id={`${id}-task`} value={taskType} onChange={(event) => onChange({ ...content, task: `${rubric}/${event.target.value}` })} className={SELECT}>
            {tasks.map((task) => (
              <option key={task.taskType} value={task.taskType}>{t(`taskType.${task.taskType}`)}</option>
            ))}
          </select>
        </div>
      </div>
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />
      {picture ? (
        <>
          {hasImage ? null : <p className="rounded-[var(--radius-control)] bg-pill-warning-bg px-3 py-2 text-sm text-pill-warning-ink">{t('pictureNote')}</p>}
          <TextArea label={t('facts')} hint={t('factsHint')} value={content.visualFacts} maxLength={2000} rows={3} onChange={(visualFacts) => onChange({ ...content, visualFacts })} />
        </>
      ) : null}
      {talkHasCues(taskType) ? <TextArea label={t('cues')} hint={t('cuesHint')} value={content.cues} maxLength={TALK_CUES_MAX * (TALK_CUE_LENGTH + 1)} rows={4} onChange={(cues) => onChange({ ...content, cues })} /> : null}
      {talkHasInfo(taskType) ? (
        <>
          <BlocksEditor label={t('info')} blocks={content.info} onChange={(info) => onChange({ ...content, info })} />
          {content.info.some((block) => block.type === 'TEXT' && block.markdown.trim() !== '') ? null : <p className="rounded-[var(--radius-control)] bg-pill-warning-bg px-3 py-2 text-sm text-pill-warning-ink">{t('infoNote')}</p>}
        </>
      ) : null}
      <div className="grid gap-3 sm:grid-cols-2">
        <TextInput label={t('prep')} hint={t('prepHint', { max: TALK_PREP_MAX })} inputMode="numeric" value={content.prepSeconds} maxLength={3} onChange={(prepSeconds) => onChange({ ...content, prepSeconds })} />
        <TextInput label={t('talk')} hint={t('talkHint', { max: TALK_SECONDS_MAX })} inputMode="numeric" value={content.talkSeconds} maxLength={3} onChange={(talkSeconds) => onChange({ ...content, talkSeconds })} />
      </div>
    </div>
  );
}
