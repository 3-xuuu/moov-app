'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';

type Config = components['schemas']['Config'];
type Row = { min: number; score: number };
const SCALES = ['NONE', 'IELTS_BAND', 'TOEIC_SCALED', 'TOEIC_RAW'] as const;
type Scale = (typeof SCALES)[number];
/** `TOEIC_RAW` (TOEIC Viết) cộng điểm thô giáo viên chấm, không có bảng quy đổi (api từ chối bảng khác rỗng). */
const hasTables = (scale: Scale) => scale === 'IELTS_BAND' || scale === 'TOEIC_SCALED';

export const examConfigKey = (courseId: string, lessonId: string) => ['admin', 'exam-config', courseId, lessonId] as const;

/** Bảng quy đổi dạng chữ: mỗi dòng "điểm thô, điểm thang" (dấu phẩy, chấm phẩy, tab hay khoảng trắng đều được; dấu phẩy thập phân kiểu Việt cũng được). */
export function tableToText(rows: { min?: number; score?: number }[] | undefined): string {
  return (rows ?? []).map((row) => `${row.min ?? 0}, ${row.score ?? 0}`).join('\n');
}

/** Đọc bảng quy đổi: dòng trống bị bỏ; dòng sai (không đủ hai số) trả `null` kèm số thứ tự dòng để báo. */
export function textToTable(text: string): { rows: Row[] } | { error: number } {
  const rows: Row[] = [];
  const lines = text.split('\n');
  for (const [index, raw] of lines.entries()) {
    const line = raw.trim();
    if (line === '') continue;
    // Dấu phẩy vừa là dấu ngăn cột vừa là dấu thập phân kiểu Việt: "20, 6,0" tách ở ", " (phẩy rồi khoảng trắng), còn "20,6" (chỉ một phẩy, không khoảng trắng) tách ở dấu phẩy.
    let parts = line.split(/\s*[;\t]\s*|\s*,\s+|\s+/).filter(Boolean);
    if (parts.length === 1 && parts[0].includes(',')) parts = parts[0].split(',');
    if (parts.length !== 2) return { error: index + 1 };
    const min = Number(parts[0].replace(',', '.'));
    const score = Number(parts[1].replace(',', '.'));
    if (!Number.isInteger(min) || !Number.isFinite(score)) return { error: index + 1 };
    rows.push({ min, score });
  }
  return { rows };
}

/**
 * Cấu hình đề IELTS/TOEIC (B25, A12): giờ riêng từng phần (đề làm lần lượt từng phần, hết giờ phần nào khoá phần đó) và thang điểm với bảng quy đổi điểm thô sang
 * điểm thang từng phần. Tên phần lấy từ các bài tập của đề (thứ tự xuất hiện); phần Writing không cần bảng (giáo viên chấm), Speaking không quy điểm. Api kiểm tra
 * mọi thứ khi lưu và khi xuất bản (các phần phải khớp đúng với phần của bài tập). Điểm thô của phần là tổng điểm bài tập chấm được.
 */
export function ExamConfigPanel({ courseId, lessonId, sectionNames, hasGeneralActivities, onSaved }: { courseId: string; lessonId: string; sectionNames: string[]; hasGeneralActivities: boolean; onSaved: () => void }) {
  const t = useTranslations('centerAdmin.exam.config');
  const config = useQuery({ queryKey: examConfigKey(courseId, lessonId), queryFn: () => api.get<Config>(`/api/admin/courses/${courseId}/lessons/${lessonId}/exam-config`), staleTime: 0, gcTime: 0 });
  if (config.isPending) return <p className="text-sm text-muted">…</p>;
  if (config.isError || !config.data) return <LoadError error={config.error} message={t('loadFailed')} onRetry={() => void config.refetch()} />;
  return <ConfigForm courseId={courseId} lessonId={lessonId} sectionNames={sectionNames} hasGeneralActivities={hasGeneralActivities} config={config.data} onSaved={onSaved} />;
}

