'use client';

import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { CODE_LENGTH, cleanCode } from '@/shared/passCode';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { useConsentLinks } from '@/shared/ui/LegalLinks';
import { LoadError } from '@/shared/ui/LoadError';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { Confetti } from './fx/Confetti';
import { sfx } from './fx/sfx';
import { InstallGuide } from './auth/InstallGuide';
import { NightShell } from './auth/NightShell';
import { SegmentedCode } from './auth/SegmentedCode';
import { codeErrorOf, CodeErrorBox, formatCode, ReadyCode } from './activationCode';
import { ChildSignUp, WriteItDown, type Registered } from './child/ChildSignUp';
import { enterSession } from './child/childAuth';
import { useStudentHome } from './hub/queries';
import { ArrowRightIcon } from './hub/icons';
import { BTN_NAVY, BTN_ORANGE, FOCUS } from './hub/styles';
import { CourseLanguageSwitch } from './CourseLanguage';
import { StudentLogin } from './StudentLogin';
import { claimPendingReferral } from './referral';
import { useSignOut } from './useSignOut';
import { useStudentMe } from './useStudentMe';

type Activated = components['schemas']['Activated'];
type ActivationContext = components['schemas']['Context'];
type Center = { name: string; logoUrl: string | null };

/** Sau khi một mã được dùng (kích hoạt, hay tạo tài khoản bằng mã): dùng mã mời đang chờ và làm mới những gì đổi theo khoá mới. */
function afterActivation(queryClient: QueryClient) {
  sfx.complete();
  // Link mời bạn (`/moi/<mã>`): dùng mã mời sau khi kích hoạt xong; kết quả không ảnh hưởng màn này.
  void claimPendingReferral().then(() => queryClient.invalidateQueries({ queryKey: ['student', 'referrals'] }));
  void queryClient.invalidateQueries({ queryKey: ['student', 'activation'] });
  void queryClient.invalidateQueries({ queryKey: ['student', 'enrollments'] });
  void queryClient.invalidateQueries({ queryKey: ['student', 'home'] });
  void queryClient.invalidateQueries({ queryKey: ['student', 'centers'] });
  // Nhiệm vụ và cửa hàng của em chưa có khoá thì api trả 404 (đã cache `null`): có khoá rồi phải hỏi lại.
  void queryClient.invalidateQueries({ queryKey: ['student', 'quests'] });
  void queryClient.invalidateQueries({ queryKey: ['student', 'shop'] });
}

/**
 * Trang đích của link trong QR trên thẻ (`/activate?code=...`; Figma V3-01 tới V3-06): mã đã điền sẵn. Học sinh chưa đăng
 * nhập thì đăng nhập trước ngay tại đây rồi vào thẳng bước kích hoạt, không bị đưa đi trang khác. Bé chưa có tài khoản tạo luôn bằng mã trên thẻ (Nhóm 19).
 */
