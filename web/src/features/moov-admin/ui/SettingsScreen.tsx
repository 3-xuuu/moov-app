'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useId, type FormEvent, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { SettingsRow } from '@/shared/ui/SettingsRow';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { RewardsPanels } from './RewardsPanels';

/** Thời hạn mã có giá (C1): đúng 5 khoá của setting `code.credit_cost` (`SettingValidator`). */
const CREDIT_MONTHS = ['1', '3', '6', '9', '12'] as const;

type Setting = components['schemas']['Setting'];
type Values = Record<string, unknown>;

export const SETTINGS_KEY = ['moov-admin', 'settings'] as const;
const MB = 1024 ** 2;

// Giá trị setting là JSON không có kiểu (api trả JsonNode): đọc qua các hàm kiểm tra, không ép kiểu.
function asObject(value: unknown): Values {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? Object.fromEntries(Object.entries(value)) : {};
}
function asInt(value: unknown): number | undefined {
  return typeof value === 'number' && Number.isInteger(value) ? value : undefined;
}
function int(form: FormData, name: string): number {
  return Number.parseInt(String(form.get(name) ?? ''), 10);
}

/**
 * Cài đặt của Moov (platform_settings). Mỗi nhóm một panel và một nút Lưu; giới hạn của từng ô trùng SettingValidator
 * của api, api vẫn kiểm tra lại.
 */
