'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { announcementView } from '@/features/inbox/kinds';
import { InboxRowContent } from '@/features/inbox/ui/InboxList';
import { isApiError } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { Switch } from '@/shared/ui/Switch';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { useSend, type MoovAnnouncement, type MoovDraft } from '../api';
import { BODY_LIMITS, TITLE_LIMITS, cleanText, textLength, textProblem } from '../text';
import { CenterPicker, type PickedCenter } from './CenterPicker';
import { CountedField } from './CountedField';
import { SendDialog } from './SendDialog';
import { SentList } from './SentList';

type Audience = 'ALL_CENTERS' | 'CENTERS';
const TEXTS = ['title', 'body', 'titleEn', 'bodyEn'] as const;
type TextField = (typeof TEXTS)[number];
type Field = 'audience' | 'centers' | TextField;
const EMPTY = { title: '', body: '', titleEn: '', bodyEn: '' };
/** Số tên trung tâm hiện sẵn ở một dòng đã gửi; còn lại gập. */
const NAMES_SHOWN = 8;

/**
 * Moov soạn thông báo cho nhân sự trung tâm (Nhóm 17, N4): tất cả hay tối đa 200 trung tâm, cả đội hay chỉ chủ, bắt buộc đủ hai bản vi và en.
 * Hộp xác nhận phân biệt rõ gửi TẤT CẢ với gửi vài trung tâm.
 */