export function ActivateScreen({ initialCode, initialSignUp = false, center }: { initialCode: string; initialSignUp?: boolean; center: Center }) {
  const t = useTranslations('student.activate');
  const me = useStudentMe();
  const queryClient = useQueryClient();
  const router = useRouter();
  const [wantsSignUp, setSigningUp] = useState(initialSignUp);
  // Mở thẳng form từ link chỉ khi đã BIẾT là chưa đăng nhập: em đang đăng nhập mở lại link cũ thì vào kích hoạt như thường. Đã mở form rồi thì giữ (xem dưới).
  const [opened, setOpened] = useState(false);
  if (wantsSignUp && !opened && me.data === null) setOpened(true);
  if (wantsSignUp && !opened && me.data) setSigningUp(false);
  const signingUp = wantsSignUp && opened;
  // Tài khoản vừa tạo bằng mã: hiện tên và mật khẩu một lần (chỉ trong bộ nhớ), rồi màn mở khoá như kích hoạt thường.
  const [created, setCreated] = useState<{ result: Registered; password: string } | null>(null);
  const [copied, setCopied] = useState(false);
  const [codeUsed, setCodeUsed] = useState(false);
  // Mã trên link đã dùng rồi (tạo tài khoản hay kích hoạt) thì không điền lại ở đâu nữa: máy ở lớp, bé kế tiếp đăng xuất ra ngay trên trang này.
  const linkCode = codeUsed ? '' : initialCode;
  const code = cleanCode(linkCode);

  // Đứng trước mọi nhánh theo phiên: tạo xong là đã đăng nhập, nhưng em phải thấy tên và mật khẩu trước đã.
  if (created && !copied) {
    // Vào lại sau khi mất câu trả lời thì không có `activated` để mở màn mở khoá: về trang chủ.
    const done = () => (created.result.activated ? setCopied(true) : router.replace('/'));
    return <WriteItDown center={center} username={created.result.session?.student?.username ?? ''} password={created.password} onDone={done} />;
  }
  if (created?.result.activated) {
    return <Success result={created.result.activated} center={center} onAnother={() => setCreated(null)} />;
  }

  // Đang tạo tài khoản thì form đứng trước MỌI nhánh theo phiên, tới khi tạo xong hay em quay lại: `me` tự hỏi lại (lỗi, hay cookie đã tới mà câu trả lời mất) mà thay form thì
  // mất những lần gửi đang nhớ, và em không bao giờ thấy tên với mật khẩu.
  if (signingUp) {
    return (
      <ChildSignUp
        center={center}
        initialCode={linkCode}
        onBack={() => setSigningUp(false)}
        onCreated={(result, password) => {
          setSigningUp(false);
          setCreated({ result, password });
          setCopied(false);
          setCodeUsed(true);
          void (result.session ? enterSession(queryClient, result.session) : Promise.resolve()).then(() => afterActivation(queryClient));
        }}
      />
    );
  }

  if (me.isPending) {
    return (
      <NightShell center={center}>
        <p className="text-site-muted">…</p>
      </NightShell>
    );
  }
  // Lỗi khác "chưa đăng nhập" (mất mạng, api lỗi): báo và cho thử lại, không hiện form đăng nhập cho em đã đăng nhập. Chỉ khi
  // CHƯA BIẾT (`undefined`; `null` là biết chưa đăng nhập): hỏi lại nền lỗi thì giữ nguyên màn, không làm mất thứ em đang gõ hay màn mở khoá thành công.
  if (me.data === undefined) {
    return (
      <NightShell center={center}>
        <LoadError error={me.error} onRetry={() => void me.refetch()} />
      </NightShell>
    );
  }
  if (!me.data) {
    return (
      <NightShell center={center} bubble={code ? t('bubbleCode') : t('bubbleHello')}>
        {code.length === CODE_LENGTH ? (
          <div className="mb-4">
            <ReadyCode code={code} />
          </div>
        ) : null}
        {/* Trên form đăng nhập: bé cầm thẻ lần đầu cần đúng nút này, không phải cuộn mới thấy. */}
        <div className="mb-5 flex flex-col gap-2 border-b-2 border-site-lift pb-5">
          <p className="text-center text-[15px] text-site-text-2">{t('noAccountLead')}</p>
          <button type="button" onClick={() => setSigningUp(true)} className={`${BTN_NAVY} w-full`}>
            {t('noAccount')}
          </button>
        </div>
        <StudentLogin onLoggedIn={(session) => void enterSession(queryClient, session)} />
      </NightShell>
    );
  }
  return <ActivateForm initialCode={linkCode} center={center} contact={me.data.student?.contact ?? ''} onActivated={() => setCodeUsed(true)} />;
}

