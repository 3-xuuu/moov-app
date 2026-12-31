'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useState } from 'react';
import { buildSaveBody, parseLoaded } from '@/features/activities/editor/draft';
import { ActivityContentForm } from '@/features/activities/editor/ContentForm';
import { TextInput } from '@/features/activities/editor/fields';
import { parseContent, isActivityType, type EContent } from '@/features/activities/editor/model';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { useAiStatus } from './ai/aiGenerate';
import { useCourseTree } from './courseTree';
import { INTRO_SAY_MAX, introTranslationPayload, introTranslationProblem } from './journey';
import { useActivityText, usePutActivityText, usePutTitles, useRemoveLanguage, useTexts, type ActivityStatus, type TextsView, type CourseLanguage } from './languages';

const TONE = { MISSING: 'neutral', STALE: 'warning', TRANSLATED: 'positive' } as const;

/**
 * Sửa chữ của khoá ở MỘT ngôn ngữ thêm (V83): tên khoá, mô tả, tên chương và bài học; rồi từng bài tập (bài đang chọn nằm trên URL, `?activity=`).
 * Cấu trúc, đáp án, điểm là CHUNG với bản gốc: màn này chỉ sửa chữ, và api từ chối (400 `TRANSLATION_SKELETON_MISMATCH`) bản đổi cấu trúc.
 * Bản gốc hiện bên cạnh (khoá chỉ đọc) để dịch. Bài chưa dịch và bài đã lệch khung do sửa bài gốc đều học sinh thấy chữ gốc tới khi lưu lại.
 */
export function TranslationScreen({ courseId, lang }: { courseId: string; lang: string }) {
  const t = useTranslations('centerAdmin.translation');
  const tLang = useTranslations('centerAdmin.studio.languages');
  const tIntro = useTranslations('centerAdmin.studio.intro');
  const tCommon = useTranslations('common');
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const tree = useCourseTree(courseId);
  const texts = useTexts(courseId, lang);
  const remove = useRemoveLanguage(courseId);
  const ai = useAiStatus();
  const [confirming, setConfirming] = useState(false);
  // Tăng sau mỗi lần AI điền tên: form tên dựng lại từ dữ liệu mới (form giữ chữ đang gõ nên không tự đổi theo dữ liệu).
  useShellCrumb(tree.data?.title);

  if (tree.isPending || texts.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (tree.isError || texts.isError || !tree.data || !texts.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <LoadError
          error={tree.error ?? texts.error}
          onRetry={() => {
            void tree.refetch();
            void texts.refetch();
          }}
        />
        <Link href={`/admin/courses/${courseId}`} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('backToCourse')}
        </Link>
      </div>
    );
  }
  const view = texts.data;
  const requested = params.get('activity');
  const selected = view.activities.find((activity) => activity.id === requested) ?? null;
  const done = view.activities.filter((activity) => activity.status === 'TRANSLATED').length;
  // Ô tên còn trống ở ngôn ngữ này (học sinh thấy chữ gốc ở đó). Mô tả chỉ tính khi bản gốc có mô tả.
  const missingTitles = [view.title, ...(view.baseDescription?.trim() ? [view.description] : []), ...[...view.modules, ...view.lessons].map((node) => node.title)].filter((text) => !text).length;

  // Vừa áp dụng bản dịch AI: số chữ AI trả mà không ghi được (`?unsaved=` do trang tiến độ gắn).
  const unsaved = Number(params.get('unsaved'));

  function pick(id: string | null) {
    router.replace(id ? `${pathname}?activity=${id}` : pathname, { scroll: false });
  }

  async function removeLanguage() {
    await remove.mutateAsync(lang);
    router.push(`/admin/courses/${courseId}`);
  }

  return (
    <div>
      <nav aria-label={t('breadcrumb')} className="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted">
        <Link href="/admin/courses" className="underline-offset-2 hover:underline">
          {t('coursesCrumb')}
        </Link>
        <span aria-hidden="true">›</span>
        <Link href={`/admin/courses/${courseId}`} className="underline-offset-2 hover:underline">
          {tree.data.title}
        </Link>
        <span aria-hidden="true">›</span>
        <b className="font-semibold text-ink">{t('crumb', { language: tLang(lang as CourseLanguage) })}</b>
      </nav>
      <div className="mt-3 flex flex-wrap items-center gap-3">
        <h1 className="min-w-0 flex-1 text-2xl font-semibold">{t('title', { language: tLang(lang as CourseLanguage) })}</h1>
        {ai.data?.available ? (
          <Link href={`/admin/courses/${courseId}/translate?to=${lang}`} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
            {t('retranslate')}
          </Link>
        ) : null}
        {confirming ? (
          <span className="flex flex-wrap items-center gap-2">
            <Button variant="danger" pending={remove.isPending} onClick={() => void removeLanguage().catch(() => undefined)}>
              {t('confirmRemove')}
            </Button>
            <Button onClick={() => setConfirming(false)}>{t('cancel')}</Button>
          </span>
        ) : (
          <Button variant="danger" onClick={() => setConfirming(true)}>
            {t('remove')}
          </Button>
        )}
      </div>
      <p className="mt-1 max-w-[70ch] text-sm text-muted">{t('subtitle', { base: tLang(view.baseLanguage as CourseLanguage) })}</p>
      {remove.isError ? <div className="mt-3"><ErrorNotice error={remove.error} /></div> : null}
      {Number.isInteger(unsaved) && unsaved > 0 ? (
        <div className="mt-3">
          <Notice tone="warning">
            {t('unsaved', { count: unsaved })}{' '}
            <Link href={`/admin/courses/${courseId}/intro`} className="font-medium underline underline-offset-2">
              {tIntro('title')}
            </Link>
          </Notice>
        </div>
      ) : null}
      <p className="mt-2 text-sm">{t('progress', { done, total: view.activities.length })}</p>
      {missingTitles > 0 ? <p className="mt-1 text-sm">{t('missingTitles', { count: missingTitles })}</p> : null}
      <p className="mt-1 text-xs text-muted">{t('publishHint')}</p>

      {selected ? (
        <ActivityTranslation key={selected.id} courseId={courseId} lang={lang} activity={selected} onBack={() => pick(null)} />
      ) : (
        <div className="mt-6 grid gap-8 lg:grid-cols-2">
          <TitlesForm key={lang} courseId={courseId} lang={lang} view={view} />
          <section aria-labelledby="translation-activities">
            <h2 id="translation-activities" className="text-base font-semibold">
              {t('activities')}
            </h2>
            {view.activities.length === 0 ? <p className="mt-2 text-sm text-muted">{t('noActivities')}</p> : null}
            <ul className="mt-3 divide-y divide-control rounded-[var(--radius-card)] border border-control bg-surface">
              {view.activities.map((activity) => (
                <ActivityLine key={activity.id} activity={activity} onOpen={() => pick(activity.id)} />
              ))}
            </ul>
          </section>
        </div>
      )}
    </div>
  );
}