export function SettingsScreen() {
  const t = useTranslations('moovAdmin.settings');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const settings = useQuery({ queryKey: SETTINGS_KEY, queryFn: () => api.get<Setting[]>('/api/moov-admin/settings') });

  const byKey = new Map((settings.data ?? []).map((s) => [s.key ?? '', s]));
  const value = (key: string) => byKey.get(key)?.value;
  const updatedAt = (...keys: string[]) =>
    keys
      .map((k) => byKey.get(k)?.updatedAt)
      .filter((d): d is string => Boolean(d))
      .sort()
      .at(-1);

  const codeCost = asObject(value('code.credit_cost'));
  const minTopup = asObject(value('min_topup'));
  const voices = asObject(value('read_aloud.voices'));
  const quotaBytes = asInt(value('storage.quota_bytes'));

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
      <div className="mt-8 flex max-w-[1040px] flex-col gap-8">
        {settings.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : settings.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(settings.error)}</Notice>
            <Button onClick={() => settings.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (
          <>
            <SettingsRow title={t('codeCost.title')} hint={t('codeCost.hint')}>
              <SettingForm
                updatedAt={updatedAt('code.credit_cost')}
                save={(form) => [
                  [
                    'code.credit_cost',
                    Object.fromEntries(
                      (['OWN', 'LIBRARY'] as const).map((source) => [source, Object.fromEntries(CREDIT_MONTHS.map((m) => [m, int(form, `${source}-${m}`)]))]),
                    ),
                  ],
                ]}
              >
                <div className="grid gap-4">
                  {(['OWN', 'LIBRARY'] as const).map((source) => (
                    <fieldset key={source} className="grid grid-cols-2 gap-3 sm:grid-cols-5">
                      <legend className="col-span-full mb-2 text-sm font-medium">{t(`codeCost.${source}`)}</legend>
                      {CREDIT_MONTHS.map((months) => (
                        <TextField
                          key={months}
                          label={t('codeCost.months', { months })}
                          name={`${source}-${months}`}
                          type="number"
                          inputMode="numeric"
                          min={0}
                          max={1000}
                          step={1}
                          required
                          defaultValue={asInt(asObject(codeCost[source])[months])}
                          className="num"
                        />
                      ))}
                    </fieldset>
                  ))}
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('maxPerBatch.title')} hint={t('maxPerBatch.hint')}>
              <SettingForm updatedAt={updatedAt('code.max_per_batch')} save={(form) => [['code.max_per_batch', int(form, 'maxPerBatch')]]}>
                <TextField label={t('maxPerBatch.label')} name="maxPerBatch" type="number" inputMode="numeric" min={1} max={10000} step={1} required defaultValue={asInt(value('code.max_per_batch'))} className="num max-w-[200px]" />
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('device.title')} hint={t('device.hint')}>
              <SettingForm
                updatedAt={updatedAt('device.max_active', 'device.self_remove_per_year')}
                save={(form) => [
                  ['device.max_active', int(form, 'maxActive')],
                  ['device.self_remove_per_year', int(form, 'selfRemove')],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label={t('device.maxActive')} name="maxActive" type="number" inputMode="numeric" min={1} max={10} step={1} required defaultValue={asInt(value('device.max_active'))} className="num" />
                  <TextField label={t('device.selfRemove')} name="selfRemove" type="number" inputMode="numeric" min={0} max={100} step={1} required defaultValue={asInt(value('device.self_remove_per_year'))} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('quota.title')} hint={t('quota.hint')}>
              <SettingForm
                updatedAt={updatedAt('storage.quota_bytes')}
                save={(form) => [['storage.quota_bytes', Math.round(Number(form.get('quotaMb')) * MB)]]}
              >
                <TextField
                  label={t('quota.label')}
                  name="quotaMb"
                  type="number"
                  inputMode="numeric"
                  min={0}
                  max={1024 * 1024}
                  step={1}
                  required
                  defaultValue={quotaBytes === undefined ? undefined : Math.round(quotaBytes / MB)}
                  className="num max-w-[200px]"
                />
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('parentPulseAi.title')} hint={t('parentPulseAi.hint')}>
              <SettingForm
                updatedAt={updatedAt('parent.pulse_ai_enabled')}
                save={(form) =>
                  (
                    [['parent.pulse_ai_enabled', form.get('parentPulseAi') === 'true']] satisfies Array<[string, unknown]>
                  ).filter(([key, next]) => next !== value(key))
                }
              >
                <div
                  key={updatedAt('parent.pulse_ai_enabled')}
                  className="grid gap-4"
                >
                  <SwitchSelect
                    name="parentPulseAi"
                    label={t('parentPulseAi.switch')}
                    hint={t('parentPulseAi.switchHint')}
                    defaultValue={value('parent.pulse_ai_enabled') === true}
                  />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('aiSwitches.title')} hint={t('aiSwitches.hint')}>
              <SettingForm
                updatedAt={updatedAt(
                  'ai.enabled',
                  'ai.hint_enabled',
                  'ai.pronunciation_enabled',
                  'ai.code_debug_enabled',
                  'ai.project_hint_enabled',
                  'ai.buddy_enabled',
                  'ai.buddy_image_enabled',
                  'ai.stage_speech_enabled',
                  'ai.stage_translate_enabled',
                  'ai.lookup_enabled',
                  'ai.writing_grade_enabled',
                  'ai.writing_practice_enabled',
                  'ai.writing_practice_ielts_toeic_enabled',
                  'ai.speaking_practice_enabled',
                  'ai.speaking_practice_ielts_toeic_enabled',
                )}
                // Chỉ gửi công tắc admin vừa đổi (so với giá trị đang lưu): lưu một công tắc không ghi đè công tắc tổng mà admin khác vừa tắt để cắt chi phí AI, và
                // nhật ký không có thêm dòng "đổi" giữa hai giá trị giống nhau.
                save={(form) =>
                  (
                    [
                      ['ai.enabled', form.get('enabled') === 'true'],
                      ['ai.hint_enabled', form.get('hint') === 'true'],
                      ['ai.pronunciation_enabled', form.get('pronunciation') === 'true'],
                      ['ai.code_debug_enabled', form.get('codeDebug') === 'true'],
                      ['ai.project_hint_enabled', form.get('projectHint') === 'true'],
                      ['ai.buddy_enabled', form.get('buddy') === 'true'],
                      ['ai.buddy_image_enabled', form.get('buddyImage') === 'true'],
                      ['ai.stage_speech_enabled', form.get('stageSpeech') === 'true'],
                      ['ai.stage_translate_enabled', form.get('stageTranslate') === 'true'],
                      ['ai.lookup_enabled', form.get('lookup') === 'true'],
                      ['ai.writing_grade_enabled', form.get('writingGrade') === 'true'],
                      ['ai.writing_practice_enabled', form.get('writingPractice') === 'true'],
                      ['ai.writing_practice_ielts_toeic_enabled', form.get('writingPracticeIeltsToeic') === 'true'],
                      ['ai.speaking_practice_enabled', form.get('speakingPractice') === 'true'],
                      ['ai.speaking_practice_ielts_toeic_enabled', form.get('speakingPracticeIeltsToeic') === 'true'],
                    ] satisfies Array<[string, boolean]>
                  ).filter(([key, next]) => next !== (value(key) === true))
                }
              >
                {/* `key` theo mốc cập nhật: giá trị mới từ máy chủ (admin khác vừa đổi) dựng lại các ô, vì `defaultValue` của ô không điều khiển bị bỏ qua sau lần dựng đầu. */}
                <div
                  key={updatedAt(
                    'ai.enabled',
                    'ai.hint_enabled',
                    'ai.pronunciation_enabled',
                    'ai.code_debug_enabled',
                    'ai.project_hint_enabled',
                    'ai.buddy_enabled',
                    'ai.buddy_image_enabled',
                    'ai.stage_speech_enabled',
                    'ai.stage_translate_enabled',
                    'ai.lookup_enabled',
                    'ai.writing_grade_enabled',
                    'ai.writing_practice_enabled',
                    'ai.writing_practice_ielts_toeic_enabled',
                    'ai.speaking_practice_enabled',
                    'ai.speaking_practice_ielts_toeic_enabled',
                  )}
                  className="grid gap-4 sm:grid-cols-2"
                >
                  <SwitchSelect name="enabled" label={t('aiSwitches.enabled')} hint={t('aiSwitches.enabledHint')} defaultValue={value('ai.enabled') === true} />
                  <SwitchSelect name="hint" label={t('aiSwitches.hintLabel')} hint={t('aiSwitches.hintHint')} defaultValue={value('ai.hint_enabled') === true} />
                  <SwitchSelect name="pronunciation" label={t('aiSwitches.pronunciation')} hint={t('aiSwitches.pronunciationHint')} defaultValue={value('ai.pronunciation_enabled') === true} />
                  <SwitchSelect name="codeDebug" label={t('aiSwitches.codeDebug')} hint={t('aiSwitches.codeDebugHint')} defaultValue={value('ai.code_debug_enabled') === true} />
                  <SwitchSelect name="projectHint" label={t('aiSwitches.projectHint')} hint={t('aiSwitches.projectHintHint')} defaultValue={value('ai.project_hint_enabled') === true} />
                  <SwitchSelect name="buddy" label={t('aiSwitches.buddy')} hint={t('aiSwitches.buddyHint')} defaultValue={value('ai.buddy_enabled') === true} />
                  <SwitchSelect name="buddyImage" label={t('aiSwitches.buddyImage')} hint={t('aiSwitches.buddyImageHint')} defaultValue={value('ai.buddy_image_enabled') === true} />
                  <SwitchSelect name="stageSpeech" label={t('aiSwitches.stageSpeech')} hint={t('aiSwitches.stageSpeechHint')} defaultValue={value('ai.stage_speech_enabled') === true} />
                  <SwitchSelect name="stageTranslate" label={t('aiSwitches.stageTranslate')} hint={t('aiSwitches.stageTranslateHint')} defaultValue={value('ai.stage_translate_enabled') === true} />
                  <SwitchSelect name="lookup" label={t('aiSwitches.lookup')} hint={t('aiSwitches.lookupHint')} defaultValue={value('ai.lookup_enabled') === true} />
                  <SwitchSelect name="writingGrade" label={t('aiSwitches.writingGrade')} hint={t('aiSwitches.writingGradeHint')} defaultValue={value('ai.writing_grade_enabled') === true} />
                  <SwitchSelect name="writingPractice" label={t('aiSwitches.writingPractice')} hint={t('aiSwitches.writingPracticeHint')} defaultValue={value('ai.writing_practice_enabled') === true} />
                  <SwitchSelect name="writingPracticeIeltsToeic" label={t('aiSwitches.writingPracticeIeltsToeic')} hint={t('aiSwitches.writingPracticeIeltsToeicHint')} defaultValue={value('ai.writing_practice_ielts_toeic_enabled') === true} />
                  <SwitchSelect name="speakingPractice" label={t('aiSwitches.speakingPractice')} hint={t('aiSwitches.speakingPracticeHint')} defaultValue={value('ai.speaking_practice_enabled') === true} />
                  <SwitchSelect name="speakingPracticeIeltsToeic" label={t('aiSwitches.speakingPracticeIeltsToeic')} hint={t('aiSwitches.speakingPracticeIeltsToeicHint')} defaultValue={value('ai.speaking_practice_ielts_toeic_enabled') === true} />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('workshopLink.title')} hint={t('workshopLink.hint')}>
              <SettingForm
                updatedAt={updatedAt('workshop.link_publish_enabled')}
                save={(form) =>
                  (
                    [['workshop.link_publish_enabled', form.get('linkPublish') === 'true']] satisfies Array<[string, boolean]>
                  ).filter(([key, next]) => next !== (value(key) === true))
                }
              >
                <div key={updatedAt('workshop.link_publish_enabled')} className="grid gap-4 sm:grid-cols-2">
                  <SwitchSelect name="linkPublish" label={t('workshopLink.label')} hint={t('workshopLink.labelHint')} defaultValue={value('workshop.link_publish_enabled') === true} />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('workshopLimits.title')} hint={t('workshopLimits.hint')}>
              <SettingForm
                updatedAt={updatedAt(
                  'workshop.max_publications_per_student',
                  'workshop.publishes_per_hour',
                  'workshop.rotates_per_hour',
                  'workshop.public_reads_per_minute',
                  'workshop.public_media_reads_per_minute',
                  'workshop.history_keep',
                  'workshop.history_interval_minutes',
                )}
                save={(form) => [
                  ['workshop.max_publications_per_student', int(form, 'maxPublications')],
                  ['workshop.publishes_per_hour', int(form, 'publishesPerHour')],
                  ['workshop.rotates_per_hour', int(form, 'rotatesPerHour')],
                  ['workshop.public_reads_per_minute', int(form, 'readsPerMinute')],
                  ['workshop.public_media_reads_per_minute', int(form, 'mediaReadsPerMinute')],
                  ['workshop.history_keep', int(form, 'historyKeep')],
                  ['workshop.history_interval_minutes', int(form, 'historyInterval')],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label={t('workshopLimits.maxPublications')} hint={t('workshopLimits.maxPublicationsHint')} name="maxPublications" type="number" inputMode="numeric" min={1} max={100} step={1} required defaultValue={asInt(value('workshop.max_publications_per_student'))} className="num" />
                  <TextField label={t('workshopLimits.publishesPerHour')} hint={t('workshopLimits.publishesPerHourHint')} name="publishesPerHour" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('workshop.publishes_per_hour'))} className="num" />
                  <TextField label={t('workshopLimits.rotatesPerHour')} hint={t('workshopLimits.rotatesPerHourHint')} name="rotatesPerHour" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('workshop.rotates_per_hour'))} className="num" />
                  <TextField label={t('workshopLimits.readsPerMinute')} hint={t('workshopLimits.readsPerMinuteHint')} name="readsPerMinute" type="number" inputMode="numeric" min={1} max={100000} step={1} required defaultValue={asInt(value('workshop.public_reads_per_minute'))} className="num" />
                  <TextField label={t('workshopLimits.mediaReadsPerMinute')} hint={t('workshopLimits.mediaReadsPerMinuteHint')} name="mediaReadsPerMinute" type="number" inputMode="numeric" min={1} max={100000} step={1} required defaultValue={asInt(value('workshop.public_media_reads_per_minute'))} className="num" />
                  <TextField label={t('workshopLimits.historyKeep')} hint={t('workshopLimits.historyKeepHint')} name="historyKeep" type="number" inputMode="numeric" min={1} max={50} step={1} required defaultValue={asInt(value('workshop.history_keep'))} className="num" />
                  <TextField label={t('workshopLimits.historyInterval')} hint={t('workshopLimits.historyIntervalHint')} name="historyInterval" type="number" inputMode="numeric" min={0} max={1440} step={1} required defaultValue={asInt(value('workshop.history_interval_minutes'))} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('aiStudio.title')} hint={t('aiStudio.hint')}>
              <SettingForm
                updatedAt={updatedAt('ai.studio_max_items', 'ai.studio_jobs_per_day')}
                save={(form) => [
                  ['ai.studio_max_items', int(form, 'maxItems')],
                  ['ai.studio_jobs_per_day', int(form, 'jobsPerDay')],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label={t('aiStudio.maxItems')} name="maxItems" type="number" inputMode="numeric" min={1} max={20} step={1} required defaultValue={asInt(value('ai.studio_max_items'))} className="num" />
                  <TextField label={t('aiStudio.jobsPerDay')} name="jobsPerDay" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('ai.studio_jobs_per_day'))} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('aiFree.title')} hint={t('aiFree.hint')}>
              <SettingForm
                updatedAt={updatedAt('ai.free_turns_enabled', 'ai.free_daily', 'ai.free_turns_per_code', 'ai.free_writing_per_code', 'ai.free_speaking_per_code')}
                save={(form) => [
                  ['ai.free_turns_enabled', form.get('freeTurns') === 'true'],
                  ['ai.free_daily', int(form, 'freeDaily')],
                  ['ai.free_turns_per_code', int(form, 'freePerCode')],
                  ['ai.free_writing_per_code', int(form, 'freeWriting')],
                  ['ai.free_speaking_per_code', int(form, 'freeSpeaking')],
                ]}
              >
                <div key={updatedAt('ai.free_turns_enabled')} className="grid gap-4 sm:grid-cols-2">
                  <SwitchSelect name="freeTurns" label={t('aiFree.enabled')} hint={t('aiFree.enabledHint')} defaultValue={value('ai.free_turns_enabled') === true} />
                  <TextField label={t('aiFree.daily')} hint={t('aiFree.dailyHint')} name="freeDaily" type="number" inputMode="numeric" min={0} max={200} step={1} required defaultValue={asInt(value('ai.free_daily'))} className="num" />
                  <TextField label={t('aiFree.perCode')} hint={t('aiFree.perCodeHint')} name="freePerCode" type="number" inputMode="numeric" min={0} max={5000} step={1} required defaultValue={asInt(value('ai.free_turns_per_code'))} className="num" />
                  <TextField label={t('aiFree.writing')} hint={t('aiFree.writingHint')} name="freeWriting" type="number" inputMode="numeric" min={0} max={100} step={1} required defaultValue={asInt(value('ai.free_writing_per_code'))} className="num" />
                  <TextField label={t('aiFree.speaking')} hint={t('aiFree.speakingHint')} name="freeSpeaking" type="number" inputMode="numeric" min={0} max={100} step={1} required defaultValue={asInt(value('ai.free_speaking_per_code'))} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('aiStudent.title')} hint={t('aiStudent.hint')}>
              <SettingForm
                updatedAt={updatedAt('ai.cost_hint', 'ai.cost_pronunciation', 'ai.cost_writing_toeic', 'ai.cost_writing_cambridge', 'ai.cost_writing_ielts', 'ai.cost_speaking_toeic', 'ai.cost_speaking_cambridge', 'ai.cost_speaking_ielts', 'ai.cost_code_debug', 'ai.cost_buddy', 'ai.cost_lookup', 'ai.lookup_free_daily', 'ai.lookup_daily_cap', 'ai.lookup_speech_daily_cap', 'ai.hint_max_steps', 'ai.cooldown_seconds', 'ai.daily_cap', 'ai.audio_max_seconds')}
                save={(form) => [
                  ['ai.cost_hint', int(form, 'costHint')],
                  ['ai.cost_pronunciation', int(form, 'costPronunciation')],
                  ['ai.cost_writing_toeic', int(form, 'costWritingToeic')],
                  ['ai.cost_writing_cambridge', int(form, 'costWritingCambridge')],
                  ['ai.cost_writing_ielts', int(form, 'costWritingIelts')],
                  ['ai.cost_speaking_toeic', int(form, 'costSpeakingToeic')],
                  ['ai.cost_speaking_cambridge', int(form, 'costSpeakingCambridge')],
                  ['ai.cost_speaking_ielts', int(form, 'costSpeakingIelts')],
                  ['ai.cost_code_debug', int(form, 'costCodeDebug')],
                  ['ai.cost_buddy', int(form, 'costBuddy')],
                  ['ai.cost_lookup', int(form, 'costLookup')],
                  ['ai.lookup_free_daily', int(form, 'lookupFree')],
                  ['ai.lookup_daily_cap', int(form, 'lookupCap')],
                  ['ai.lookup_speech_daily_cap', int(form, 'lookupSpeechCap')],
                  ['ai.hint_max_steps', int(form, 'hintMaxSteps')],
                  ['ai.cooldown_seconds', int(form, 'cooldown')],
                  ['ai.daily_cap', int(form, 'dailyCap')],
                  ['ai.audio_max_seconds', int(form, 'audioSeconds')],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-3">
                  <TextField label={t('aiStudent.costHint')} name="costHint" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('ai.cost_hint'))} className="num" />
                  <TextField label={t('aiStudent.costPronunciation')} name="costPronunciation" type="number" inputMode="numeric" min={0} max={1000} step={1} required defaultValue={asInt(value('ai.cost_pronunciation'))} className="num" />
                  <TextField label={t('aiStudent.costWritingToeic')} name="costWritingToeic" type="number" inputMode="numeric" min={0} max={1000} step={1} required defaultValue={asInt(value('ai.cost_writing_toeic'))} className="num" />
                  <TextField label={t('aiStudent.costWritingCambridge')} name="costWritingCambridge" type="number" inputMode="numeric" min={0} max={1000} step={1} required defaultValue={asInt(value('ai.cost_writing_cambridge'))} className="num" />
                  <TextField label={t('aiStudent.costWritingIelts')} name="costWritingIelts" type="number" inputMode="numeric" min={0} max={1000} step={1} required defaultValue={asInt(value('ai.cost_writing_ielts'))} className="num" />
                  <TextField label={t('aiStudent.costSpeakingToeic')} name="costSpeakingToeic" type="number" inputMode="numeric" min={0} max={1000} step={1} required defaultValue={asInt(value('ai.cost_speaking_toeic'))} className="num" />
                  <TextField label={t('aiStudent.costSpeakingCambridge')} name="costSpeakingCambridge" type="number" inputMode="numeric" min={0} max={1000} step={1} required defaultValue={asInt(value('ai.cost_speaking_cambridge'))} className="num" />
                  <TextField label={t('aiStudent.costSpeakingIelts')} name="costSpeakingIelts" type="number" inputMode="numeric" min={0} max={1000} step={1} required defaultValue={asInt(value('ai.cost_speaking_ielts'))} className="num" />
                  <TextField label={t('aiStudent.costCodeDebug')} name="costCodeDebug" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('ai.cost_code_debug'))} className="num" />
                  <TextField label={t('aiStudent.costBuddy')} name="costBuddy" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('ai.cost_buddy'))} className="num" />
                  <TextField label={t('aiStudent.costLookup')} name="costLookup" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('ai.cost_lookup'))} className="num" />
                  <TextField label={t('aiStudent.lookupFree')} name="lookupFree" type="number" inputMode="numeric" min={0} max={1000} step={1} required defaultValue={asInt(value('ai.lookup_free_daily'))} className="num" />
                  <TextField label={t('aiStudent.lookupCap')} hint={t('aiStudent.lookupCapHint')} name="lookupCap" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('ai.lookup_daily_cap'))} className="num" />
                  <TextField label={t('aiStudent.lookupSpeechCap')} hint={t('aiStudent.lookupSpeechCapHint')} name="lookupSpeechCap" type="number" inputMode="numeric" min={1} max={1000} step={1} required defaultValue={asInt(value('ai.lookup_speech_daily_cap'))} className="num" />
                  <TextField label={t('aiStudent.hintMaxSteps')} name="hintMaxSteps" type="number" inputMode="numeric" min={1} max={3} step={1} required defaultValue={asInt(value('ai.hint_max_steps'))} className="num" />
                  <TextField label={t('aiStudent.cooldown')} hint={t('aiStudent.cooldownHint')} name="cooldown" type="number" inputMode="numeric" min={0} max={3600} step={1} required defaultValue={asInt(value('ai.cooldown_seconds'))} className="num" />
                  <TextField label={t('aiStudent.dailyCap')} hint={t('aiStudent.dailyCapHint')} name="dailyCap" type="number" inputMode="numeric" min={1} max={10000} step={1} required defaultValue={asInt(value('ai.daily_cap'))} className="num" />
                  <TextField label={t('aiStudent.audioSeconds')} hint={t('aiStudent.audioSecondsHint')} name="audioSeconds" type="number" inputMode="numeric" min={1} max={15} step={1} required defaultValue={asInt(value('ai.audio_max_seconds'))} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('aiRevenue.title')} hint={t('aiRevenue.hint')}>
              <SettingForm
                updatedAt={updatedAt('ai.packs', 'ai.pay_link_hours')}
                save={(form) => [
                  ['ai.packs', parsePacks(String(form.get('packs') ?? ''))],
                  ['ai.pay_link_hours', int(form, 'linkHours')],
                ]}
              >
                <PacksField defaultValue={packsText(value('ai.packs'))} />
                <div className="mt-4 grid gap-4 sm:grid-cols-3">
                  <TextField label={t('aiRevenue.linkHours')} hint={t('aiRevenue.linkHoursHint')} name="linkHours" type="number" inputMode="numeric" min={1} max={720} step={1} required defaultValue={asInt(value('ai.pay_link_hours'))} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('topupPrice.title')} hint={t('topupPrice.hint')}>
              <SettingForm
                updatedAt={updatedAt('topup.vnd_per_credit', 'topup.usd_cents_per_credit', 'topup.packages')}
                save={(form) => [
                  ['topup.vnd_per_credit', int(form, 'vndPerCredit')],
                  ['topup.usd_cents_per_credit', int(form, 'usdCentsPerCredit')],
                  ['topup.packages', parseTopupPackages(String(form.get('packages') ?? ''))],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label={t('topupPrice.vnd')} hint={t('topupPrice.vndHint')} name="vndPerCredit" type="number" inputMode="numeric" min={1} max={10_000_000} step={1} required defaultValue={asInt(value('topup.vnd_per_credit'))} className="num" />
                  <TextField label={t('topupPrice.usdCents')} hint={t('topupPrice.usdCentsHint')} name="usdCentsPerCredit" type="number" inputMode="numeric" min={1} max={1_000_000} step={1} required defaultValue={asInt(value('topup.usd_cents_per_credit'))} className="num" />
                </div>
                <TopupPackagesField defaultValue={topupPackagesText(value('topup.packages'))} />
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('voice.title')} hint={t('voice.hint')}>
              <SettingForm
                updatedAt={updatedAt('read_aloud.chars_per_credit', 'read_aloud.voices')}
                save={(form) => {
                  // Giữ các ngôn ngữ khác có thể đã đặt thẳng trong cấu hình; ô trống là bỏ giọng của ngôn ngữ đó.
                  const others = Object.entries(voices).filter(([lang]) => lang !== 'vi' && lang !== 'en');
                  const named = (['vi', 'en'] as const).map((lang) => [lang, String(form.get(`voice-${lang}`) ?? '').trim()] as const).filter(([, name]) => name !== '');
                  return [
                    ['read_aloud.chars_per_credit', int(form, 'charsPerCredit')],
                    ['read_aloud.voices', Object.fromEntries([...others, ...named])],
                  ];
                }}
              >
                <div className="grid gap-4 sm:grid-cols-2">
                  <TextField label={t('voice.chars')} hint={t('voice.charsHint')} name="charsPerCredit" type="number" inputMode="numeric" min={100} max={1_000_000} step={1} required defaultValue={asInt(value('read_aloud.chars_per_credit'))} className="num" />
                </div>
                <div className="mt-4 grid gap-4 sm:grid-cols-2">
                  <TextField label={t('voice.voiceVi')} hint={t('voice.voiceHint')} name="voice-vi" maxLength={70} spellCheck={false} autoComplete="off" defaultValue={String(voices.vi ?? '')} />
                  <TextField label={t('voice.voiceEn')} name="voice-en" maxLength={70} spellCheck={false} autoComplete="off" defaultValue={String(voices.en ?? '')} />
                </div>
              </SettingForm>
            </SettingsRow>

            <SettingsRow title={t('minTopup.title')} hint={t('minTopup.hint')}>
              <SettingForm
                updatedAt={updatedAt('min_topup')}
                save={(form) => [
                  ['min_topup', { period: String(form.get('period')), credits: int(form, 'credits'), grace_days: int(form, 'graceDays') }],
                ]}
              >
                <div className="grid gap-4 sm:grid-cols-3">
                  <PeriodSelect defaultValue={minTopup.period === 'YEAR' ? 'YEAR' : 'MONTH'} />
                  <TextField label={t('minTopup.credits')} name="credits" type="number" inputMode="numeric" min={0} max={10_000_000} step={1} required defaultValue={asInt(minTopup.credits)} className="num" />
                  <TextField label={t('minTopup.graceDays')} name="graceDays" type="number" inputMode="numeric" min={0} max={365} step={1} required defaultValue={asInt(minTopup.grace_days)} className="num" />
                </div>
              </SettingForm>
            </SettingsRow>

            <RewardsPanels />
          </>
        )}
      </div>
    </>
  );
}