function ConfigForm({ courseId, lessonId, sectionNames, hasGeneralActivities, config, onSaved }: { courseId: string; lessonId: string; sectionNames: string[]; hasGeneralActivities: boolean; config: Config; onSaved: () => void }) {
  const t = useTranslations('centerAdmin.exam.config');
  const queryClient = useQueryClient();
  const savedMinutes = new Map((config.sections ?? []).map((section) => [section.name ?? '', section.minutes ?? 0]));
  const [timed, setTimed] = useState((config.sections ?? []).length > 0);
  const [minutes, setMinutes] = useState<Record<string, string>>(() => Object.fromEntries(sectionNames.map((name) => [name, String(savedMinutes.get(name) ?? 30)])));
  const [scale, setScale] = useState<Scale>((SCALES.find((item) => item === config.scoreScale) ?? 'NONE'));
  const [tables, setTables] = useState<Record<string, string>>(() => Object.fromEntries(sectionNames.map((name) => [name, tableToText(config.scoreTable?.[name])])));
  const [problem, setProblem] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: (body: Config) =>
      api.put<Config>(`/api/admin/courses/${courseId}/lessons/${lessonId}/exam-config`, body),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: examConfigKey(courseId, lessonId) });
      onSaved();
    },
  });

  function submit() {
    setProblem(null);
    const sections: { name: string; minutes: number }[] = [];
    if (timed) {
      for (const name of sectionNames) {
        const value = minutes[name]?.trim() ?? '';
        const n = Number(value);
        if (!/^\d+$/.test(value) || n < 1 || n > 300) return setProblem(t('minutesInvalid', { name }));
        sections.push({ name, minutes: n });
      }
      if (sections.reduce((sum, section) => sum + section.minutes, 0) > 300) return setProblem(t('totalTooLong'));
    }
    const scoreTable: Record<string, Row[]> = {};
    if (hasTables(scale)) {
      for (const name of sectionNames) {
        const text = tables[name] ?? '';
        if (text.trim() === '') continue;
        const parsed = textToTable(text);
        if ('error' in parsed) return setProblem(t('tableLine', { name, line: parsed.error }));
        scoreTable[name] = parsed.rows;
      }
    }
    // Gửi kèm vai trò, luật thi và luật bốc đang lưu: api ghi đè cả cấu hình, không có chúng thì bị xoá (chúng sửa ở ExamRulesPanel).
    save.mutate({ sections, scoreScale: scale, scoreTable, role: config.role, rules: config.rules, draw: config.draw });
  }

  return (
    <section aria-labelledby="exam-config-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <h2 id="exam-config-title" className="text-base font-semibold">
        {t('title')}
      </h2>
      <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
      {sectionNames.length === 0 ? (
        <p className="mt-3 text-sm text-muted">{t('noSections')}</p>
      ) : (
        <div className="mt-4 flex flex-col gap-5">
          <div>
            <label className="flex min-h-10 items-center gap-2 text-sm font-medium">
              <input type="checkbox" checked={timed} onChange={(event) => setTimed(event.target.checked)} className="size-5 accent-[var(--accent)]" />
              {t('timed')}
            </label>
            <p className="ml-7 text-xs text-muted">{t('timedHint')}</p>
            {timed && hasGeneralActivities ? <p className="mt-2 ml-7 text-xs text-negative">{t('generalWarning')}</p> : null}
            {timed ? (
              <ul className="mt-2 ml-7 flex flex-col gap-2">
                {sectionNames.map((name, index) => (
                  <li key={name} className="flex items-center gap-3">
                    <span className="num w-6 text-sm text-muted">{index + 1}.</span>
                    <label htmlFor={`minutes-${index}`} className="min-w-28 text-sm font-medium">
                      {name}
                    </label>
                    <input
                      id={`minutes-${index}`}
                      inputMode="numeric"
                      maxLength={3}
                      value={minutes[name] ?? ''}
                      onChange={(event) => setMinutes({ ...minutes, [name]: event.target.value })}
                      className="num h-10 w-20 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
                    />
                    <span className="text-sm text-muted">{t('minutesUnit')}</span>
                  </li>
                ))}
              </ul>
            ) : null}
          </div>

          <div>
            <label htmlFor="exam-scale" className="mb-1 block text-sm font-medium">
              {t('scale')}
            </label>
            <select
              id="exam-scale"
              value={scale}
              onChange={(event) => setScale(SCALES.find((item) => item === event.target.value) ?? 'NONE')}
              className="h-10 min-w-56 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent"
            >
              {SCALES.map((item) => (
                <option key={item} value={item}>
                  {t(`scales.${item}`)}
                </option>
              ))}
            </select>
            {hasTables(scale) ? (
              <div className="mt-3 flex flex-col gap-3">
                <p className="text-xs text-muted">{t(scale === 'IELTS_BAND' ? 'tableHintIelts' : 'tableHintToeic')}</p>
                {sectionNames.map((name, index) => (
                  <div key={name}>
                    <label htmlFor={`table-${index}`} className="mb-1 block text-sm font-medium">
                      {t('tableFor', { name })}
                    </label>
                    <textarea
                      id={`table-${index}`}
                      rows={4}
                      spellCheck={false}
                      value={tables[name] ?? ''}
                      onChange={(event) => setTables({ ...tables, [name]: event.target.value })}
                      placeholder={t('tablePlaceholder')}
                      className="num block w-full max-w-sm rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 font-mono text-sm outline-none focus:border-accent"
                    />
                  </div>
                ))}
              </div>
            ) : null}
          </div>

          {problem ? <p role="alert" className="text-sm text-negative">{problem}</p> : null}
          {save.isError ? <ErrorNotice error={save.error} /> : null}
          {save.isSuccess ? <Notice tone="success">{t('saved')}</Notice> : null}
          <div>
            <Button variant="primary" pending={save.isPending} onClick={submit}>
              {t('save')}
            </Button>
          </div>
        </div>
      )}
    </section>
  );
}
