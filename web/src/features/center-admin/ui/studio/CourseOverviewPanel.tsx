'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { TextArea, TextInput } from '@/features/activities/editor/fields';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { courseKey } from './courseTree';

type Item = { title: string; body: string };
type Stage = { id: string; title: string; theme: string | null; outcome: string | null };
type Lists = { badges: Item[]; skills: Item[]; certificate: Item[]; parentTools: Item[] };
type View = { language: string; baseLanguage: string; stages: Stage[]; lists: Lists; baseStages: Stage[]; baseLists: Lists; placeholders: string[]; description: string | null; baseDescription: string | null };

/** Khớp `CourseOverviewService` (V139). */
const LIMITS = { badges: 2, skills: 5, certificate: 4, parentTools: 4 } as const;
const TITLE_MAX = 120;
const BODY_MAX = 300;
const THEME_MAX = 120;
const OUTCOME_MAX = 240;
const DESCRIPTION_MAX = 2000;
const LIST_KEYS = ['badges', 'skills', 'certificate', 'parentTools'] as const;
type ListKey = (typeof LIST_KEYS)[number];

const overviewKey = (courseId: string, language: string) => ['admin', 'course-overview', courseId, language] as const;

/**
 * Giới thiệu khoá (V139): chủ đề và "sau chặng này" của từng chặng, nhãn, kỹ năng, điều kiện chứng chỉ, tính năng phụ huynh, theo từng ngôn ngữ của khoá. Chữ không nằm trong bản
 * xuất bản nên lưu là có hiệu lực ngay ở trang phụ huynh và trang giới thiệu trong app, không cần xuất bản lại. Con số viết bằng chỗ giữ chỗ để server điền từ cây khoá.
 */
export function CourseOverviewPanel({ courseId, languages }: { courseId: string; languages: string[] }) {
  const t = useTranslations('centerAdmin.studio.overview');
  const tLang = useTranslations('centerAdmin.studio.languages');
  const [language, setLanguage] = useState(languages[0] ?? 'vi');
  // Ngôn ngữ đã mở thì giữ form (chỉ ẩn): chuyển qua lại không được xoá chữ chưa lưu.
  const [opened, setOpened] = useState([language]);

  return (
    <section aria-labelledby="course-overview-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <h2 id="course-overview-title" className="text-lg font-semibold">{t('title')}</h2>
      <p className="mt-2 text-xs text-muted">{t('hint')}</p>
      {languages.length > 1 ? (
        <div role="radiogroup" aria-label={t('language')} className="mt-3 flex flex-wrap gap-2">
          {languages.map((code) => (
            <Button key={code} role="radio" aria-checked={code === language} variant={code === language ? 'primary' : 'secondary'}
              onClick={() => { setLanguage(code); setOpened((list) => (list.includes(code) ? list : [...list, code])); }}>
              {tLang(code as 'en' | 'vi')}
            </Button>
          ))}
        </div>
      ) : null}
      {opened.map((code) => (
        <div key={`${courseId}|${code}`} hidden={code !== language}>
          <LanguageForm courseId={courseId} language={code} />
        </div>
      ))}
    </section>
  );
}

function LanguageForm({ courseId, language }: { courseId: string; language: string }) {
  const t = useTranslations('centerAdmin.studio.overview');
  const errorText = useErrorMessage();
  // Không giữ cache: form chỉ nạp một lần, quay lại sau khi sửa cây khoá phải thấy chặng mới.
  const view = useQuery({ queryKey: overviewKey(courseId, language), queryFn: () => api.get<View>(`/api/admin/courses/${courseId}/overview?language=${encodeURIComponent(language)}`), gcTime: 0 });
  // Đã có dữ liệu thì một lần tải lại hỏng không được gỡ form đang gõ.
  if (view.data) return <OverviewForm courseId={courseId} data={view.data} />;
  if (view.isError) return <div className="mt-3"><Notice tone="error">{errorText(view.error)}</Notice></div>;
  return <p role="status" className="mt-3 text-sm text-muted">{t('loading')}</p>;
}