/** Các mức credit trung tâm được nạp: số nguyên cách nhau bằng dấu cách, phẩy hay xuống dòng. Mục sai hình thì thành 0 để api từ chối cả danh sách. */
function parseTopupPackages(text: string): number[] {
  return text
    .split(/[\s,;]+/)
    .filter((item) => item !== '')
    .map((item) => (/^\d+$/.test(item) ? Number(item) : 0));
}

function topupPackagesText(value: unknown): string {
  return Array.isArray(value) ? value.map((item) => asInt(item) ?? '').join(' ') : '';
}

function TopupPackagesField({ defaultValue }: { defaultValue: string }) {
  const t = useTranslations('moovAdmin.settings.topupPrice');
  const id = useId();
  return (
    <div className="mt-4">
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {t('packages')}
      </label>
      <textarea
        id={id}
        name="packages"
        rows={2}
        required
        defaultValue={defaultValue}
        aria-describedby={`${id}-hint`}
        className="num block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
      />
      <p id={`${id}-hint`} className="mt-1.5 text-xs text-muted">
        {t('packagesHint')}
      </p>
    </div>
  );
}

/**
 * Gói Kim cương: mỗi dòng một gói, "số credit  số tiền VND  [giá USD]" (như `300 219000 8.99`). Giá USD (đô la, tối đa hai số lẻ) cho trung tâm ở nước ngoài trả PayPal;
 * bỏ trống thì gói chưa bán ở nước ngoài. Dòng sai hình thì thành gói 0/0 để api từ chối cả danh sách.
 */
