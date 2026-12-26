'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { ApiError, api } from '@/shared/api/http';
import { BUTTON_BASE, Button, CREDIT_BUTTON } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ISSUE_OPTIONS_KEY } from '../issueOptions';
import { WALLET_KEY } from '../wallet/queries';

/** Kiểu viết tay theo api `ReadAloudJobs.VoiceStatus`; schema.d.ts sinh lại cùng lúc api chạy (`npm run gen:api`). */
type Quote = { texts: number; chars: number; leftoverUsed: number; credits: number; leftoverAfter: number };
/** `sentencesOnly`: không phải ngôn ngữ của khoá, chỉ có vì khoá có câu luyện nói tiếng Anh. */
type Language = { code: string; voice: string | null; selected: boolean; texts: number; voiced: number; chars: number; sentencesOnly: boolean };
type Voice = {
  available: boolean;
  readAloud: boolean;
  enabled: boolean;
  /** Khoá cho em nhỏ (Sân khấu Bé, có dẫn chuyện): đọc to và tự đọc kể cả khi chưa bật. */
  narrated: boolean;
  texts: number;
  voiced: number;
  tooLong: number;
  overCap: number;
  job: 'NONE' | 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  errorCode: string | null;
  languages: Language[];
  charsPerCredit: number;
  leftoverChars: number;
  /** Giá phần còn thiếu; null: không thiếu gì. */
  missing: Quote | null;
  /** Giá tạo lại mọi đoạn còn giọng cũ; null: không có đoạn giọng cũ. */
  renewal: Quote | null;
  /** null với giáo viên. */
  balance: number | null;
  lastOrder: { status: 'PENDING' | 'DONE' | 'REFUNDED'; renew: boolean; creditsRefunded: number; chars: number; charsCreated: number } | null;
};

const key = (courseId: string) => ['admin', 'ai', 'read-aloud', courseId] as const;
const path = (courseId: string) => `/api/admin/ai/read-aloud/courses/${courseId}`;

/** File nghe thử dựng sẵn ở `public/voices` (tên file là tên giọng): bấm nghe không gọi TTS. Moov admin đổi sang giọng chưa có file thì nút nghe thử tự ẩn. */
const SAMPLES = new Set(['vi-VN-Chirp3-HD-Despina', 'vi-VN-Chirp3-HD-Despina-mixed', 'en-US-Chirp3-HD-Aoede']);

const isActive = (voice: Voice | undefined) => voice?.job === 'PENDING' || voice?.job === 'RUNNING' || voice?.lastOrder?.status === 'PENDING';

/**
 * Giọng đọc AI của khoá đã xuất bản, trả bằng credit của trung tâm. Chủ trung tâm bật (miễn phí), xem giá rồi mới trả; giáo viên chỉ xem, và tạo tiếp được phần đã trả sẵn (ký tự dư).
 * Ẩn hẳn khi Moov tắt tính năng mà khoá không đọc to: màn soạn bài không báo lỗi vì một phần phụ.
 */
