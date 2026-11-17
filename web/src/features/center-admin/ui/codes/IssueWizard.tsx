'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { CheckIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { PlanetArt } from '@/shared/ui/PlanetArt';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { worldOfCourse } from '@/shared/worlds';
import { COURSES_KEY } from '../CoursesScreen';
import { ISSUE_OPTIONS_KEY, type IssueOptions } from '../issueOptions';

type Batch = components['schemas']['BatchView'];
type CoursePage = components['schemas']['PageResponseCourseView'];

const DURATIONS = [3, 6, 12] as const;
const QUICK_QUANTITIES = [10, 30, 50, 100] as const;
const STEPS = ['course', 'quantity', 'term', 'review'] as const;
type Step = (typeof STEPS)[number];

/**
 * Tạo lô mã theo từng bước (Figma V5-04): khoá học, số lượng, thời hạn, rồi xem lại chi phí và tạo. Credit bị trừ ngay ở bước cuối
 * (api khoá dòng trung tâm, một `requestId` cho mỗi lần mở: bấm đúp hay mạng chập chờn cũng chỉ tạo một lô).
 */
export function IssueWizard({ options, onClose, onCreated }: { options: IssueOptions; onClose: () => void; onCreated: (batch: Batch) => void }) {
  const t = useTranslations('centerAdmin.codes');
  const tw = useTranslations('centerAdmin.codes.wizard');
  const tCommon = useTranslations('common');
  const tWorld = useTranslations('student.worlds');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  // Mỗi lần mở một requestId (AGENTS.md, mục Web): gửi lại sau lỗi mạng thì api chỉ tạo một lô.
  const [requestId] = useState(() => crypto.randomUUID());
  const [step, setStep] = useState<Step>('course');
  const [quantity, setQuantity] = useState(50);
  const [months, setMonths] = useState<number>(12);
  const [validityFrom, setValidityFrom] = useState<'ACTIVATION' | 'ISSUE'>('ACTIVATION');
  const [label, setLabel] = useState('');
  const [courseId, setCourseId] = useState<string | null>(null);

  // Khác khoá với danh sách phân trang của CoursesScreen (hình dạng dữ liệu khác nhau không dùng chung khoá). Gồm cả khoá kho đã
  // thêm vào app: mã của chúng phát ở đây như khoá của trung tâm. `details` để hiện số chặng và bài.
  const courses = useQuery({
    queryKey: [...COURSES_KEY, 'select', 'details'],
    queryFn: () => api.get<CoursePage>('/api/admin/courses', { size: 100, includeLibrary: true, details: true }),
  });
  const courseList = courses.data?.items ?? [];
  const selected = courseList.find((course) => course.id === courseId) ?? courseList[0];

  // Giá mỗi mã theo nguồn của khoá (khoá riêng OWN, khoá kho LIBRARY) và số tháng, đúng như api tính (`code.credit_cost`).
  const perCode = (months: number) => options.creditCost?.[selected?.source ?? 'OWN']?.[String(months)] ?? 0;
  const per = perCode(months);
  const quantityOk = Number.isInteger(quantity) && quantity >= 1 && quantity <= (options.maxPerBatch ?? 0);
  const cost = per * (quantityOk ? quantity : 0);
  const balance = options.creditBalance ?? 0;
  const notEnough = cost > balance;

  const create = useMutation({
    mutationFn: () =>
      api.post<Batch>('/api/admin/code-batches', {
        courseId: selected?.id,
        quantity,
        durationMonths: months,
        validityFrom,
        label: label.trim() || null,
        requestId,
      }),
    onSuccess: (batch) => onCreated(batch),
    // Bị khoá tạo mã sau khi form đã mở (job mức nạp tối thiểu): đọc lại để màn hiện khối giải thích thay cho form.
    onError: (error) => {
      if (error instanceof ApiError && error.code === 'CODE_ISSUING_BLOCKED') void queryClient.invalidateQueries({ queryKey: ISSUE_OPTIONS_KEY });
    },
  });

  if (courses.isSuccess && courseList.length === 0) {
    return (
      <div className="flex flex-col items-start gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-5">
        <p className="text-sm">{t('needCourse')}</p>
        <div className="flex gap-2">
          <Link href="/admin/courses" className="inline-flex h-10 items-center rounded-[var(--radius-control)] bg-primary px-4 text-sm font-medium text-white">
            {t('goCourses')}
          </Link>
          <Button variant="ghost" onClick={onClose}>
            {t('form.cancel')}
          </Button>
        </div>
      </div>
    );
  }

  const index = STEPS.indexOf(step);
  const world = selected ? worldOfCourse(selected.id ?? '', selected.world) : null;
  const next = () => setStep(STEPS[Math.min(index + 1, STEPS.length - 1)]);
  const back = () => setStep(STEPS[Math.max(index - 1, 0)]);
  const termText = validityFrom === 'ISSUE' ? tw('fromIssue') : tw('fromActivation');

  return (
    <section aria-labelledby="wizard-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 id="wizard-title" className="text-lg font-semibold">
            {tw('title')}
          </h2>
          <p className="mt-1 max-w-[640px] text-sm text-muted">{tw('hint')}</p>
        </div>
        <Button variant="ghost" onClick={onClose}>
          {t('form.cancel')}
        </Button>
      </div>

      <ol className="mt-5 flex flex-wrap gap-x-6 gap-y-2" aria-label={tw('steps')}>
        {STEPS.map((value, i) => {
          const done = i < index;
          return (
            <li key={value}>
              <button
                type="button"
                disabled={!done}
                aria-current={i === index ? 'step' : undefined}
                onClick={() => setStep(value)}
                className="flex min-h-10 items-center gap-2 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-default"
              >
                <span
                  className={`num grid size-7 place-items-center rounded-full text-[13px] ${
                    i === index ? 'bg-primary text-white' : done ? 'bg-accent-soft text-accent-ink' : 'bg-raised text-muted'
                  }`}
                >
                  {done ? <CheckIcon /> : i + 1}
                </span>
                <span className={i === index ? 'text-ink' : 'text-muted'}>{tw(`step.${value}`)}</span>
              </button>
            </li>
          );
        })}
      </ol>

      {courses.isError ? (
        <div className="mt-4">
          <Notice tone="error">{errorText(courses.error)}</Notice>
          <Button className="mt-2" onClick={() => courses.refetch()}>
            {tCommon('retry')}
          </Button>
        </div>
      ) : null}

      <div className="mt-5">
        {step === 'course' ? (
          <fieldset>
            <legend className="mb-2 text-sm font-medium">{t('form.course')}</legend>
            <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
              {courseList.map((course) => {
                const w = worldOfCourse(course.id ?? '', course.world);
                const isSelected = course.id === selected?.id;
                return (
                  <label
                    key={`${course.source}:${course.id}`}
                    className={`flex cursor-pointer items-center gap-3 rounded-[var(--radius-card)] border-2 bg-surface p-3 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent ${
                      isSelected ? 'border-primary' : 'border-border hover:bg-raised/50'
                    }`}
                  >
                    <input type="radio" name="courseId" value={course.id} checked={isSelected} onChange={() => setCourseId(course.id ?? null)} className="sr-only" />
                    <PlanetArt world={w} size={44} className="size-14 flex-none overflow-hidden rounded-[10px]" />
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-sm font-semibold">{course.title}</span>
                      <span className="block truncate text-[13px] text-muted">
                        {tWorld(w.slug)} · {course.source === 'LIBRARY' ? tw('sourceLibrary') : tw('sourceOwn')}
                      </span>
                      {course.modules != null ? <span className="num block truncate text-xs text-muted">{tw('counts', { modules: course.modules ?? 0, lessons: course.lessons ?? 0 })}</span> : null}
                    </span>
                  </label>
                );
              })}
            </div>
          </fieldset>
        ) : null}

        {step === 'quantity' ? (
          <div className="max-w-md">
            <TextField
              label={t('form.quantity')}
              name="quantity"
              type="number"
              inputMode="numeric"
              min={1}
              max={options.maxPerBatch}
              required
              value={Number.isFinite(quantity) ? quantity : ''}
              onChange={(e) => setQuantity(e.target.valueAsNumber)}
              hint={t('form.quantityHint', { max: format.number(options.maxPerBatch ?? 0) })}
            />
            <div className="mt-3 flex flex-wrap gap-2" role="group" aria-label={tw('quick')}>
              {QUICK_QUANTITIES.filter((n) => n <= (options.maxPerBatch ?? 0)).map((n) => (
                <button
                  key={n}
                  type="button"
                  aria-pressed={quantity === n}
                  onClick={() => setQuantity(n)}
                  className={`num h-9 rounded-full border px-4 text-[13px] font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                    quantity === n ? 'border-primary bg-primary text-white' : 'border-control bg-surface hover:bg-raised'
                  }`}
                >
                  {n}
                </button>
              ))}
            </div>
          </div>
        ) : null}

        {step === 'term' ? (
          <div className="flex max-w-2xl flex-col gap-5">
            <fieldset>
              <legend className="mb-2 text-sm font-medium">{t('form.duration')}</legend>
              <div className="flex flex-wrap gap-2">
                {DURATIONS.map((n) => (
                  <label
                    key={n}
                    className={`flex min-h-12 cursor-pointer flex-col justify-center rounded-[var(--radius-control)] border-2 px-4 py-1.5 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent ${
                      months === n ? 'border-primary' : 'border-border hover:bg-raised/50'
                    }`}
                  >
                    <input type="radio" name="months" value={n} checked={months === n} onChange={() => setMonths(n)} className="sr-only" />
                    <span className="text-sm font-semibold">{t('months', { n })}</span>
                    <span className="num text-xs text-muted">{tw('pricePer', { per: perCode(n) })}</span>
                  </label>
                ))}
              </div>
            </fieldset>
            <fieldset>
              <legend className="mb-2 text-sm font-medium">{t('form.validity')}</legend>
              <div className="flex flex-col gap-2">
                {(['ACTIVATION', 'ISSUE'] as const).map((value) => (
                  <label key={value} className="flex min-h-10 cursor-pointer items-start gap-2 text-sm">
                    <input type="radio" name="validityFrom" value={value} checked={validityFrom === value} onChange={() => setValidityFrom(value)} className="mt-1 size-4 accent-[var(--accent)]" />
                    <span>
                      <span className="block font-medium">{value === 'ACTIVATION' ? t('form.fromActivation') : t('form.fromIssue')}</span>
                      <span className="block text-[13px] text-muted">{tw(value === 'ACTIVATION' ? 'fromActivationHint' : 'fromIssueHint')}</span>
                    </span>
                  </label>
                ))}
              </div>
            </fieldset>
            <TextField label={tw('note')} name="label" maxLength={100} autoComplete="off" hint={t('form.labelHint')} value={label} onChange={(e) => setLabel(e.target.value)} />
          </div>
        ) : null}

        {step === 'review' ? (
          <div className="grid gap-4 lg:grid-cols-2">
            <dl className="rounded-[var(--radius-card)] border border-border p-4 text-sm">
              <ReviewRow label={t('form.course')}>
                <span className="flex items-center gap-3">
                  {world ? <PlanetArt world={world} size={36} className="size-11 flex-none overflow-hidden rounded-[8px]" /> : null}
                  <span>
                    <span className="block font-semibold">{selected?.title}</span>
                    <span className="block text-[13px] text-muted">
                      {world ? `${tWorld(world.slug)} · ` : ''}
                      {selected?.source === 'LIBRARY' ? tw('sourceLibrary') : tw('sourceOwn')}
                    </span>
                  </span>
                </span>
              </ReviewRow>
              <ReviewRow label={t('form.quantity')}>{tw('codesCount', { n: quantity })}</ReviewRow>
              <ReviewRow label={tw('term')}>{t('months', { n: months })}</ReviewRow>
              <ReviewRow label={t('form.validity')}>{termText}</ReviewRow>
              <ReviewRow label={tw('note')}>{label.trim() || '—'}</ReviewRow>
              <ReviewRow label={tw('format')}>{tw('formatValue')}</ReviewRow>
            </dl>
            <div className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border p-4 text-sm">
              <h3 className="font-semibold">{tw('cost')}</h3>
              <Line label={tw('pricePerCode', { n: months })} value={tw('credit', { n: per })} />
              <Line label={tw('quantityTimes', { n: quantity })} value={tw('credit', { n: format.number(cost) })} />
              <Line label={tw('deduct')} value={`−${tw('credit', { n: format.number(cost) })}`} strong />
              <hr className="border-rule" />
              <Line label={tw('balanceNow')} value={format.number(balance)} />
              <Line label={tw('balanceAfter')} value={format.number(balance - cost)} strong negative={notEnough} />
              <p className="text-[13px] text-muted">{tw('priceNote', { per })}</p>
              {notEnough ? (
                <p role="alert" className="text-negative">
                  {t('form.notEnough', { total: format.number(cost), balance: format.number(balance) })}
                </p>
              ) : null}
            </div>
          </div>
        ) : null}
      </div>

      {create.isError ? (
        <div className="mt-4">
          <Notice tone="error">{errorText(create.error)}</Notice>
        </div>
      ) : null}

      <div className="mt-6 flex flex-wrap items-center justify-between gap-3">
        <p className="max-w-[460px] text-[13px] text-muted">{step === 'review' ? tw('idempotency') : ''}</p>
        <div className="flex gap-2">
          {index > 0 ? (
            <Button variant="ghost" onClick={back} disabled={create.isPending}>
              {tw('back')}
            </Button>
          ) : null}
          {step === 'review' ? (
            <Button variant="credit" pending={create.isPending} disabled={notEnough || !quantityOk || !selected} onClick={() => create.mutate()}>
              {t('form.submit', { quantity: quantityOk ? quantity : 0 })}
            </Button>
          ) : (
            <Button variant="primary" onClick={next} disabled={(step === 'course' && !selected) || (step === 'quantity' && !quantityOk)}>
              {tw('next')}
            </Button>
          )}
        </div>
      </div>
    </section>
  );
}

function ReviewRow({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 border-b border-rule py-2.5 first:pt-0 last:border-b-0 last:pb-0">
      <dt className="text-muted">{label}</dt>
      <dd className="text-right font-medium">{children}</dd>
    </div>
  );
}

function Line({ label, value, strong, negative }: { label: string; value: string; strong?: boolean; negative?: boolean }) {
  return (
    <p className={`num flex items-baseline justify-between gap-4 ${strong ? 'font-semibold' : ''} ${negative ? 'text-negative' : ''}`}>
      <span className={strong ? '' : 'text-muted'}>{label}</span>
      <span>{value}</span>
    </p>
  );
}