function parsePacks(text: string): { credits: number; vnd: number; usd_cents?: number }[] {
  return text
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line !== '')
    .map((line) => {
      const match = /^(\d+)\s*[ ,;:x×]\s*(\d[\d.]*)(?:\s*[ ;:x×]\s*(\d+(?:\.\d{1,2})?))?$/.exec(line);
      if (!match) return { credits: 0, vnd: 0 };
      const pack = { credits: Number(match[1]), vnd: Number(match[2].replaceAll('.', '')) };
      return match[3] ? { ...pack, usd_cents: Math.round(Number(match[3]) * 100) } : pack;
    });
}

function packsText(value: unknown): string {
  if (!Array.isArray(value)) return '';
  return value
    .map((pack) => asObject(pack))
    .map((pack) => `${asInt(pack.credits) ?? ''} ${asInt(pack.vnd) ?? ''}${asInt(pack.usd_cents) != null ? ` ${((asInt(pack.usd_cents) ?? 0) / 100).toFixed(2)}` : ''}`)
    .join('\n');
}

function PacksField({ defaultValue }: { defaultValue: string }) {
  const t = useTranslations('moovAdmin.settings.aiRevenue');
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {t('packs')}
      </label>
      <textarea
        id={id}
        name="packs"
        rows={4}
        required
        defaultValue={defaultValue}
        aria-describedby={`${id}-hint`}
        className="num block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
      />
      <p id={`${id}-hint`} className="mt-1.5 text-xs text-muted">
        {t('packsHint')}
      </p>
    </div>
  );
}