function ActivityLine({ activity, onOpen }: { activity: ActivityStatus; onOpen: () => void }) {
  const t = useTranslations('centerAdmin.translation');
  const tType = useTranslations('centerAdmin.activityType');
  return (
    <li className="flex items-center justify-between gap-3 px-4 py-2.5">
      <span className="min-w-0">
        <span className="block break-words text-sm">{activity.title ?? activity.baseTitle}</span>
        <span className="block text-xs text-muted">{tType.has(activity.type) ? tType(activity.type) : activity.type}</span>
      </span>
      <span className="flex flex-none items-center gap-2">
        <StatusPill tone={TONE[activity.status]}>{t(`status.${activity.status}`)}</StatusPill>
        <Button onClick={onOpen}>{t('edit')}</Button>
      </span>
    </li>
  );
}

/** Tên khoá, mô tả, tên chương và bài học. Ô trống là chưa dịch (app phát chữ gốc, hiện ở placeholder). AI dịch các ô còn trống cùng lượt dịch khoá (nút "Dịch lại bằng AI"). */
function TitlesForm({ courseId, lang, view }: { courseId: string; lang: string; view: TextsView }) {
  const t = useTranslations('centerAdmin.translation');
  const tg = useTranslations('centerAdmin.studio.guide');
  const put = usePutTitles(courseId, lang);
  const [title, setTitle] = useState(view.title ?? '');
  const [description, setDescription] = useState(view.description ?? '');
  const [modules, setModules] = useState<Record<string, string>>(() => Object.fromEntries(view.modules.map((node) => [node.id, node.title ?? ''])));
  const [lessons, setLessons] = useState<Record<string, string>>(() => Object.fromEntries(view.lessons.map((node) => [node.id, node.title ?? ''])));
  const [saved, setSaved] = useState(false);
  // Lời mở đầu của khoá (Nhóm 13): mỗi khung một ô, theo thứ tự khung của bản gốc.
  const baseIntro = view.baseIntro ?? [];
  const [intro, setIntro] = useState<string[]>(() => baseIntro.map((_, index) => view.intro?.[index] ?? ''));
  const [introError, setIntroError] = useState<string | null>(null);

  function save() {
    setSaved(false);
    // Lời mở đầu: dịch đủ mọi khung hoặc để trống hết (api đòi đúng số khung của bản gốc); trống hết thì không gửi.
    const problem = introTranslationProblem(intro);
    if (problem) {
      setIntroError(tg(`translation.problem.${problem.code}`, { n: problem.n ?? 0 }));
      return;
    }
    setIntroError(null);
    const introPayload = introTranslationPayload(intro, view.intro);
    put.mutate(
      { ...(introPayload ? { intro: introPayload } : {}), title, description, modules: view.modules.map((node) => ({ id: node.id, title: modules[node.id] ?? '' })), lessons: view.lessons.map((node) => ({ id: node.id, title: lessons[node.id] ?? '' })) },
      // Form giữ nguyên sau khi lưu (key theo ngôn ngữ, không theo dữ liệu): gõ dở không bị xoá khi dữ liệu tải lại, và dòng "Đã lưu" hiện được.
      { onSuccess: () => setSaved(true) },
    );
  }

  return (
    <section aria-labelledby="translation-titles" className="flex flex-col gap-4">
      <h2 id="translation-titles" className="text-base font-semibold">
        {t('titles')}
      </h2>
      <p className="text-xs text-muted">{t('titlesHint')}</p>
      <TextInput label={t('courseTitle')} value={title} maxLength={200} hint={t('original', { text: view.baseTitle })} onChange={(value) => { setTitle(value); setSaved(false); }} />
      <TextInput label={t('courseDescription')} value={description} maxLength={2000} hint={view.baseDescription ? t('original', { text: view.baseDescription }) : undefined} onChange={(value) => { setDescription(value); setSaved(false); }} />
      {view.modules.map((node) => (
        <TextInput key={node.id} label={t('moduleTitle')} value={modules[node.id] ?? ''} maxLength={200} hint={t('original', { text: node.baseTitle })} onChange={(value) => { setModules({ ...modules, [node.id]: value }); setSaved(false); }} />
      ))}
      {view.lessons.map((node) => (
        <TextInput key={node.id} label={t('lessonTitle')} value={lessons[node.id] ?? ''} maxLength={200} hint={t('original', { text: node.baseTitle })} onChange={(value) => { setLessons({ ...lessons, [node.id]: value }); setSaved(false); }} />
      ))}
      {baseIntro.length > 0 ? (
        <fieldset className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border p-4">
          <legend className="px-1 text-sm font-medium">{tg('translation.intro')}</legend>
          <p className="text-xs text-muted">{tg('translation.hint')}</p>
          {baseIntro.map((say, index) => (
            <TextInput key={index} label={tg('translation.frame', { n: index + 1 })} value={intro[index] ?? ''} maxLength={INTRO_SAY_MAX} hint={t('original', { text: say })} onChange={(value) => { setIntro(intro.map((entry, i) => (i === index ? value : entry))); setSaved(false); setIntroError(null); }} />
          ))}
          {introError ? <Notice tone="error">{introError}</Notice> : null}
        </fieldset>
      ) : null}
      {put.isError ? <ErrorNotice error={put.error} /> : null}
      {saved ? <Notice tone="success">{t('saved')}</Notice> : null}
      <div className="flex flex-wrap items-center gap-3">
        <Button variant="primary" pending={put.isPending} onClick={save}>
          {t('save')}
        </Button>
      </div>
    </section>
  );
}

