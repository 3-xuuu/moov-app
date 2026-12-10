'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { examConfigKey } from './ExamConfigPanel';

type Config = components['schemas']['Config'];
type Draw = components['schemas']['ExamDrawConfig'];
const ROLES = ['', 'CHECKPOINT', 'MOCK', 'CERT'] as const;
type Role = (typeof ROLES)[number];
const TAG = /^[A-Za-z0-9_-]{1,30}$/;

/**
 * Vai trò và luật của đề trong khung khoá bán lẻ (Nhóm 11, K5a, K5b): thử thách chặng, thi thử, thi chứng chỉ; điểm đạt, số lần, giờ chờ, điều kiện mở; thẻ nhóm của từng bài và luật bốc "lấy n câu
 * từ nhóm này". Lưu bằng CÙNG endpoint `exam-config` với bảng giờ và thang điểm (api ghi đè cả cấu hình), nên luôn gửi kèm phần giờ, thang điểm đang lưu: lưu ở đây không làm mất chúng, và
 * `ExamConfigPanel` cũng gửi kèm vai trò, luật, bốc.
 */
export function ExamRulesPanel({ courseId, lessonId, activities, onSaved }: { courseId: string; lessonId: string; activities: { id?: string; title?: string }[]; onSaved: () => void }) {
  const t = useTranslations('centerAdmin.exam.rules');
  const config = useQuery({ queryKey: examConfigKey(courseId, lessonId), queryFn: () => api.get<Config>(`/api/admin/courses/${courseId}/lessons/${lessonId}/exam-config`) });
  if (config.isPending) return <p className="text-sm text-muted">…</p>;
  if (config.isError || !config.data) return <Notice tone="error">{t('loadFailed')}</Notice>;
  return <RulesForm courseId={courseId} lessonId={lessonId} activities={activities} config={config.data} onSaved={onSaved} />;
}

const inputClass =
  'num h-10 w-24 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track';

