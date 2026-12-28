'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { ApiError, apiRequest } from '@/shared/api/http';
import { callingCode } from '@/shared/callingCodes';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BTN_ORANGE, FOCUS } from '@/features/public-site/ui/styles';
import { inquiryProblems, normalizePhone, type InquiryField, type InquiryProblem } from './inquiry';

type Option = { key: string; name: string };
type Errors = Partial<Record<InquiryField, string>>;

// scroll-my: ô được đưa con trỏ tới không nằm dưới thanh trên và thanh dính đáy.
const FIELD = `scroll-my-32 h-12 w-full rounded-xl bg-site-paper-2 px-4 text-base font-normal text-site-text outline-2 outline-transparent focus-visible:outline-site-navy aria-[invalid=true]:outline-[#b42318]`;

/** Mã lỗi của api gắn được vào một ô; mã khác hiện ở cuối form. */
const FIELD_OF_CODE: Record<string, InquiryField> = {
  PARENT_NAME_INVALID: 'parentName',
  INQUIRY_CONTACT_REQUIRED: 'email',
  INQUIRY_EMAIL_INVALID: 'email',
  PHONE_INVALID: 'phone',
  CHILD_NAME_INVALID: 'childName',
  CHILD_AGE_INVALID: 'childAge',
};

/**
 * Form đăng ký tư vấn cuối trang khoá học, cho phụ huynh mọi nước. Gửi `POST /api/public/shop/centers/<slug>/inquiries` (cùng origin, không đăng nhập):
 * cần ít nhất email hoặc số điện thoại. Chỉ khách ở Việt Nam mới được hỏi tên của con (không bắt buộc): ít dữ liệu trẻ em nhất có thể.
 * Lỗi của api hiện theo mã (`errors.<CODE>`), không hiện câu của api.
 */