export function MoovAnnouncements() {
  const t = useTranslations('moovAdmin.announcements');
  const errorText = useErrorMessage();
  const [audience, setAudience] = useState<Audience | ''>('');
  const [picked, setPicked] = useState<PickedCenter[]>([]);
  const [ownersOnly, setOwnersOnly] = useState(false);
  const [texts, setTexts] = useState(EMPTY);
  const [errors, setErrors] = useState<Partial<Record<Field, string>>>({});
  const [focus, setFocus] = useState<{ field: Field } | null>(null);
  const [confirming, setConfirming] = useState<{ draft: MoovDraft; centers: PickedCenter[] } | null>(null);
  const [result, setResult] = useState<'sent' | 'dead' | null>(null);
  const [page, setPage] = useState(0);
  const { send, forget } = useSend<MoovDraft, MoovAnnouncement>('moov');
  const audienceRef = useRef<HTMLInputElement>(null);
  const searchRef = useRef<HTMLInputElement>(null);
  const refs = {
    title: useRef<HTMLInputElement & HTMLTextAreaElement>(null),
    body: useRef<HTMLInputElement & HTMLTextAreaElement>(null),
    titleEn: useRef<HTMLInputElement & HTMLTextAreaElement>(null),
    bodyEn: useRef<HTMLInputElement & HTMLTextAreaElement>(null),
  };
  const dirty = TEXTS.some((field) => texts[field].trim() !== '');
  useLeaveGuard(true, t('leaveWarning'), () => undefined, () => dirty);

  const focusRefs = useRef({ audience: audienceRef, centers: searchRef, ...refs });
  useEffect(() => {
    if (focus) focusRefs.current[focus.field].current?.focus();
  }, [focus]);

  function changed(...fields: Field[]) {
    setResult(null);
    setErrors((current) => ({ ...current, ...Object.fromEntries(fields.map((field) => [field, undefined])) }));
  }

  function show(found: Partial<Record<Field, string>>) {
    setErrors(found);
    const first = (['audience', 'centers', ...TEXTS] as const).find((field) => found[field]);
    if (first) setFocus({ field: first });
    return first !== undefined;
  }

  const limits = (field: TextField) => (field === 'title' || field === 'titleEn' ? TITLE_LIMITS : BODY_LIMITS);

  function problem(field: TextField): string | undefined {
    const kind = textProblem(texts[field], limits(field));
    return kind ? t(`fieldError.${kind}`, { ...limits(field), over: textLength(texts[field]) - limits(field).max }) : undefined;
  }

  function review(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setResult(null);
    const invalid = show({
      audience: audience ? undefined : t('fieldError.audience'),
      centers: audience === 'CENTERS' && picked.length === 0 ? t('fieldError.centers') : undefined,
      title: problem('title'),
      body: problem('body'),
      titleEn: problem('titleEn'),
      bodyEn: problem('bodyEn'),
    });
    if (invalid || !audience) return;
    send.reset();
    const chosen = audience === 'CENTERS' ? picked : [];
    setConfirming({
      draft: {
        audience,
        centerIds: audience === 'CENTERS' ? chosen.map((center) => center.id).sort() : undefined,
        ownersOnly,
        title: cleanText(texts.title),
        body: cleanText(texts.body),
        titleEn: cleanText(texts.titleEn),
        bodyEn: cleanText(texts.bodyEn),
      },
      centers: chosen,
    });
  }

  function confirm() {
    if (!confirming) return;
    send.mutate(confirming.draft, {
      onSuccess: (view) => {
        setConfirming(null);
        setPage(0);
        // Gửi lặp mà bản cũ đã thu hồi hay gửi không xong: chưa có gì được gửi thêm, giữ chữ để người dùng quyết định.
        if (view.status === 'WITHDRAWN' || view.status === 'FAILED') {
          setResult('dead');
          return;
        }
        setResult('sent');
        setAudience('');
        setPicked([]);
        setOwnersOnly(false);
        setTexts(EMPTY);
      },
      onError: (error) => {
        // Api không nói bản nào sai: chữ đã qua kiểm ở web nên hiếm khi tới đây, báo ở cả hai bản.
        const fields: Field[] = isApiError(error, 'ANNOUNCEMENT_TITLE_INVALID')
          ? ['title', 'titleEn']
          : isApiError(error, 'ANNOUNCEMENT_BODY_INVALID')
            ? ['body', 'bodyEn']
            : isApiError(error, 'ANNOUNCEMENT_AUDIENCE_INVALID')
              ? [confirming.draft.audience === 'CENTERS' ? 'centers' : 'audience']
              : [];
        if (fields.length === 0) return;
        setConfirming(null);
        show(Object.fromEntries(fields.map((field) => [field, errorText(error)])));
      },
    });
  }

  const field = (name: TextField, lang: 'vi' | 'en') => (
    <CountedField
      area="moov"
      lang={lang}
      label={t(`${name}Label`)}
      value={texts[name]}
      onChange={(value) => {
        setTexts((current) => ({ ...current, [name]: value }));
        changed(name);
      }}
      max={limits(name).max}
      hint={t(name === 'title' || name === 'titleEn' ? 'titleHint' : 'bodyHint', limits(name))}
      error={errors[name]}
      multiline={name === 'body' || name === 'bodyEn'}
      inputRef={refs[name]}
    />
  );
  const radio = 'flex min-h-11 cursor-pointer items-center gap-3 text-[15px]';

  return (
    <div className="flex w-full max-w-[1040px] flex-col gap-6">
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,360px)] lg:items-start">
        <form noValidate onSubmit={review} aria-labelledby="compose-title" className="flex flex-col gap-5 rounded-[var(--radius-card)] border border-border bg-surface p-4">
          <h2 id="compose-title" className="text-lg font-semibold">
            {t('composeTitle')}
          </h2>
          <fieldset aria-describedby={errors.audience ? 'audience-error' : undefined}>
            <legend className="mb-1 text-sm font-medium">{t('audienceLabel')}</legend>
            <div className="flex flex-wrap gap-x-6">
              {(['CENTERS', 'ALL_CENTERS'] as const).map((value) => (
                <label key={value} className={radio}>
                  <input
                    ref={value === 'CENTERS' ? audienceRef : undefined}
                    type="radio"
                    name="audience"
                    checked={audience === value}
                    onChange={() => {
                      setAudience(value);
                      changed('audience', 'centers');
                    }}
                    className="size-5 accent-[var(--primary)]"
                  />
                  {t(`audience.${value}`)}
                </label>
              ))}
            </div>
            {errors.audience ? (
              <p id="audience-error" role="alert" className="text-sm text-negative">
                {errors.audience}
              </p>
            ) : null}
          </fieldset>
          {audience === 'CENTERS' ? (
            <CenterPicker
              picked={picked}
              onChange={(next) => {
                setPicked(next);
                changed('centers');
              }}
              error={errors.centers}
              searchRef={searchRef}
            />
          ) : null}
          <Switch label={t('ownersOnly')} hint={t('ownersOnlyHint')} checked={ownersOnly} onChange={(next) => { setOwnersOnly(next); setResult(null); }} />
          <fieldset className="flex flex-col gap-3">
            <legend className="mb-2 font-semibold">{t('langVi')}</legend>
            {field('title', 'vi')}
            {field('body', 'vi')}
          </fieldset>
          <fieldset className="flex flex-col gap-3">
            <legend className="mb-2 font-semibold">{t('langEn')}</legend>
            {field('titleEn', 'en')}
            {field('bodyEn', 'en')}
          </fieldset>
          {result === 'sent' ? <Notice tone="success">{t('sent')}</Notice> : null}
          {result === 'dead' ? <Notice tone="warning">{t('dead')}</Notice> : null}
          <Button type="submit" variant="primary" className="min-h-11 self-start">
            {t('send')}
          </Button>
        </form>

        <section aria-labelledby="preview-title" className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4">
          <h2 id="preview-title" className="text-lg font-semibold">
            {t('previewTitle')}
          </h2>
          {(['vi', 'en'] as const).map((lang) => (
            <div key={lang} role="group" aria-label={t(lang === 'vi' ? 'langVi' : 'langEn')}>
              <p className="mb-1 text-xs font-medium text-muted">{t(lang === 'vi' ? 'langVi' : 'langEn')}</p>
              <div lang={lang} className="flex items-start gap-3 rounded-[var(--radius-control)] border border-border bg-accent-soft/40 px-4 py-3">
                <InboxRowContent
                  view={announcementView(
                    lang === 'vi'
                      ? { title: cleanText(texts.title) || t('previewNoTitle'), body: cleanText(texts.body) || t('previewNoBody') }
                      : { titleEn: cleanText(texts.titleEn) || t('previewNoTitle'), bodyEn: cleanText(texts.bodyEn) || t('previewNoBody') },
                    lang,
                    '',
                  )}
                  unreadLabel={t('unreadPrefix')}
                />
              </div>
            </div>
          ))}
        </section>
      </div>

      <SentList<MoovAnnouncement> area="moov" page={page} onPage={setPage} canWithdraw={(item) => item.status !== 'WITHDRAWN'} onWithdrawn={forget}>
        {(item) => (
          <>
            <SentTo item={item} />
            {([
              ['vi', item.title, item.body],
              ['en', item.titleEn, item.bodyEn],
            ] as const).map(([lang, title, body]) => (
              <div key={lang} lang={lang}>
                <p className="font-semibold">
                  <span className="mr-2 text-xs font-medium text-muted uppercase">{lang}</span>
                  {title}
                </p>
                <p className="mt-0.5 text-sm whitespace-pre-line text-muted">{body}</p>
              </div>
            ))}
          </>
        )}
      </SentList>

      {confirming ? (
        <SendDialog
          area="moov"
          audience={{ audience: confirming.draft.audience, centerIds: confirming.draft.centerIds, ownersOnly: confirming.draft.ownersOnly }}
          confirmLabel={(n) => t(confirming.draft.audience === 'ALL_CENTERS' ? 'dialog.confirmAll' : 'dialog.confirmCount', { n })}
          describe={(n, centers) => {
            const who = t(confirming.draft.ownersOnly ? 'dialog.owners' : 'dialog.team');
            if (confirming.draft.audience === 'ALL_CENTERS') {
              return (
                <div className="rounded-[var(--radius-card)] bg-pill-warning-bg px-4 py-3 text-pill-warning-ink">
                  <p className="text-lg font-bold">{t('dialog.allCenters')}</p>
                  <p className="font-semibold">{t('dialog.summary', { centers, n })}</p>
                  <p className="text-sm">{who}</p>
                </div>
              );
            }
            const without = confirming.centers.length - centers;
            return (
              <>
                <p className="font-semibold">{t('dialog.summary', { centers, n })}</p>
                <p className="text-sm">{who}</p>
                <ul aria-label={t('dialog.chosen')} className="max-h-28 list-inside list-disc overflow-y-auto text-sm [overflow-wrap:anywhere]" tabIndex={0}>
                  {confirming.centers.map((center) => (
                    <li key={center.id}>{center.name}</li>
                  ))}
                </ul>
                {without > 0 ? <p className="text-sm text-muted">{t('dialog.without', { n: without })}</p> : null}
              </>
            );
          }}
          empty={t('dialog.empty')}
          pending={send.isPending}
          error={send.error}
          onConfirm={confirm}
          onCancel={() => setConfirming(null)}
        >
          <div lang="vi">
            <p className="font-semibold">{confirming.draft.title}</p>
            <p className="mt-1 text-sm whitespace-pre-line">{confirming.draft.body}</p>
          </div>
          <div lang="en" className="mt-3 border-t border-rule pt-3">
            <p className="font-semibold">{confirming.draft.titleEn}</p>
            <p className="mt-1 text-sm whitespace-pre-line">{confirming.draft.bodyEn}</p>
          </div>
        </SendDialog>
      ) : null}
    </div>
  );
}

function SentTo({ item }: { item: MoovAnnouncement }) {
  const t = useTranslations('moovAdmin.announcements');
  const who = t(item.ownersOnly ? 'dialog.owners' : 'dialog.team');
  const names = (item.centers ?? []).map((center) => center.name ?? t('unknownCenter'));
  const rest = names.slice(NAMES_SHOWN);
  return (
    <div className="text-sm">
      <p className="font-medium text-accent-ink">{item.audience === 'ALL_CENTERS' ? t('audience.ALL_CENTERS') : t('toCenters', { n: names.length })}</p>
      {names.length > 0 ? <p>{names.slice(0, NAMES_SHOWN).join(', ')}</p> : null}
      {rest.length > 0 ? (
        <details>
          <summary className="flex min-h-11 cursor-pointer items-center text-accent-ink">{t('moreNames', { n: rest.length })}</summary>
          <p>{rest.join(', ')}</p>
        </details>
      ) : null}
      <p className="text-muted">{who}</p>
    </div>
  );
}
