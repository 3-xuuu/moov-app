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
const PASS_MODES = ['PERCENT', 'CORRECT_COUNT'] as const;
const SHOW_ANSWERS = ['AFTER_SUBMIT', 'AFTER_PASS', 'AFTER_LAST_ATTEMPT', 'NEVER'] as const;
const SCORE_COUNTS = ['BEST', 'LAST'] as const;
const DRAW_MODES = ['NONE', 'ALL', 'TAGS'] as const;
function pick<T extends string>(list: readonly T[], value: string | undefined, fallback: T): T {
  return list.find((item) => item === value) ?? fallback;
}
const TAG = /^[A-Za-z0-9_-]{1,30}$/;

/**
 * Vai trò và luật của đề (Nhóm 11, K5a, K5b; Nhóm 12, E2): vai trò trong khung khoá bán lẻ (thử thách chặng, thi thử, thi chứng chỉ, không bắt buộc); luật thi cho MỌI đề: điều kiện đạt (% điểm hay số
 * câu đúng), số lần, giờ chờ, đảo câu và đáp án, lúc cho xem đáp án, lần nào được tính; cách bốc đề (cả đề, bốc n câu ngẫu nhiên, hay theo thẻ nhóm). Lưu bằng CÙNG endpoint `exam-config` với bảng giờ và thang điểm (api ghi đè cả cấu hình), nên luôn gửi kèm phần giờ, thang điểm đang lưu: lưu ở đây không làm mất chúng, và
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
  // Đề CERT chưa có luật thì api tự điền mặc định lúc lưu; các đề khác chỉ có luật khi giáo viên bật.
  const [rulesOn, setRulesOn] = useState(rules != null);
  const [passMode, setPassMode] = useState<(typeof PASS_MODES)[number]>(pick(PASS_MODES, rules?.passMode, 'PERCENT'));
  const [passCount, setPassCount] = useState(rules?.passCount != null ? String(rules.passCount) : '');
  const [showAnswers, setShowAnswers] = useState<(typeof SHOW_ANSWERS)[number]>(pick(SHOW_ANSWERS, rules?.showAnswers, 'AFTER_SUBMIT'));
  const [scoreCounts, setScoreCounts] = useState<(typeof SCORE_COUNTS)[number]>(pick(SCORE_COUNTS, rules?.scoreCounts, 'BEST'));
  const [shuffleQuestions, setShuffleQuestions] = useState(rules?.shuffleQuestions ?? false);
  const [shuffleOptions, setShuffleOptions] = useState(rules?.shuffleOptions ?? false);
  const [pass, setPass] = useState(String(rules?.passScore ?? '70'));
  const [attempts, setAttempts] = useState(rules?.maxAttempts != null ? String(rules.maxAttempts) : '');
  const [wait, setWait] = useState(String(rules?.waitHours ?? '0'));
  const [minDone, setMinDone] = useState(rules?.minLessonsDone != null ? String(rules.minLessonsDone) : '');
  const [needMock, setNeedMock] = useState(rules?.requiresMock ?? false);
  const [drawMode, setDrawMode] = useState<(typeof DRAW_MODES)[number]>(config.draw?.all != null ? 'ALL' : Object.keys(config.draw?.tags ?? {}).length > 0 ? 'TAGS' : 'NONE');
  const [drawAll, setDrawAll] = useState(config.draw?.all != null ? String(config.draw.all) : '');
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
    if (rulesOn) {
      const intOr = (text: string, min: number, max: number): number | null | undefined => {
        if (text.trim() === '') return null;
        return /^\d+$/.test(text.trim()) && Number(text) >= min && Number(text) <= max ? Number(text) : undefined;
      };
      const passScore = intOr(pass, 1, 100);
      const count = intOr(passCount, 1, 1000);
      const maxAttempts = intOr(attempts, 1, 20);
      const waitHours = intOr(wait, 0, 720);
      const minLessonsDone = intOr(minDone, 0, 200);
      if (passMode === 'PERCENT' && passScore == null) return setProblem(t('passInvalid'));
      if (passMode === 'CORRECT_COUNT' && (count == null)) return setProblem(t('passCountInvalid'));
      if (maxAttempts === undefined) return setProblem(t('attemptsInvalid'));
      if (waitHours == null) return setProblem(t('waitInvalid'));
      if (minLessonsDone === undefined) return setProblem(t('minDoneInvalid'));
      if (showAnswers === 'AFTER_LAST_ATTEMPT' && maxAttempts == null) return setProblem(t('lastNeedsAttempts'));
      nextRules = {
        passScore: passScore ?? 70,
        maxAttempts: maxAttempts ?? undefined,
        waitHours,
        // Đề chứng chỉ luôn đòi xong cả khoá (server tự kiểm), không có hai ô này.
        minLessonsDone: role === '' || role === 'CERT' ? undefined : (minLessonsDone ?? undefined),
        requiresMock: role === '' || role === 'CERT' ? false : needMock,
        passMode,
        passCount: passMode === 'CORRECT_COUNT' ? (count ?? undefined) : undefined,
        shuffleQuestions,
        shuffleOptions,
        showAnswers,
        scoreCounts,
      };
    }
    const cleanTags: Record<string, string> = {};
    const drawRules: { tag: string; count: number }[] = [];
    let draw: Draw | undefined;
    if (drawMode === 'ALL') {
      const n = Number(drawAll.trim());
      if (!/^\d+$/.test(drawAll.trim()) || n < 1 || n > 500) return setProblem(t('drawAllInvalid'));
      if (n > activities.length) return setProblem(t('drawAllTooMany', { n: activities.length }));
      draw = { all: n };
    } else if (drawMode === 'TAGS') {
      for (const [id, raw] of liveTags) {
        const tag = raw.trim();
        if (tag === '') continue;
        if (!TAG.test(tag)) return setProblem(t('tagInvalid'));
        cleanTags[id] = tag;
      }
      for (const tag of new Set(Object.values(cleanTags))) {
        const text = (counts[tag] ?? '').trim();
        if (text === '') continue;
        const n = Number(text);
        if (!/^\d+$/.test(text) || n < 1 || n > 100) return setProblem(t('countInvalid', { tag }));
        drawRules.push({ tag, count: n });
      }
      draw = Object.keys(cleanTags).length > 0 ? { tags: cleanTags, rules: drawRules } : undefined;
    }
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
          {role === 'CERT' ? <CertificateRuleToggle courseId={courseId} /> : null}
        </div>

        <fieldset className="flex flex-col gap-3">
          <legend className="text-sm font-medium">{t('limits')}</legend>
          <label className="flex min-h-10 items-center gap-2 text-sm font-medium">
            <input type="checkbox" checked={rulesOn} onChange={(e) => setRulesOn(e.target.checked)} className="size-5 accent-[var(--accent)]" />
            {t('rulesOn')}
          </label>
          <p className="text-xs text-muted">{t(role === 'CERT' ? 'limitsHintCert' : 'limitsHint')}</p>
          {rulesOn ? (
            <>
              <div className="flex flex-wrap gap-x-6 gap-y-3">
                <label className="flex flex-col gap-1 text-sm">{t('passMode')}
                  <select value={passMode} onChange={(e) => setPassMode(pick(PASS_MODES, e.target.value, 'PERCENT'))} className="h-10 min-w-52 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent">
                    {PASS_MODES.map((item) => <option key={item} value={item}>{t(`passModes.${item}`)}</option>)}
                  </select>
                </label>
                {passMode === 'PERCENT' ? (
                  <label className="flex flex-col gap-1 text-sm">{t('pass')}<input inputMode="numeric" maxLength={3} value={pass} onChange={(e) => setPass(e.target.value)} className={inputClass} /></label>
                ) : (
                  <label className="flex flex-col gap-1 text-sm">{t('passCount')}<input inputMode="numeric" maxLength={4} value={passCount} onChange={(e) => setPassCount(e.target.value)} className={inputClass} /></label>
                )}
                <label className="flex flex-col gap-1 text-sm">{t('attempts')}<input inputMode="numeric" maxLength={2} value={attempts} onChange={(e) => setAttempts(e.target.value)} placeholder={t('unlimited')} className={inputClass} /></label>
                <label className="flex flex-col gap-1 text-sm">{t('wait')}<input inputMode="numeric" maxLength={3} value={wait} onChange={(e) => setWait(e.target.value)} className={inputClass} /></label>
                {role !== '' && role !== 'CERT' ? <label className="flex flex-col gap-1 text-sm">{t('minDone')}<input inputMode="numeric" maxLength={3} value={minDone} onChange={(e) => setMinDone(e.target.value)} placeholder={t('none')} className={inputClass} /></label> : null}
              </div>
              <div className="flex flex-wrap gap-x-6 gap-y-3">
                <label className="flex flex-col gap-1 text-sm">{t('showAnswers')}
                  <select value={showAnswers} onChange={(e) => setShowAnswers(pick(SHOW_ANSWERS, e.target.value, 'AFTER_SUBMIT'))} className="h-10 min-w-56 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent">
                    {SHOW_ANSWERS.map((item) => <option key={item} value={item}>{t(`showAnswersOpt.${item}`)}</option>)}
                  </select>
                </label>
                <label className="flex flex-col gap-1 text-sm">{t('scoreCounts')}
                  <select value={scoreCounts} onChange={(e) => setScoreCounts(pick(SCORE_COUNTS, e.target.value, 'BEST'))} className="h-10 min-w-48 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent">
                    {SCORE_COUNTS.map((item) => <option key={item} value={item}>{t(`scoreCountsOpt.${item}`)}</option>)}
                  </select>
                </label>
              </div>
              <div className="flex flex-wrap gap-x-6 gap-y-1">
                <label className="flex min-h-10 items-center gap-2 text-sm font-medium">
                  <input type="checkbox" checked={shuffleQuestions} onChange={(e) => setShuffleQuestions(e.target.checked)} className="size-5 accent-[var(--accent)]" />
                  {t('shuffleQuestions')}
                </label>
                <label className="flex min-h-10 items-center gap-2 text-sm font-medium">
                  <input type="checkbox" checked={shuffleOptions} onChange={(e) => setShuffleOptions(e.target.checked)} className="size-5 accent-[var(--accent)]" />
                  {t('shuffleOptions')}
                </label>
                {role !== '' && role !== 'CERT' ? (
                  <label className="flex min-h-10 items-center gap-2 text-sm font-medium">
                    <input type="checkbox" checked={needMock} onChange={(e) => setNeedMock(e.target.checked)} className="size-5 accent-[var(--accent)]" />
                    {t('needMock')}
                  </label>
                ) : null}
              </div>
            </>
          ) : null}
        </fieldset>

        <fieldset className="flex flex-col gap-3">
          <legend className="text-sm font-medium">{t('draw')}</legend>
          <p className="text-xs text-muted">{t('drawHint')}</p>
          <label className="flex flex-col gap-1 text-sm">{t('drawMode')}
            <select value={drawMode} onChange={(e) => setDrawMode(pick(DRAW_MODES, e.target.value, 'NONE'))} className="h-10 min-w-64 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent">
              {DRAW_MODES.map((item) => <option key={item} value={item}>{t(`drawModes.${item}`)}</option>)}
            </select>
          </label>
          {drawMode === 'ALL' ? (
            <label className="flex items-center gap-3 text-sm">
              <span className="font-medium">{t('drawAllCount')}</span>
              <input inputMode="numeric" maxLength={3} value={drawAll} onChange={(e) => setDrawAll(e.target.value)} className={inputClass} />
              <span className="text-muted">{t('ofPool', { n: activities.length })}</span>
            </label>
          ) : null}
          {drawMode !== 'TAGS' ? null : activities.length === 0 ? (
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
          {drawMode === 'TAGS' && usedTags.length > 0 ? (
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

type CertificateRule = { examOnly?: boolean; hasProject?: boolean };

/**
 * Điều kiện cấp chứng chỉ của KHOÁ (V153), đặt cạnh đề chứng chỉ: khoá có dự án tốt nghiệp thì luôn đòi thi đạt và dự án được duyệt; khoá không có thì phải tick "chỉ cần thi đạt" mới xuất bản
 * và cấp được. Lưu ngay (không theo nút Lưu luật thi): đây là thuộc tính của khoá, không phải của đề.
 */