/** Một bài: bản gốc chỉ đọc bên trái (fieldset khoá mọi ô), bản dịch sửa được bên phải. Lưu bằng nút (không tự lưu: bản dịch dở dang lệch khung sẽ bị api từ chối). */
function ActivityTranslation({ courseId, lang, activity, onBack }: { courseId: string; lang: string; activity: ActivityStatus; onBack: () => void }) {
  const t = useTranslations('centerAdmin.translation');
  const tEditor = useTranslations('centerAdmin.activityEditor');
  const tType = useTranslations('centerAdmin.activityType');
  const variant = useActivityText(courseId, activity.id, lang);
  const base = useQuery({
    queryKey: ['admin', 'course', courseId, 'activity', activity.id],
    queryFn: () => api.get<unknown>(`/api/admin/courses/${courseId}/activities/${activity.id}`),
    staleTime: 0,
  });

  const loaded = base.data ? parseLoaded(base.data) : null;
  const parsed = variant.data && isActivityType(variant.data.type) ? parseContent(variant.data.type, variant.data.content) : null;

  return (
    <section className="mt-6" aria-label={activity.baseTitle}>
      <Button onClick={onBack}>{t('backToList')}</Button>
      <h2 className="mt-3 text-lg font-semibold">{activity.baseTitle}</h2>
      <p className="text-xs text-muted">{tType.has(activity.type) ? tType(activity.type) : activity.type}</p>
      {variant.isPending || base.isPending ? <p className="mt-3 text-sm text-muted">…</p> : null}
      {variant.isError ? <LoadError error={variant.error} onRetry={() => variant.refetch()} className="mt-3" /> : null}
      {base.isError ? <LoadError error={base.error} onRetry={() => base.refetch()} className="mt-3" /> : null}
      {variant.data && parsed && loaded ? (
        <ActivityPair
          key={variant.dataUpdatedAt}
          courseId={courseId}
          lang={lang}
          activityId={activity.id}
          status={variant.data.status}
          baseTitle={loaded.title}
          baseContent={loaded.content}
          initialTitle={variant.data.title}
          initialContent={parsed}
          tEditor={tEditor}
          onSaved={onBack}
        />
      ) : null}
    </section>
  );
}