function OverviewForm({ courseId, data }: { courseId: string; data: View }) {
  const t = useTranslations('centerAdmin.studio.overview');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const translated = data.language !== data.baseLanguage;
  const [stages, setStages] = useState(data.stages);
  const [lists, setLists] = useState(data.lists);
  const [saved, setSaved] = useState(false);
  // `loaded` là chữ lúc nạp vào ô (hay vừa lưu), không phải `data` mới nhất: so với `data` thì ô chưa sửa cũng bị coi là đã sửa khi nơi khác đổi mô tả, rồi đè lên chữ mới.
  const [description, setDescription] = useState(() => ({ value: data.description ?? '', loaded: data.description ?? '' }));
  const [badPlaceholder, setBadPlaceholder] = useState<string | null>(null);
  const baseCount = (key: ListKey) => data.baseLists[key].length;
  // Bản dịch đã bắt đầu thì luôn đúng số phần tử của bản gốc (api đòi vậy), kể cả khi bản gốc vừa đổi lúc form đang mở; chữ đang gõ giữ nguyên.
  const fit = (key: ListKey): Item[] =>
    !translated || lists[key].length === 0 ? lists[key] : Array.from({ length: baseCount(key) }, (_, i) => lists[key][i] ?? { title: '', body: '' });
  const current: Lists = { badges: fit('badges'), skills: fit('skills'), certificate: fit('certificate'), parentTools: fit('parentTools') };
  const save = useMutation({
    mutationFn: (typed: typeof description) => api.put<View>(`/api/admin/courses/${courseId}/overview?language=${encodeURIComponent(data.language)}`, { stages: stages.map(({ id, theme, outcome }) => ({ id, theme, outcome })), ...current,
      // Chỉ gửi mô tả khi đã sửa: form mở lâu không ghi đè mô tả vừa đổi ở Studio hay màn dịch.
      description: typed.value === typed.loaded ? null : typed.value }),
    onSuccess: (next, typed) => {
      const stored = next.description ?? '';
      // Gõ thêm trong lúc đang lưu thì giữ chữ đang gõ.
      setDescription((now) => ({ loaded: stored, value: now.value === typed.value ? stored : now.value }));
      queryClient.setQueryData(overviewKey(courseId, data.language), next);
      // Mô tả cũng nằm ở cây khoá và màn dịch: bản cache cũ mà bấm Lưu ở đó sẽ đè lại chữ cũ.
      void queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
      // Lưu bản gốc đổi chữ gợi ý và số phần tử của các bản dịch đang mở: tải lại chúng.
      if (!translated) void queryClient.invalidateQueries({ queryKey: ['admin', 'course-overview', courseId], predicate: (query) => query.queryKey[3] !== data.language });
      setSaved(true);
    },
  });

  const edit = <T,>(apply: () => T) => {
    setSaved(false);
    return apply();
  };
  const setItem = (key: ListKey, index: number, patch: Partial<Item>) => edit(() => setLists({ ...lists, [key]: current[key].map((item, i) => (i === index ? { ...item, ...patch } : item)) }));

  return (
    <form className="mt-3 flex flex-col gap-4" onSubmit={(event) => {
      event.preventDefault();
      // Chữ lạ trong {} làm phần tử bị ẩn ở trang: báo rõ chỗ sai trước khi gửi (api cũng kiểm).
      const texts = [...stages.flatMap((s) => [s.theme ?? '', s.outcome ?? '']), ...LIST_KEYS.flatMap((key) => current[key].flatMap((item) => [item.title, item.body]))];
      const unknown = texts.flatMap((text) => [...text.matchAll(/\{(\w+)}/g)].map((m) => m[1])).find((name) => !data.placeholders.includes(name));
      setBadPlaceholder(unknown ?? null);
      if (!unknown) save.mutate(description);
    }}>
      <TextArea label={t('description')} rows={5} maxLength={DESCRIPTION_MAX} value={description.value} hint={translated && data.baseDescription ? t('base', { text: data.baseDescription }) : t('descriptionHint')}
        onChange={(value) => edit(() => setDescription((now) => ({ ...now, value })))} />
      <p className="text-xs text-muted">{t('placeholders', { list: data.placeholders.map((name) => `{${name}}`).join(' ') })}</p>
      {translated ? <p className="text-xs text-muted">{t('translationHint')}</p> : null}

      <fieldset className="min-w-0 rounded-[var(--radius-card)] border border-border p-3">
        <legend className="px-1 text-sm font-medium">{t('stages')}</legend>
        <ul className="flex flex-col gap-3">
          {stages.map((stage, index) => {
            const base = data.baseStages[index];
            return (
              <li key={stage.id} className="grid gap-2">
                <p className="text-sm font-medium">{t('stage', { n: index + 1, title: stage.title })}</p>
                <TextInput label={t('theme')} maxLength={THEME_MAX} value={stage.theme ?? ''} hint={translated && base?.theme ? t('base', { text: base.theme }) : undefined}
                  onChange={(theme) => edit(() => setStages(stages.map((s) => (s.id === stage.id ? { ...s, theme } : s))))} />
                <TextArea label={t('outcome')} rows={2} maxLength={OUTCOME_MAX} value={stage.outcome ?? ''} hint={translated && base?.outcome ? t('base', { text: base.outcome }) : undefined}
                  onChange={(outcome) => edit(() => setStages(stages.map((s) => (s.id === stage.id ? { ...s, outcome } : s))))} />
              </li>
            );
          })}
        </ul>
      </fieldset>

      {LIST_KEYS.map((key) => {
        const items = current[key];
        // Bản dịch phải cùng số phần tử với bản gốc (hoặc để trống): thêm bớt chỉ ở ngôn ngữ gốc.
        const canResize = !translated;
        return (
          <fieldset key={key} className="min-w-0 rounded-[var(--radius-card)] border border-border p-3">
            <legend className="px-1 text-sm font-medium">{t(`lists.${key}.title`)}</legend>
            <p className="mb-2 text-xs text-muted">{/* Câu ví dụ có chỗ giữ chỗ trong {}: phải đưa lại nguyên chữ, không thì định dạng câu lỗi. */}
            {t(`lists.${key}.hint`, { max: LIMITS[key], passScore: '{passScore}' })}</p>
            {translated && items.length === 0 && baseCount(key) > 0 ? (
              <Button onClick={() => edit(() => setLists({ ...lists, [key]: data.baseLists[key].map(() => ({ title: '', body: '' })) }))}>{t('startTranslating', { n: baseCount(key) })}</Button>
            ) : null}
            <ul className="flex flex-col gap-3">
              {items.map((item, index) => (
                <li key={index} className="grid gap-2 rounded-[var(--radius-card)] bg-surface p-3">
                  <TextInput label={t('itemTitle', { n: index + 1 })} maxLength={TITLE_MAX} value={item.title} hint={translated && data.baseLists[key][index] ? t('base', { text: data.baseLists[key][index].title }) : undefined} onChange={(title) => setItem(key, index, { title })} />
                  <TextArea label={t('itemBody')} rows={2} maxLength={BODY_MAX} value={item.body} hint={translated && data.baseLists[key][index]?.body ? t('base', { text: data.baseLists[key][index].body }) : undefined} onChange={(body) => setItem(key, index, { body })} />
                  {canResize ? <div><Button onClick={() => edit(() => setLists({ ...lists, [key]: items.filter((_, i) => i !== index) }))}>{t('remove')}</Button></div> : null}
                </li>
              ))}
            </ul>
            {canResize && items.length < LIMITS[key] ? <div className="mt-2"><Button onClick={() => edit(() => setLists({ ...lists, [key]: [...items, { title: '', body: '' }] }))}>{t('add')}</Button></div> : null}
          </fieldset>
        );
      })}

      {badPlaceholder ? <p role="alert" className="text-sm text-negative">{t('badPlaceholder', { name: badPlaceholder })}</p> : null}
      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      {saved ? <Notice tone="success">{t('saved')}</Notice> : null}
      <div><Button type="submit" variant="primary" pending={save.isPending}>{t('save')}</Button></div>
    </form>
  );
}