/** Một công tắc bật hoặc tắt (nhãn Bật/Tắt dùng chung của nhóm AI): công tắc tổng (`ai.enabled`) hoặc công tắc riêng của một tính năng. Tắt công tắc nào là ẩn nút của phần đó, kể cả khi api vẫn cấu hình. */
function SwitchSelect({ name, label, hint, defaultValue }: { name: string; label: string; hint: string; defaultValue: boolean }) {
  const t = useTranslations('moovAdmin.settings.aiSwitches');
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {label}
      </label>
      <select id={id} name={name} aria-describedby={`${id}-hint`} defaultValue={defaultValue ? 'true' : 'false'} className="h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base sm:text-sm">
        <option value="true">{t('on')}</option>
        <option value="false">{t('off')}</option>
      </select>
      <p id={`${id}-hint`} className="mt-1.5 text-xs text-muted">
        {hint}
      </p>
    </div>
  );
}

function PeriodSelect({ defaultValue }: { defaultValue: 'MONTH' | 'YEAR' }) {
  const t = useTranslations('moovAdmin.settings.minTopup');
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {t('period')}
      </label>
      <select id={id} name="period" defaultValue={defaultValue} className="h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base sm:text-sm">
        <option value="MONTH">{t('MONTH')}</option>
        <option value="YEAR">{t('YEAR')}</option>
      </select>
    </div>
  );
}