function CertificateRuleToggle({ courseId }: { courseId: string }) {
  const t = useTranslations('centerAdmin.exam.rules.certificate');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const key = ['admin', 'certificate-rule', courseId] as const;
  const rule = useQuery({ queryKey: key, queryFn: () => api.get<CertificateRule>(`/api/admin/courses/${courseId}/certificate-rule`), staleTime: 0 });
  const save = useMutation({
    mutationFn: (examOnly: boolean) => api.put<CertificateRule>(`/api/admin/courses/${courseId}/certificate-rule`, { examOnly }),
    onSuccess: (data) => queryClient.setQueryData(key, data),
  });
  if (rule.isPending || rule.isError) return null;
  if (rule.data.hasProject) return <p className="mt-2 text-sm font-medium">{t('withProject')}</p>;
  return (
    <div className="mt-2">
      <label className="flex min-h-10 items-center gap-2 text-sm font-medium">
        <input type="checkbox" checked={rule.data.examOnly ?? false} disabled={save.isPending} onChange={(e) => save.mutate(e.target.checked)} className="size-5 accent-[var(--accent)]" />
        {t('examOnly')}
      </label>
      <p className="ml-7 text-xs text-muted">{t(rule.data.examOnly ? 'examOnlyHint' : 'missing')}</p>
      {save.isError ? <div className="mt-2"><Notice tone="error">{errorText(save.error)}</Notice></div> : null}
    </div>
  );
}