export function CourseVoicePanel({ courseId, publishedVersion, isOwner }: { courseId: string; publishedVersion: number | null; isOwner: boolean }) {
  const t = useTranslations('centerAdmin.studio.voice');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [editing, setEditing] = useState(false);
  const [turningOff, setTurningOff] = useState(false);
  // `requestId` sinh một lần cho mỗi lần mở hộp: bấm lại sau khi mạng lỗi gửi đúng mã cũ nên không trả hai lần.
  const [order, setOrder] = useState<{ renew: boolean; requestId: string } | null>(null);

  // `publishedVersion` trong key để đọc lại ngay sau mỗi lần xuất bản (chữ mới, giá mới).
  const status = useQuery({
    queryKey: [...key(courseId), publishedVersion],
    queryFn: () => api.get<Voice>(path(courseId)),
    refetchInterval: (query) => (isActive(query.state.data) ? 5_000 : false),
    retry: false,
  });
  const refresh = () => queryClient.invalidateQueries({ queryKey: key(courseId) });
  // Số dư ở màn Ví và ô Credit trên thanh đầu trang.
  const refreshBalance = useCallback(
    () => Promise.all([queryClient.invalidateQueries({ queryKey: WALLET_KEY }), queryClient.invalidateQueries({ queryKey: ISSUE_OPTIONS_KEY })]),
    [queryClient],
  );
  const settings = useMutation({
    mutationFn: (body: { enabled: boolean; languages: string[] }) => api.put<Voice>(`${path(courseId)}/settings`, body),
    onSuccess: async () => {
      await refresh();
      setEditing(false);
      setTurningOff(false);
    },
  });
  const rebuild = useMutation({ mutationFn: () => api.post<Voice>(path(courseId)), onSettled: refresh });
  const confirm = useMutation({
    mutationFn: (body: { requestId: string; credits: number; renew: boolean }) => api.post<Voice>(`${path(courseId)}/orders`, body),
    onSuccess: async () => {
      await Promise.all([refresh(), refreshBalance()]);
      setOrder(null);
    },
    // Giá đổi hay khoá vừa có lượt tạo khác: đọc lại để hộp hiện giá mới.
    onError: (error) => (error instanceof ApiError ? refresh() : undefined),
  });

  const data = status.data;
  const active = isActive(data);
  // Lượt tạo xong có thể đã hoàn credit (hỏng cả lượt): đọc lại số dư.
  const sawActive = useRef(false);
  useEffect(() => {
    if (active) sawActive.current = true;
    else if (sawActive.current) {
      sawActive.current = false;
      void refreshBalance();
    }
  }, [active, refreshBalance]);
  const progress = data ? (data.lastOrder?.status === 'PENDING' && data.lastOrder.renew ? t('renewing') : t('running', { voiced: data.voiced, texts: data.texts })) : '';
  const result = data ? resultLine(data, t) : '';

  // Trình đọc màn hình chỉ được báo khi việc tạo vừa XONG: dòng tiến độ đổi mỗi 5 giây nên không được là vùng aria-live.
  const [wasActive, setWasActive] = useState(false);
  const [announcement, setAnnouncement] = useState('');
  if (active !== wasActive) {
    setWasActive(active);
    setAnnouncement(wasActive && !active ? result : '');
  }

  const quote = order && data ? (order.renew ? data.renewal : data.missing) : null;
  // Mất phản hồi sau khi server đã nhận đơn: đơn hiện ra là đang chạy, hay không còn gì để trả. Đóng hẳn hộp, không thì nó tự mở lại ở lần thiếu giọng sau với `requestId` đã dùng (bấm trả mà không có gì xảy ra).
  if (order && data && !confirm.isPending && (active || !quote)) setOrder(null);

  if (!data || (!data.available && !data.readAloud)) return null;

  const openOrder = (renew: boolean) => {
    confirm.reset();
    setOrder({ renew, requestId: crypto.randomUUID() });
  };
  const skipped = [data.tooLong > 0 ? t('tooLong', { count: data.tooLong }) : '', data.overCap > 0 ? t('overCap', { count: data.overCap }) : ''].filter(Boolean).join(' ');

  let content: ReactNode;
  if (!data.available) {
    content = <p>{t('off')}</p>;
  } else if (!data.enabled && !isOwner) {
    content = (
      <>
        <p>{t(data.narrated ? 'introNarrated' : 'intro')}</p>
        <p>{t('ownerOnly')}</p>
      </>
    );
  } else if (!data.enabled || editing) {
    content = (
      <>
        {data.enabled ? null : <p>{t(data.narrated ? 'introNarrated' : 'intro')}</p>}
        <p>
          {t('price', { chars: data.charsPerCredit })} {t('examNote')}
        </p>
        {data.languages.length === 0 ? (
          <p>{t('republish')}</p>
        ) : (
          <LanguageForm
            voice={data}
            pending={settings.isPending}
            onSubmit={(languages) => settings.mutate({ enabled: true, languages })}
            onCancel={data.enabled ? () => setEditing(false) : undefined}
          />
        )}
        {settings.error && !turningOff ? <p className="text-negative">{errorText(settings.error)}</p> : null}
      </>
    );
  } else {
    content = (
      <>
        {active ? (
          <>
            <p>{progress}</p>
            {data.lastOrder?.renew ? null : <ProgressBar done={data.voiced} total={data.texts} label={t('title')} />}
          </>
        ) : (
          <p className="text-ink">{result}</p>
        )}
        {skipped ? <p>{skipped}</p> : null}
        {data.leftoverChars > 0 ? <p>{t('leftover', { chars: data.leftoverChars })}</p> : null}
        {!active && (data.missing || (data.renewal && isOwner)) ? (
          <div className="flex flex-wrap items-center gap-2 pt-1">
            {data.missing && data.missing.credits === 0 ? (
              <Button variant="primary" pending={rebuild.isPending} onClick={() => rebuild.mutate()}>
                {t('rebuild')}
              </Button>
            ) : null}
            {data.missing && data.missing.credits > 0 && isOwner ? (
              <Button variant="credit" onClick={() => openOrder(false)}>
                {t('create', { credits: data.missing.credits })}
              </Button>
            ) : null}
            {data.missing && data.missing.credits > 0 && !isOwner ? <p>{t('waitOwner', { credits: data.missing.credits })}</p> : null}
            {data.renewal && isOwner ? <Button onClick={() => openOrder(true)}>{t('renew', { credits: data.renewal.credits })}</Button> : null}
          </div>
        ) : null}
        {rebuild.error ? <p className="text-negative">{errorText(rebuild.error)}</p> : null}
      </>
    );
  }

  return (
    <section aria-labelledby="course-voice-title" className="mt-4 rounded-[var(--radius-card)] border border-border bg-surface p-4 text-sm text-muted">
      <div className="flex flex-wrap items-center gap-2">
        <h2 id="course-voice-title" className="text-[15px] font-semibold text-ink">
          {t('title')}
        </h2>
        {data.enabled ? <StatusPill tone="positive">{t('on')}</StatusPill> : null}
        {data.available && data.enabled && isOwner && !editing ? (
          <span className="ml-auto flex gap-1">
            <Button variant="ghost" disabled={active} onClick={() => setEditing(true)}>
              {t('change')}
            </Button>
            <Button variant="ghost" onClick={() => setTurningOff(true)}>
              {t('disable')}
            </Button>
          </span>
        ) : null}
      </div>
      <div className="mt-1 flex max-w-[70ch] flex-col gap-2">{content}</div>
      <span role="status" aria-live="polite" className="sr-only">
        {announcement}
      </span>
      {order && quote ? (
        <OrderDialog
          renew={order.renew}
          quote={quote}
          balance={data.balance ?? 0}
          pending={confirm.isPending}
          error={confirm.error ? errorText(confirm.error) : null}
          onConfirm={() => confirm.mutate({ requestId: order.requestId, credits: quote.credits, renew: order.renew })}
          onCancel={() => {
            confirm.reset();
            setOrder(null);
          }}
        />
      ) : null}
      {turningOff ? (
        <ConfirmDialog
          title={t('disableTitle')}
          confirmLabel={t('disable')}
          cancelLabel={t('keep')}
          pending={settings.isPending}
          error={settings.error ? errorText(settings.error) : null}
          onConfirm={() => settings.mutate({ enabled: false, languages: [] })}
          onCancel={() => {
            settings.reset();
            setTurningOff(false);
          }}
        >
          {t(data.narrated ? 'disableBodyNarrated' : 'disableBody')}
        </ConfirmDialog>
      ) : null}
    </section>
  );
}