function ActivityPair(props: {
  courseId: string;
  lang: string;
  activityId: string;
  status: ActivityStatus['status'];
  baseTitle: string;
  baseContent: EContent;
  initialTitle: string;
  initialContent: EContent;
  tEditor: (key: string, values?: Record<string, string | number>) => string;
  onSaved: () => void;
}) {
  const t = useTranslations('centerAdmin.translation');
  const put = usePutActivityText(props.courseId, props.activityId, props.lang);
  const [title, setTitle] = useState(props.initialTitle);
  const [content, setContent] = useState<EContent>(props.initialContent);
  const [problem, setProblem] = useState<string | null>(null);
  // Bài chưa dịch hiện bản sao của bản gốc: chưa sửa gì mà lưu thì chữ gốc bị ghi nhận là "đã dịch" (và AI không ghi đè nữa), nên chỉ cho lưu khi đã sửa.
  const [touched, setTouched] = useState(false);

  function save() {
    const built = buildSaveBody({ type: content.type, title, points: '', content, section: '', hintEnabled: false, exam: false, t: props.tEditor });
    if ('error' in built) {
      setProblem(built.error);
      return;
    }
    setProblem(null);
    put.mutate({ title: built.body.title, content: built.body.content }, { onSuccess: props.onSaved });
  }

  return (
    <div className="mt-4 flex flex-col gap-4">
      {props.status === 'STALE' ? <Notice tone="warning">{t('staleHint')}</Notice> : null}
      {props.status === 'MISSING' ? <Notice tone="info">{t('missingHint')}</Notice> : null}
      <Notice tone="info">{t('structureHint')}</Notice>
      <div className="grid gap-6 lg:grid-cols-2">
        <div>
          <h3 className="mb-2 text-xs font-semibold tracking-[0.05em] text-muted uppercase">{t('originalHeading')}</h3>
          <fieldset disabled className="flex min-w-0 flex-col gap-4 opacity-75">
            <TextInput label={props.tEditor('title')} value={props.baseTitle} onChange={() => undefined} />
            <ActivityContentForm content={props.baseContent} onChange={() => undefined} />
          </fieldset>
        </div>
        <div className="flex min-w-0 flex-col gap-4">
          <h3 className="text-xs font-semibold tracking-[0.05em] text-muted uppercase">{t('translation')}</h3>
          <TextInput label={props.tEditor('title')} value={title} maxLength={200} onChange={(value) => { setTitle(value); setTouched(true); }} />
          <ActivityContentForm content={content} onChange={(next) => { setContent(next); setTouched(true); }} />
          {content.type === 'LISTENING' && !content.audioMediaId ? <Notice tone="warning">{t('listeningNeedsAudio')}</Notice> : null}
        </div>
      </div>
      {problem ? <Notice tone="error">{problem}</Notice> : null}
      {put.isError ? <ErrorNotice error={put.error} /> : null}
      <div>
        <Button variant="primary" pending={put.isPending} disabled={props.status === 'MISSING' && !touched} onClick={save}>
          {t('saveActivity')}
        </Button>
      </div>
    </div>
  );
}