function ActivateForm({ initialCode, center, contact, onActivated }: { initialCode: string; center: Center; contact: string; onActivated: () => void }) {
  const t = useTranslations('student.activate');
  const format = useFormatter();
  const consent = useConsentLinks();
  const queryClient = useQueryClient();
  const [code, setCode] = useState(() => formatCode(initialCode));
  const [agreed, setAgreed] = useState(false);
  const [done, setDone] = useState<Activated | null>(null);
  // Khoá sắp hết hạn: api từ chối (mã chưa bị dùng) kèm hạn hiện tại và hạn mới; em xác nhận thì gửi lại với `confirmRenew`.
  const [renew, setRenew] = useState<{ courseTitle: string; currentEnd: string; newEnd: string; months: number } | null>(null);

  // Em đã có khoá này và chưa tới lúc gia hạn: mã không dùng được (và chưa bị dùng), chỉ báo, không có nút xác nhận.
  const [owned, setOwned] = useState<{ courseTitle: string; currentEnd: string; renewFrom: string } | null>(null);

  const context = useQuery({ queryKey: ['student', 'activation'], queryFn: () => api.get<ActivationContext>('/api/student/activation') });
  const needsTerms = context.data ? !context.data.termsAccepted : false;

  const activate = useMutation({
    mutationFn: (confirmRenew: boolean) => api.post<Activated>('/api/student/activate', { code, acceptTerms: context.data ? agreed || !needsTerms : false, confirmRenew }),
    onError: (error) => {
      if (isApiError(error, 'COURSE_ALREADY_ACTIVE')) {
        const d = error.details as { courseTitle?: string; currentEnd?: string; newEnd?: string; months?: number };
        setRenew({ courseTitle: d.courseTitle ?? '', currentEnd: d.currentEnd ?? '', newEnd: d.newEnd ?? '', months: d.months ?? 0 });
      }
      if (isApiError(error, 'COURSE_ALREADY_OWNED')) {
        const d = error.details as { courseTitle?: string; currentEnd?: string; renewFrom?: string };
        setRenew(null);
        setOwned({ courseTitle: d.courseTitle ?? '', currentEnd: d.currentEnd ?? '', renewFrom: d.renewFrom ?? '' });
      }
    },
    onSuccess: (result) => {
      setRenew(null);
      setDone(result);
      onActivated();
      afterActivation(queryClient);
    },
  });

  const signOut = useSignOut((count) => t('signOutPending', { count }));

  if (done) {
    return (
      <Success
        result={done}
        center={center}
        onAnother={() => {
          setDone(null);
          setCode('');
          setRenew(null);
          activate.reset();
        }}
      />
    );
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    activate.mutate(false);
  }
  const date = (iso: string) => (iso ? format.dateTime(new Date(iso), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '');

  const codeError = codeErrorOf(activate.error);
  return (
    <NightShell
      center={center}
      title={t('title')}
      backHref="/"
      backLabel={t('back')}
      art={codeError ? { src: '/site/mascot-sad.webp', width: 320, height: 420, className: 'h-[170px] w-auto' } : { src: '/site/mascot-hint.webp', width: 320, height: 420, className: 'h-[170px] w-auto' }}
      bubble={codeError ? t(`bubble.${codeError}`) : undefined}
    >
      <form onSubmit={submit} className="flex flex-col gap-4">
        <h1 className="sr-only">{t('title')}</h1>
        <SegmentedCode
          label={t('code')}
          hint={t('codeHint')}
          groups={[4, 4, 4, 4]}
          display={cleanCode(code)}
          tone={codeError ? 'error' : 'normal'}
          name="code"
          value={code}
          onChange={(e) => {
            setCode(formatCode(e.target.value));
            setRenew(null);
            setOwned(null);
            if (activate.isError) activate.reset();
          }}
          autoComplete="off"
          autoCapitalize="characters"
          autoCorrect="off"
          spellCheck={false}
          required
          // Không đặt maxLength: mã dán từ tin nhắn có thể kèm khoảng trắng và gạch, `formatCode` tự bỏ và cắt 16 ký tự.
          minLength={CODE_LENGTH + 3}
        />
        {codeError ? (
          <CodeErrorBox name={codeError} error={activate.error} />
        ) : activate.isError && !renew && !owned ? (
          <ErrorNotice error={activate.error} />
        ) : null}
        {owned ? (
          <div role="alert" className="flex flex-col gap-2 rounded-2xl border-2 border-site-sky-text/40 bg-white px-4 py-3 text-site-text">
            <p className="font-display text-lg font-bold text-site-navy">{t('owned.title')}</p>
            <p className="text-[15px]">{t('owned.text', { course: owned.courseTitle, end: date(owned.currentEnd) })}</p>
            <p className="text-[15px]">{t('owned.keep', { renewFrom: owned.renewFrom ? format.dateTime(new Date(owned.renewFrom), { hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit', year: 'numeric' }) : '' })}</p>
          </div>
        ) : null}
        {renew ? (
          <div role="alert" className="flex flex-col gap-3 rounded-2xl border-2 border-site-sky-text/40 bg-white px-4 py-3 text-site-text">
            <p className="font-display text-lg font-bold text-site-navy">{t('renew.title')}</p>
            <p className="text-[15px]">{t('renew.text', { course: renew.courseTitle, end: date(renew.currentEnd), newEnd: date(renew.newEnd), months: renew.months })}</p>
            <div className="flex flex-col gap-2 sm:flex-row">
              <button type="button" disabled={activate.isPending} aria-busy={activate.isPending} onClick={() => activate.mutate(true)} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
                {t('renew.confirm', { months: renew.months })}
              </button>
              <button type="button" disabled={activate.isPending} onClick={() => { setRenew(null); activate.reset(); }} className={`min-h-11 w-full touch-manipulation rounded-2xl border-2 border-site-navy/20 px-4 font-display font-bold text-site-navy ${FOCUS}`}>
                {t('renew.later')}
              </button>
            </div>
          </div>
        ) : null}
        {context.isError ? <LoadError error={context.error} onRetry={() => void context.refetch()} /> : null}
        {needsTerms ? (
          // Vùng bấm cả dòng, tối thiểu 44px (AGENTS.md, mục Giao diện).
          <label className="flex min-h-11 items-start gap-3 text-[15px] text-site-text">
            <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} className="mt-0.5 size-6 shrink-0 accent-site-green" />
            <span>{consent.hasCenterPolicy ? t.rich('terms', { center: center.name, ...consent.tags }) : t.rich('termsMoov', consent.tags)}</span>
          </label>
        ) : null}
        <button
          type="submit"
          disabled={!context.data || (needsTerms && !agreed) || activate.isPending || renew !== null || owned !== null}
          aria-busy={activate.isPending}
          className={`${BTN_ORANGE} w-full disabled:opacity-60`}
        >
          {t('submit')}
        </button>
        <p className="flex flex-wrap items-center justify-center gap-x-3 text-sm text-site-muted">
          <span className="num">{t('signedInAs', { contact })}</span>
          <button type="button" disabled={signOut.isPending} onClick={() => signOut.mutate()} className={`min-h-11 touch-manipulation font-display font-semibold text-site-navy underline underline-offset-4 ${FOCUS}`}>
            {t('signOut')}
          </button>
        </p>
        {signOut.isError ? <ErrorNotice error={signOut.error} /> : null}
      </form>
    </NightShell>
  );
}

/** "Mở khoá thành công!" (V3-06): hành tinh của khoá, hạn học, gợi ý cài app, vào thế giới. */
function Success({ result, center, onAnother }: { result: Activated; center: Center; onAnother: () => void }) {
  const t = useTranslations('student.activate');
  const format = useFormatter();
  // Thế giới của khoá chỉ có trong `/api/student/home` (trang chủ vừa được làm mới sau khi kích hoạt).
  const home = useStudentHome();
  const course = home.data?.courses?.find((item) => item.course?.courseId === result.courseId)?.course;
  const world = worldOfCourse(result.courseId ?? '', course?.world);
  const until = result.accessEnd ? format.dateTime(new Date(result.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '';
  // Khoá chưa có bản xuất bản thì chưa có bản đồ: về trang chủ (thẻ "Sắp mở"). Trang chủ đang tải lại sau khi kích hoạt:
  // chờ xong mới biết khoá có bản đồ chưa, không dẫn nhầm.
  // Trang chủ lỗi: về trang chủ (nơi báo lỗi và thử lại), không để nút kẹt ở "…".
  const href = home.isError ? '/' : home.isFetching || !home.isSuccess ? null : course ? `/courses/${result.courseId}` : '/';

  return (
    <NightShell
      center={center}
      art={{ src: planetImage(world), width: 320, height: 320, className: 'h-[200px] w-auto' }}
      hero={
        <div className="relative">
          <Confetti count={26} spread={200} className="top-0 left-1/2 z-20" />
          <h1 className="font-display text-[30px] leading-tight font-bold">{t('doneTitle')}</h1>
          <p className="num mt-1 font-display text-[15px] font-semibold text-site-sky-text">
            {result.courseTitle}
            {until ? ` · ${t('until', { date: until })}` : ''}
          </p>
        </div>
      }
    >
      <div className="flex flex-col gap-4">
        <p role="status" className="text-base text-site-text-2">
          {t(result.renewed ? 'doneRenewed' : 'done', { course: result.courseTitle ?? '', center: result.centerName ?? center.name })}
        </p>
        {/* Khoá nhiều ngôn ngữ (V84): em xác nhận học bằng ngôn ngữ nào; chọn sẵn theo ngôn ngữ app, đổi lại được ở trang khoá. */}
        {course && (course.languages?.length ?? 0) >= 2 && course.language ? <CourseLanguageSwitch courseId={result.courseId ?? ''} languages={course.languages ?? []} language={course.language} /> : null}
        <InstallGuide center={center} />
        {href ? (
          <Link href={href} className={`${BTN_ORANGE} w-full`}>
            {t('toWorld')}
            <ArrowRightIcon size={20} stroke={2.5} />
          </Link>
        ) : (
          <span aria-hidden="true" className={`${BTN_ORANGE} w-full opacity-60`}>
            …
          </span>
        )}
        <button type="button" onClick={onAnother} className={`mx-auto min-h-11 touch-manipulation font-display font-semibold text-site-navy underline underline-offset-4 ${FOCUS}`}>
          {t('another')}
        </button>
      </div>
    </NightShell>
  );
}