function RulesForm({ courseId, lessonId, activities, config, onSaved }: { courseId: string; lessonId: string; activities: { id?: string; title?: string }[]; config: Config; onSaved: () => void }) {
  const t = useTranslations('centerAdmin.exam.rules');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [role, setRole] = useState<Role>(ROLES.find((item) => item === config.role) ?? '');
  const rules = config.rules;
  const [pass, setPass] = useState(String(rules?.passScore ?? ''));
  const [attempts, setAttempts] = useState(rules?.maxAttempts != null ? String(rules.maxAttempts) : '');
  const [wait, setWait] = useState(String(rules?.waitHours ?? (role === 'CERT' ? '' : '0')));
  const [minDone, setMinDone] = useState(rules?.minLessonsDone != null ? String(rules.minLessonsDone) : '');
  const [needMock, setNeedMock] = useState(rules?.requiresMock ?? false);
  const [tags, setTags] = useState<Record<string, string>>(() => ({ ...(config.draw?.tags ?? {}) }));
  const [counts, setCounts] = useState<Record<string, string>>(() => Object.fromEntries((config.draw?.rules ?? []).map((rule) => [rule.tag ?? '', String(rule.count ?? '')])));
  const [problem, setProblem] = useState<string | null>(null);

  const save = useMutation({
    mutationFn: (body: Config) => api.put<Config>(`/api/admin/courses/${courseId}/lessons/${lessonId}/exam-config`, body),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: examConfigKey(courseId, lessonId) });
      onSaved();
    },
  });

  // Chỉ thẻ của bài tập CÒN trong đề: thẻ mồ côi (bài đã xoá) không tính vào nhóm, không gửi đi, không đẻ ra luật bốc cho nhóm rỗng.
  const liveIds = new Set(activities.map((activity) => activity.id ?? ''));
  const liveTags = Object.entries(tags).filter(([id]) => liveIds.has(id));
  const usedTags = [...new Set(liveTags.map(([, tag]) => tag.trim()).filter(Boolean))];

  function submit() {
    setProblem(null);
    let nextRules: Config['rules'];
    // Có điền giới hạn mà bỏ trống điểm đạt: báo thay vì để api lặng lẽ điền mặc định đè lên số vừa nhập (đề CERT).
    if (role !== '' && pass.trim() === '' && (attempts.trim() !== '' || minDone.trim() !== '' || needMock || (wait.trim() !== '' && wait.trim() !== '0'))) return setProblem(t('passInvalid'));
    if (role !== '' && pass.trim() !== '') {
      const intOr = (text: string, min: number, max: number): number | null | undefined => {
        if (text.trim() === '') return null;
        return /^\d+$/.test(text.trim()) && Number(text) >= min && Number(text) <= max ? Number(text) : undefined;
      };
      const passScore = intOr(pass, 1, 100);
      const maxAttempts = intOr(attempts, 1, 20);
      const waitHours = intOr(wait, 0, 720);
      const minLessonsDone = intOr(minDone, 0, 200);
      if (passScore == null) return setProblem(t('passInvalid'));
      if (maxAttempts === undefined) return setProblem(t('attemptsInvalid'));
      if (waitHours == null) return setProblem(t('waitInvalid'));
      if (minLessonsDone === undefined) return setProblem(t('minDoneInvalid'));
      nextRules = { passScore, maxAttempts: maxAttempts ?? undefined, waitHours, minLessonsDone: minLessonsDone ?? undefined, requiresMock: needMock };
    }
    const cleanTags: Record<string, string> = {};
    for (const [id, raw] of liveTags) {
      const tag = raw.trim();
      if (tag === '') continue;
      if (!TAG.test(tag)) return setProblem(t('tagInvalid'));
      cleanTags[id] = tag;
    }
    const drawRules: { tag: string; count: number }[] = [];
    for (const tag of new Set(Object.values(cleanTags))) {
      const text = (counts[tag] ?? '').trim();
      if (text === '') continue;
      const n = Number(text);
      if (!/^\d+$/.test(text) || n < 1 || n > 100) return setProblem(t('countInvalid', { tag }));
      drawRules.push({ tag, count: n });
    }
    const draw: Draw | undefined = Object.keys(cleanTags).length > 0 ? { tags: cleanTags, rules: drawRules } : undefined;
    save.mutate({ sections: config.sections ?? [], scoreScale: config.scoreScale ?? 'NONE', scoreTable: config.scoreTable ?? {}, role: role === '' ? undefined : role, rules: nextRules, draw });
  }

  return (
    <section aria-labelledby="exam-rules-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <h2 id="exam-rules-title" className="text-base font-semibold">{t('title')}</h2>
      <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
      <div className="mt-4 flex flex-col gap-5">
        <div>
          <label htmlFor="exam-role" className="mb-1 block text-sm font-medium">{t('role')}</label>
          <select id="exam-role" value={role} onChange={(e) => setRole(ROLES.find((item) => item === e.target.value) ?? '')} className="h-10 min-w-56 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent">
            {ROLES.map((item) => (
              <option key={item} value={item}>{t(`roles.${item === '' ? 'NONE' : item}`)}</option>
            ))}
          </select>
          <p className="mt-1 text-xs text-muted">{t(`roleHint.${role === '' ? 'NONE' : role}`)}</p>
        </div>

        {role !== '' ? (
          <fieldset className="flex flex-col gap-3">
            <legend className="text-sm font-medium">{t('limits')}</legend>
            <p className="text-xs text-muted">{t(role === 'CERT' ? 'limitsHintCert' : 'limitsHint')}</p>
            <div className="flex flex-wrap gap-x-6 gap-y-3">
              <label className="flex flex-col gap-1 text-sm">{t('pass')}<input inputMode="numeric" maxLength={3} value={pass} onChange={(e) => setPass(e.target.value)} className={inputClass} /></label>
              <label className="flex flex-col gap-1 text-sm">{t('attempts')}<input inputMode="numeric" maxLength={2} value={attempts} onChange={(e) => setAttempts(e.target.value)} placeholder={t('unlimited')} className={inputClass} /></label>
              <label className="flex flex-col gap-1 text-sm">{t('wait')}<input inputMode="numeric" maxLength={3} value={wait} onChange={(e) => setWait(e.target.value)} className={inputClass} /></label>
              <label className="flex flex-col gap-1 text-sm">{t('minDone')}<input inputMode="numeric" maxLength={3} value={minDone} onChange={(e) => setMinDone(e.target.value)} placeholder={t('none')} className={inputClass} /></label>
            </div>
            <label className="flex min-h-10 items-center gap-2 text-sm font-medium">
              <input type="checkbox" checked={needMock} onChange={(e) => setNeedMock(e.target.checked)} className="size-5 accent-[var(--accent)]" />
              {t('needMock')}
            </label>
          </fieldset>
        ) : null}

        <fieldset className="flex flex-col gap-3">
          <legend className="text-sm font-medium">{t('draw')}</legend>
          <p className="text-xs text-muted">{t('drawHint')}</p>
          {activities.length === 0 ? (
            <p className="text-sm text-muted">{t('noActivities')}</p>
          ) : (
            <ul className="flex flex-col gap-2">
              {activities.map((activity, index) => (
                <li key={activity.id} className="flex items-center gap-3">
                  <span className="num w-6 text-sm text-muted">{index + 1}.</span>
                  <span className="min-w-0 flex-1 truncate text-sm">{activity.title}</span>
                  <label className="sr-only" htmlFor={`tag-${index}`}>{t('tagFor', { n: index + 1 })}</label>
                  <input id={`tag-${index}`} maxLength={30} value={tags[activity.id ?? ''] ?? ''} onChange={(e) => setTags({ ...tags, [activity.id ?? '']: e.target.value })} placeholder={t('tag')} className="h-10 w-32 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent" />
                </li>
              ))}
            </ul>
          )}
          {usedTags.length > 0 ? (
            <div className="flex flex-col gap-2">
              <p className="text-sm font-medium">{t('pick')}</p>
              {usedTags.map((tag) => {
                const size = liveTags.filter(([, x]) => x.trim() === tag).length;
                return (
                  <label key={tag} className="flex items-center gap-3 text-sm">
                    <span className="min-w-28 font-medium">{tag}</span>
                    <input inputMode="numeric" maxLength={3} value={counts[tag] ?? ''} onChange={(e) => setCounts({ ...counts, [tag]: e.target.value })} placeholder={t('all')} className={inputClass} />
                    <span className="text-muted">{t('ofPool', { n: size })}</span>
                  </label>
                );
              })}
            </div>
          ) : null}
        </fieldset>

        {problem ? <p role="alert" className="text-sm text-negative">{problem}</p> : null}
        {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
        {save.isSuccess ? <Notice tone="success">{t('saved')}</Notice> : null}
        <div>
          <Button variant="primary" pending={save.isPending} onClick={submit}>{t('save')}</Button>
        </div>
      </div>
    </section>
  );
}