export function InquiryForm({ centerSlug, courses, initialCourse, country, inVietnam, courseLang }: {
  centerSlug: string;
  courses: readonly Option[];
  initialCourse: string;
  /** Nước của khách; rỗng là chưa biết. */
  country: string;
  inVietnam: boolean;
  /** `lang` của tên khoá khi khác tiếng giao diện. */
  courseLang?: string;
}) {
  const t = useTranslations('site.coursePage.form');
  const locale = useLocale();
  const errorText = useErrorMessage();
  const [state, setState] = useState<'idle' | 'sending' | 'done'>('idle');
  const [errors, setErrors] = useState<Errors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const form = useRef<HTMLFormElement>(null);
  const done = useRef<HTMLDivElement>(null);
  const hintId = useId();

  useEffect(() => {
    if (state === 'done') done.current?.focus();
  }, [state]);

  /** Hiện lỗi từng ô và đưa con trỏ tới ô sai đầu tiên theo thứ tự trên màn. */
  function show(next: Errors) {
    setErrors(next);
    const first = [...(form.current?.querySelectorAll<HTMLInputElement>('input[name]') ?? [])].find((input) => next[input.name as InquiryField]);
    first?.focus();
  }

  const problemText = (problem: InquiryProblem) =>
    problem === 'name' ? t('nameError') : problem === 'age' ? t('ageError') : errorText(new ApiError(400, problem === 'contact' ? 'INQUIRY_CONTACT_REQUIRED' : problem === 'email' ? 'INQUIRY_EMAIL_INVALID' : 'PHONE_INVALID', ''));

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const read = (name: string) => String(data.get(name) ?? '').trim();
    const values = { parentName: read('parentName'), email: read('email'), phone: read('phone'), childAge: read('childAge') };
    const problems = inquiryProblems(values, inVietnam);
    setFormError(null);
    if (Object.keys(problems).length) {
      show(Object.fromEntries(Object.entries(problems).map(([field, problem]) => [field, problemText(problem)])));
      return;
    }
    setErrors({});
    setState('sending');
    const childName = read('childName');
    try {
      await apiRequest(`/api/public/shop/centers/${encodeURIComponent(centerSlug)}/inquiries`, {
        method: 'POST',
        json: {
          courseKey: read('course'),
          kind: 'CONSULT',
          parentName: values.parentName,
          ...(values.phone ? { phone: normalizePhone(values.phone, inVietnam) } : {}),
          ...(values.email ? { email: values.email } : {}),
          ...(childName ? { childName } : {}),
          childAge: Number(values.childAge),
          ...(country ? { country } : {}),
          locale,
        },
      });
      setState('done');
    } catch (e) {
      setState('idle');
      const code = e instanceof ApiError ? e.code : '';
      const fields = e instanceof ApiError ? e.fields.map((item) => item.field) : [];
      const field = FIELD_OF_CODE[code] ?? (fields.find((name) => form.current?.elements.namedItem(name)) as InquiryField | undefined);
      // Ô không có trên form (tên con ở khách ngoài Việt Nam) thì hiện ở cuối form.
      if (field && form.current?.elements.namedItem(field)) show({ [field]: errorText(e) });
      else setFormError(errorText(e instanceof ApiError && e.status === 429 ? new ApiError(429, 'RATE_LIMITED', '') : e));
    }
  }

  if (state === 'done') {
    return (
      <div ref={done} tabIndex={-1} role="status" className={`rounded-3xl bg-white p-6 text-site-text md:p-8 ${FOCUS}`}>
        <p className="font-display text-2xl font-extrabold">{t('doneTitle')}</p>
        <p className="mt-2 text-base leading-[1.6] text-site-text-2">{t('doneBody')}</p>
      </div>
    );
  }

  const dial = callingCode(country);
  const phoneHint = inVietnam ? t('phoneHintVn') : dial ? t('phoneHintCode', { code: dial }) : t('phoneHint');
  const email = (
    <Field key="email" label={t('email')} error={errors.email} describedBy={hintId}>
      {(props) => <input {...props} name="email" type="email" inputMode="email" autoComplete="email" maxLength={254} className={FIELD} />}
    </Field>
  );
  const phone = (
    <Field key="phone" label={t('phone')} error={errors.phone} hint={phoneHint} describedBy={hintId}>
      {(props) => <input {...props} name="phone" type="tel" inputMode="tel" autoComplete="tel" placeholder={inVietnam ? '0912 345 678' : dial ? `${dial} …` : '+ …'} maxLength={24} className={FIELD} />}
    </Field>
  );

  return (
    <form ref={form} onSubmit={submit} noValidate className="flex flex-col gap-4 rounded-3xl bg-white p-5 text-site-text sm:p-7">
      <Field label={t('parentName')} error={errors.parentName}>
        {(props) => <input {...props} name="parentName" required maxLength={80} autoComplete="name" className={FIELD} />}
      </Field>
      <fieldset className="flex min-w-0 flex-col gap-3">
        <legend className="text-sm font-bold">{t('reach')}</legend>
        <p id={hintId} className="mt-1 text-[13px] leading-[1.5] text-site-muted">{t('reachHint')}</p>
        {/* Phụ huynh Việt quen để số điện thoại (Zalo); nơi khác email trước. */}
        {inVietnam ? [phone, email] : [email, phone]}
      </fieldset>
      <div className="grid gap-4 sm:grid-cols-[minmax(0,1fr)_130px] sm:items-end">
        {inVietnam ? (
          <Field label={t('childName')} error={errors.childName}>
            {(props) => <input {...props} name="childName" maxLength={30} autoComplete="off" className={FIELD} />}
          </Field>
        ) : null}
        <Field label={t('childAge')} error={errors.childAge}>
          {(props) => <input {...props} name="childAge" required type="number" inputMode="numeric" min={3} max={18} className={FIELD} />}
        </Field>
      </div>
      {courses.length === 1 ? <input type="hidden" name="course" value={courses[0]!.key} /> : null}
      <label hidden={courses.length === 1} className="flex flex-col gap-1.5 text-sm font-bold">
        {t('course')}
        <select name={courses.length === 1 ? undefined : 'course'} defaultValue={initialCourse} lang={courseLang} className={FIELD}>
          {courses.map((course) => (
            <option key={course.key} value={course.key}>
              {course.name}
            </option>
          ))}
        </select>
      </label>
      {formError ? (
        <p role="alert" className="text-sm font-bold text-[#b42318]">
          {formError}
        </p>
      ) : null}
      <button type="submit" disabled={state === 'sending'} className={`${BTN_ORANGE} min-h-[52px] w-full px-[22px] text-[15px] !whitespace-normal disabled:opacity-60 ${FOCUS}`}>
        {state === 'sending' ? t('sending') : t('submit')}
      </button>
      <p className="text-[13px] leading-[1.5] text-site-muted">
        {t.rich('privacy', {
          a: (chunks) => (
            <a href="/privacy" target="_blank" rel="noopener" className={`-my-2 inline-block py-3 font-bold text-site-navy underline ${FOCUS}`}>
              {chunks}
            </a>
          ),
        })}
      </p>
    </form>
  );
}

/** Một ô nhập: nhãn, gợi ý, lỗi. Gợi ý và lỗi nối với ô bằng `aria-describedby`. */
function Field({ label, hint, error, describedBy, children }: {
  label: string;
  hint?: string;
  error?: string;
  /** Gợi ý chung cho cả nhóm ô. */
  describedBy?: string;
  children: (props: { id: string; 'aria-describedby'?: string; 'aria-invalid'?: true }) => ReactNode;
}) {
  const id = useId();
  const ids = [describedBy, hint ? `${id}-hint` : null, error ? `${id}-error` : null].filter(Boolean).join(' ');
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <label htmlFor={id} className="text-sm font-bold">
        {label}
      </label>
      {children({ id, 'aria-describedby': ids || undefined, 'aria-invalid': error ? true : undefined })}
      {hint ? (
        <p id={`${id}-hint`} className="text-[13px] leading-[1.45] text-site-muted">
          {hint}
        </p>
      ) : null}
      {error ? (
        <p id={`${id}-error`} className="text-[13px] leading-[1.45] font-bold text-[#b42318]">
          {error}
        </p>
      ) : null}
    </div>
  );
}