/** Kết quả của lượt tạo gần nhất (nếu hỏng) và phần còn thiếu. */
function resultLine(voice: Voice, t: ReturnType<typeof useTranslations<'centerAdmin.studio.voice'>>): string {
  const lines: string[] = [];
  const last = voice.lastOrder;
  if (voice.job === 'FAILED' && voice.errorCode === 'DAILY_LIMIT') lines.push(t('dailyLimit'));
  else if (last?.status === 'REFUNDED') lines.push(last.creditsRefunded > 0 ? t('refunded', { credits: last.creditsRefunded }) : t('failedFree'));
  else if (last?.status === 'DONE' && last.charsCreated < last.chars) lines.push(t('partial', { chars: last.chars - last.charsCreated }));
  if (voice.missing) lines.push(t('missing', { texts: voice.missing.texts, chars: voice.missing.chars }));
  else if (voice.voiced > 0) lines.push(t('ready', { texts: voice.voiced }));
  else if (voice.texts === 0) lines.push(t('noText'));
  return lines.join(' ');
}

function LanguageForm({ voice, pending, onSubmit, onCancel }: { voice: Voice; pending: boolean; onSubmit: (languages: string[]) => void; onCancel?: () => void }) {
  const t = useTranslations('centerAdmin.studio.voice');
  const locale = useLocale();
  const names = new Intl.DisplayNames([locale], { type: 'language' });
  const usable = voice.languages.filter((language) => language.voice !== null);
  // Lần đầu bật: chọn sẵn ngôn ngữ gốc của khoá (đứng đầu) và tiếng của câu luyện nói; ngôn ngữ khác tốn thêm credit nên để chủ trung tâm tự chọn.
  const [chosen, setChosen] = useState<string[]>(() => {
    const saved = usable.filter((language) => language.selected).map((language) => language.code);
    return saved.length > 0 ? saved : usable.filter((language, index) => index === 0 || language.sentencesOnly).map((language) => language.code);
  });
  const mixed = voice.languages.some((language) => language.voice !== null && SAMPLES.has(`${language.voice}-mixed`));

  const size = (language: Language) => {
    if (language.voice === null) return t('languageUnsupported');
    if (language.texts === 0) return t('languageNoText');
    if (language.chars === 0) return t('languageReady');
    return t('languageSize', { chars: language.chars, credits: Math.ceil(language.chars / voice.charsPerCredit) });
  };

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        onSubmit(chosen);
      }}
      className="flex flex-col gap-3"
    >
      <fieldset className="flex flex-col gap-1">
        <legend className="mb-1 font-medium text-ink">{t('languages')}</legend>
        {voice.languages.map((language) => {
          const name = names.of(language.code) ?? language.code;
          return (
            <div key={language.code} className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <label className="flex min-h-11 items-center gap-3">
                <input
                  type="checkbox"
                  className="size-5 accent-primary"
                  checked={chosen.includes(language.code)}
                  disabled={language.voice === null}
                  onChange={(event) => setChosen((list) => (event.target.checked ? [...list, language.code] : list.filter((code) => code !== language.code)))}
                />
                <span>
                  <span className="block font-medium text-ink">{language.sentencesOnly ? t('languageSentences', { language: name }) : name}</span>
                  <span className="num block text-[13px]">{size(language)}</span>
                </span>
              </label>
              {language.voice !== null && SAMPLES.has(language.voice) ? <Sample file={language.voice} label={t('listen')} name={t('listenOf', { language: name })} /> : null}
              {language.voice !== null && SAMPLES.has(`${language.voice}-mixed`) ? <Sample file={`${language.voice}-mixed`} label={t('listenMixed')} /> : null}
            </div>
          );
        })}
      </fieldset>
      {mixed ? <p>{t('mixedNote')}</p> : null}
      <div className="flex gap-2">
        <Button type="submit" variant="primary" pending={pending} disabled={chosen.length === 0}>
          {t(voice.enabled ? 'save' : 'enable')}
        </Button>
        {onCancel ? <Button onClick={onCancel}>{t('cancel')}</Button> : null}
      </div>
    </form>
  );
}