/**
 * Một panel cài đặt: các ô nhập, rồi một nút Lưu ở góc dưới phải. `save` đổi nội dung form thành các cặp (key, giá trị
 * mới); mỗi cặp là một lần PUT, api ghi nhật ký từng lần.
 */
function SettingForm({ updatedAt, save, children }: { updatedAt?: string; save: (form: FormData) => Array<[string, unknown]>; children: ReactNode }) {
  const t = useTranslations('moovAdmin.settings');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const mutation = useMutation({
    mutationFn: (pairs: Array<[string, unknown]>) => Promise.all(pairs.map(([key, value]) => api.put<Setting>(`/api/moov-admin/settings/${key}`, { value }))),
    // Mỗi khoá là một lần gọi riêng: một khoá bị từ chối thì các khoá khác vẫn đã lưu. Luôn đọc lại để mốc cập nhật đúng.
    onSettled: () => queryClient.invalidateQueries({ queryKey: SETTINGS_KEY }),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    mutation.mutate(save(new FormData(event.currentTarget)));
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4">
      {mutation.isError ? <Notice tone="error">{errorText(mutation.error)} {t('partialHint')}</Notice> : null}
      {children}
      <div className="flex flex-wrap items-center justify-end gap-3">
        {mutation.isSuccess ? (
          <span role="status" className="text-sm text-positive">
            {t('saved')}
          </span>
        ) : updatedAt ? (
          <span className="text-xs text-muted">
            {t('updated', { date: format.dateTime(new Date(updatedAt), { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' }) })}
          </span>
        ) : null}
        {/* Năm panel trên một màn hình: nút Lưu là nút viền, không phải năm nút chính màu đen. */}
        <Button type="submit" variant="secondary" pending={mutation.isPending}>
          {t('save')}
        </Button>
      </div>
    </form>
  );
}
