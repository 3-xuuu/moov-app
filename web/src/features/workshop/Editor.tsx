'use client';

import dynamic from 'next/dynamic';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { BlocksEditor, Checkbox, ExplanationField, MediaPicker, TextInput } from '@/features/activities/editor/fields';
import { GuideEditor } from '@/features/activities/editor/GuideEditor';
import type { EditorProps } from '@/features/activities/editor/model';
import { useWorkshopLabels } from './AppBuilderPlayer';
import { Designer } from './Designer';
import { COMPONENT_DEFS, COMPONENT_TYPES, SCREEN, checkBlocks, screensOf, type Project } from './model';
import { RunnerView } from './RunnerView';

const BlocksWorkspace = dynamic(() => import('./BlocksWorkspace'), { ssr: false, loading: () => <div className="h-[420px] animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none" /> });

/** Sự kiện chọn làm điều kiện bắt buộc (loại thành phần và sự kiện, như api `AppProjects.EVENTS`). */
const RUBRIC_EVENTS = ['Screen.Initialize', ...Object.entries(COMPONENT_DEFS).flatMap(([type, def]) => def.events.map((event) => `${type}.${event}`))];

type Tab = 'design' | 'blocks' | 'run';

/**
 * APP_BUILDER (A14): giáo viên viết đề, soạn DỰ ÁN MẪU (học sinh bắt đầu từ đó) bằng chính bộ thiết kế, khối và chạy thử của học sinh, đặt rubric (thành phần bắt buộc, sự kiện
 * bắt buộc, số khối tối thiểu) và chọn ảnh, âm thanh của bài (học sinh chỉ dùng được những media này, không tải file lên). Api kiểm chặt dự án mẫu lúc lưu (`AppProjects`);
 * bài chỉ lưu khi dự án mẫu không có lỗi khối. Chưa có frame Figma cho màn này (plan mục 4.6): dựng theo ngôn ngữ giao diện hiện có của Studio.
 */
export function AppBuilderEditor({ content, onChange }: EditorProps<'APP_BUILDER'>) {
  const t = useTranslations('centerAdmin.activityEditor.appBuilder');
  const labels = useWorkshopLabels();
  const [tab, setTab] = useState<Tab>('design');
  const [blocksOpened, setBlocksOpened] = useState(false);
  const [selected, setSelected] = useState<string | null>(null);
  const [screen, setScreen] = useState(SCREEN);
  const check = checkBlocks(content.project);
  const assets = [
    ...content.imageMediaIds.filter((id) => id !== '').map((id) => ({ id, kind: 'IMAGE' as const, url: null })),
    ...content.audioMediaIds.filter((id) => id !== '').map((id) => ({ id, kind: 'AUDIO' as const, url: null })),
  ];
  const setProject = (project: Project) => onChange({ ...content, project });
  const toggle = <T extends string>(list: T[], value: T, on: boolean): T[] => (on ? [...list.filter((item) => item !== value), value] : list.filter((item) => item !== value));

  return (
    <div className="flex flex-col gap-5">
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('projectTitle')}</h3>
        <p className="text-xs text-muted">{t('projectHint')}</p>
        <div role="tablist" aria-label={t('tabs')} className="flex gap-1">
          {(['design', 'blocks', 'run'] as const).map((id) => (
            <button key={id} type="button" role="tab" aria-selected={tab === id} onClick={() => {
              setTab(id);
              if (id === 'blocks') setBlocksOpened(true);
            }} className={`min-h-10 rounded-lg border-b-4 px-4 text-sm font-semibold ${tab === id ? 'border-primary bg-accent-soft text-accent-ink' : 'border-transparent bg-surface hover:bg-raised'}`}>
              {t(`tab.${id}`)}
            </button>
          ))}
        </div>
        <p role="status" className="num text-sm text-muted">{t('checkSummary', { errors: check.errors, warnings: check.warnings })}</p>
        {tab === 'design' ? <Designer project={content.project} onChange={setProject} assets={assets} selected={selected} onSelect={setSelected} picked={screen} onPickScreen={setScreen} /> : null}
        {blocksOpened ? (
          <div hidden={tab !== 'blocks'}>
          <BlocksWorkspace
            key={`blocks:${content.project.design.components.map((component) => `${component.id}/${component.type}`).join(',')}:${screensOf(content.project.design).join('+')}`}
            design={content.project.design}
            blocks={content.project.blocks}
            labels={labels}
            onBlocks={(blocks) => {
              if (JSON.stringify(blocks) !== JSON.stringify(content.project.blocks)) setProject({ design: content.project.design, blocks });
            }}
            ariaLabel={t('blocksWorkspace')}
          />
          </div>
        ) : null}
        {tab === 'run' ? <RunnerView project={content.project} assets={assets} sensorsAllowed /> : null}
      </section>

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('rubricTitle')}</h3>
        <p className="text-xs text-muted">{t('rubricHint')}</p>
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1 text-sm font-medium">{t('requiredComponents')}</legend>
          <div className="grid gap-2 sm:grid-cols-3">
            {COMPONENT_TYPES.map((type) => (
              <Checkbox key={type} label={t(`type.${type}`)} checked={content.requiredComponents.includes(type)} onChange={(on) => onChange({ ...content, requiredComponents: toggle(content.requiredComponents, type, on) })} />
            ))}
          </div>
        </fieldset>
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1 text-sm font-medium">{t('requiredEvents')}</legend>
          <div className="grid gap-2 sm:grid-cols-2">
            {RUBRIC_EVENTS.map((event) => (
              <Checkbox key={event} label={event} checked={content.requiredEvents.includes(event)} onChange={(on) => onChange({ ...content, requiredEvents: toggle(content.requiredEvents, event, on) })} />
            ))}
          </div>
        </fieldset>
        <div className="sm:max-w-xs">
          <TextInput label={t('minBlocks')} hint={t('minBlocksHint')} inputMode="numeric" maxLength={3} value={content.minBlocks} onChange={(minBlocks) => onChange({ ...content, minBlocks })} />
        </div>
      </section>

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('assetsTitle')}</h3>
        <p className="text-xs text-muted">{t('assetsHint')}</p>
        {(['IMAGE', 'AUDIO'] as const).map((kind) => {
          const ids = kind === 'IMAGE' ? content.imageMediaIds : content.audioMediaIds;
          const set = (next: string[]) => onChange(kind === 'IMAGE' ? { ...content, imageMediaIds: next } : { ...content, audioMediaIds: next });
          return (
            <div key={kind} className="flex flex-col gap-2">
              {ids.map((id, index) => (
                <div key={`${kind}${index}`} className="flex items-end gap-2">
                  <div className="min-w-0 flex-1">
                    <MediaPicker kind={kind} value={id} onChange={(value) => set(ids.map((item, i) => (i === index ? value : item)))} label={t(kind === 'IMAGE' ? 'imageN' : 'audioN', { n: index + 1 })} />
                  </div>
                  <button type="button" onClick={() => set(ids.filter((_, i) => i !== index))} className="min-h-11 rounded-lg border border-control px-3 text-sm text-negative hover:bg-raised">
                    {t('remove')}
                  </button>
                </div>
              ))}
              {ids.length < 10 ? (
                <button type="button" onClick={() => set([...ids, ''])} className="inline-flex h-10 w-fit items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised">
                  {t(kind === 'IMAGE' ? 'addImage' : 'addAudio')}
                </button>
              ) : null}
            </div>
          );
        })}
      </section>

      <GuideEditor kind="APP_BUILDER" guide={content.guide} onChange={(guide) => onChange({ ...content, guide })} />
      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