/** Nút phát một file nghe thử; rời màn thì dừng. */
function Sample({ file, label, name }: { file: string; label: string; name?: string }) {
  const t = useTranslations('centerAdmin.studio.voice');
  const audio = useRef<HTMLAudioElement | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => () => audio.current?.pause(), []);
  return (
    <>
      <Button
        aria-label={name}
        onClick={() => {
          audio.current ??= new Audio(`/voices/${file}.mp3`);
          audio.current.currentTime = 0;
          setFailed(false);
          audio.current.play().catch(() => setFailed(true));
        }}
      >
        <svg aria-hidden="true" viewBox="0 0 16 16" className="size-3.5 fill-current">
          <path d="M4 2.5v11l9-5.5z" />
        </svg>
        {label}
      </Button>
      {failed ? (
        <span role="alert" className="text-negative">
          {t('listenFailed')}
        </span>
      ) : null}
    </>
  );
}

/** Bảng giá trước khi trả: đúng các số server đã tính, server tính lại lúc xác nhận và từ chối nếu khác. */
function OrderDialog({ renew, quote, balance, pending, error, onConfirm, onCancel }: { renew: boolean; quote: Quote; balance: number; pending: boolean; error: string | null; onConfirm: () => void; onCancel: () => void }) {
  const t = useTranslations('centerAdmin.studio.voice');
  const format = useFormatter();
  const short = quote.credits - balance;
  const rows: [string, string][] = [
    [t('confirmChars'), format.number(quote.chars)],
    ...(quote.leftoverUsed > 0 ? ([[t('confirmLeftover'), format.number(quote.leftoverUsed)]] as [string, string][]) : []),
    [t('confirmCredits'), t('credits', { credits: quote.credits })],
    ...(short <= 0 && quote.credits > 0 ? ([[t('confirmBalance'), t('credits', { credits: balance - quote.credits })]] as [string, string][]) : []),
    [t('confirmAfter'), format.number(quote.leftoverAfter)],
  ];
  return (
    <ConfirmDialog
      title={t(renew ? 'confirmRenewTitle' : 'confirmTitle')}
      hint={t('confirmHint')}
      confirmLabel={quote.credits > 0 ? t('confirm', { credits: quote.credits }) : t('confirmFree')}
      confirmVariant={quote.credits > 0 ? 'credit' : 'primary'}
      cancelLabel={t('cancel')}
      pending={pending}
      confirmDisabled={short > 0}
      error={error}
      onConfirm={onConfirm}
      onCancel={onCancel}
    >
      <dl className="grid grid-cols-[1fr_auto] gap-x-6 gap-y-1.5">
        {rows.map(([label, value]) => (
          <div key={label} className="contents">
            <dt className="text-muted">{label}</dt>
            <dd className="num text-right font-semibold text-ink">{value}</dd>
          </div>
        ))}
      </dl>
      {short > 0 ? (
        <div className="mt-3 flex flex-wrap items-center gap-3">
          <p className="text-negative">{t('short', { credits: short })}</p>
          <Link href="/admin/wallet/topup" className={`${BUTTON_BASE} ${CREDIT_BUTTON}`}>
            {t('topup')}
          </Link>
        </div>
      ) : null}
    </ConfirmDialog>
  );
}
