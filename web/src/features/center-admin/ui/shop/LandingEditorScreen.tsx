'use client';

/* eslint-disable @next/next/no-img-element -- ảnh công khai của trung tâm trong bucket, không qua image optimizer (AGENTS.md) */
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useRef, useState, type ChangeEvent } from 'react';
import { api, ApiError } from '@/shared/api/http';
import { useImageLimit } from '@/shared/api/useImageLimit';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useOrigin } from '@/shared/useOrigin';

type Testimonial = { quote: string; author: string };
type Content = { enabled: boolean; intro?: string | null; phone?: string | null; zaloUrl?: string | null; graderName?: string | null; graderBio?: string | null; testimonials: Testimonial[]; images: Record<string, string> };
type View = { courseId: string; courseTitle: string; blocked: boolean; blockedReason?: string | null; content: Content };

const SLOTS = ['hero', 'activity1', 'activity2', 'activity3', 'activity4', 'certificate', 'grader'] as const;
const MAX_TESTIMONIALS = 6;
const PHONE = /^\+?[0-9][0-9 .()-]{7,18}$/;
const ZALO = /^https:\/\/zalo\.me\/[0-9A-Za-z._-]{3,60}$/;
const TEXTAREA = 'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track';

const key = (courseId: string) => ['admin', 'shop', 'landing', courseId] as const;

/**
 * Phần RIÊNG của trung tâm trên trang giới thiệu khoá (V124): lời giới thiệu, liên hệ, giáo viên chấm bài, cảm nhận, ảnh. Phần còn lại của trang
 * (tên, tuổi, chặng, bài, học phí) tự dựng từ khoá nên không có ở đây. Mục nào để trống thì trang công khai ẩn mục đó. Ảnh lưu ngay khi chọn; chữ lưu bằng nút Lưu.
 */
export function LandingSection({ courseId }: { courseId: string }) {
  const errorText = useErrorMessage();
  const origin = useOrigin();
  // Không giữ cache: form chỉ nạp một lần lúc mở.
  const view = useQuery({ queryKey: key(courseId), queryFn: () => api.get<View>(`/api/admin/shop/landings/${courseId}`), gcTime: 0 });
  if (view.isPending) return <p role="status" className="text-sm text-muted">…</p>;
  if (!view.data) return <Notice tone="error">{errorText(view.error)}</Notice>;
  // Khoá theo khoá học, không theo lần tải: tải ảnh lên không được xoá chữ đang gõ.
  return <Editor key={courseId} courseId={courseId} view={view.data} origin={origin} />;
}

function Editor({ courseId, view, origin }: { courseId: string; view: View; origin: string | null }) {
  const t = useTranslations('centerAdmin.shop.landings');
  const limit = useImageLimit('landing');
  const errorText = useErrorMessage();
  const client = useQueryClient();
  const c = view.content;
  const [enabled, setEnabled] = useState(c.enabled);
  const [intro, setIntro] = useState(c.intro ?? '');
  const [phone, setPhone] = useState(c.phone ?? '');
  const [zalo, setZalo] = useState(c.zaloUrl ?? '');
  const [graderName, setGraderName] = useState(c.graderName ?? '');
  const [graderBio, setGraderBio] = useState(c.graderBio ?? '');
  const [testimonials, setTestimonials] = useState<Testimonial[]>(c.testimonials);
  const [saved, setSaved] = useState(false);
  const [checked, setChecked] = useState(false);
  const save = useMutation({
    mutationFn: () => api.put<View>(`/api/admin/shop/landings/${courseId}`, { enabled, intro, phone, zaloUrl: zalo, graderName, graderBio, testimonials }),
    onSuccess: (next) => {
      client.setQueryData(key(courseId), next);
      const stored = next.content;
      setEnabled(stored.enabled);
      setIntro(stored.intro ?? '');
      setPhone(stored.phone ?? '');
      setZalo(stored.zaloUrl ?? '');
      setGraderName(stored.graderName ?? '');
      setGraderBio(stored.graderBio ?? '');
      setTestimonials(stored.testimonials);
      setSaved(true);
    },
  });
  // Cùng luật với api (LandingService): báo ngay dưới ô sai thay vì chỉ một câu ở cuối form. Ô trống là hợp lệ (trang ẩn mục đó).
  const short = (value: string, min: number) => {
    const length = [...value.trim()].length;
    return length > 0 && length < min ? t('tooShort', { min, length }) : undefined;
  };
  const serverField = save.error instanceof ApiError && save.error.code === 'LANDING_TEXT_INVALID' ? save.error.details.field : undefined;
  const fromServer = (field: string) => (serverField === field ? t('noContact') : undefined);
  const problems = {
    intro: short(intro, 10),
    phone: phone.trim() && !PHONE.test(phone.trim()) ? t('phoneInvalid') : undefined,
    zalo: zalo.trim() && !ZALO.test(zalo.trim()) ? t('zaloInvalid') : undefined,
    graderName: short(graderName, 2),
    graderBio: short(graderBio, 5),
    testimonials: testimonials.map(({ quote, author }) => {
      if (!quote.trim() && !author.trim()) return undefined;
      return [...quote.trim()].length < 10 || [...author.trim()].length < 2 ? t('testimonialIncomplete') : undefined;
    }),
  };
  const invalid = [problems.intro, problems.phone, problems.zalo, problems.graderName, problems.graderBio, ...problems.testimonials].some(Boolean);
  const shown = (problem: string | undefined) => (checked ? problem : undefined);
  const submit = () => {
    setChecked(true);
    setSaved(false);
    if (invalid) save.reset();
    else save.mutate();
  };
  return (
    <>
      {view.blocked ? <Notice tone="error">{t('blocked', { reason: view.blockedReason ?? '' })}</Notice> : null}
      <p className="text-sm text-muted">{t('autoNote')}</p>

      <label className="flex min-h-11 items-center gap-3 text-base font-medium">
        <input type="checkbox" checked={enabled} onChange={(e) => { setEnabled(e.target.checked); setSaved(false); }} className="size-5" />
        {t('enabled')}
      </label>

      <section className="flex flex-col gap-3" aria-labelledby="landing-images">
        <h3 id="landing-images" className="text-lg font-semibold">{t('images')}</h3>
        <p className="text-sm text-muted">{t('imagesHint', { size: limit.size })}</p>
        <ul className="grid gap-3 sm:grid-cols-2">
          {SLOTS.map((slot) => (
            <li key={slot}>
              <ImageSlot courseId={courseId} slot={slot} url={c.images[slot]} />
            </li>
          ))}
        </ul>
      </section>

      <section className="flex flex-col gap-3" aria-labelledby="landing-text">
        <h3 id="landing-text" className="text-lg font-semibold">{t('texts')}</h3>
        <div>
          <label htmlFor="landing-intro" className="mb-2 block text-sm font-medium">{t('intro')}</label>
          <textarea id="landing-intro" value={intro} maxLength={300} rows={3} aria-invalid={shown(problems.intro) || fromServer('intro') ? true : undefined} onChange={(e) => { setIntro(e.target.value); setSaved(false); }} className={TEXTAREA} />
          <p className="mt-1.5 text-xs text-muted">{t('introHint')}</p>
          {shown(problems.intro) || fromServer('intro') ? <p role="alert" className="mt-1.5 text-xs text-negative">{shown(problems.intro) ?? fromServer('intro')}</p> : null}
        </div>
        <TextField label={t('phone')} error={shown(problems.phone)} hint={t('phoneHint')} value={phone} maxLength={20} inputMode="tel" onChange={(e) => { setPhone(e.target.value); setSaved(false); }} />
        <TextField label={t('zalo')} error={shown(problems.zalo)} hint={t('zaloHint')} value={zalo} maxLength={80} onChange={(e) => { setZalo(e.target.value); setSaved(false); }} />
        <TextField label={t('graderName')} error={shown(problems.graderName) ?? fromServer('graderName')} value={graderName} maxLength={80} onChange={(e) => { setGraderName(e.target.value); setSaved(false); }} />
        <TextField label={t('graderBio')} error={shown(problems.graderBio) ?? fromServer('graderBio')} hint={t('graderHint')} value={graderBio} maxLength={200} onChange={(e) => { setGraderBio(e.target.value); setSaved(false); }} />
      </section>

      <section className="flex flex-col gap-3" aria-labelledby="landing-testimonials">
        <h3 id="landing-testimonials" className="text-lg font-semibold">{t('testimonials')}</h3>
        <p className="text-sm text-muted">{t('testimonialsHint')}</p>
        <ul className="flex flex-col gap-3">
          {testimonials.map((item, index) => (
            <li key={index} className="flex flex-col gap-2 rounded-[var(--radius-card)] bg-raised p-3">
              <textarea
                aria-label={t('quote')}
                value={item.quote}
                maxLength={300}
                rows={3}
                onChange={(e) => { setTestimonials(testimonials.map((x, i) => (i === index ? { ...x, quote: e.target.value } : x))); setSaved(false); }}
                className={TEXTAREA}
              />
              <TextField label={t('author')} error={shown(problems.testimonials[index])} value={item.author} maxLength={80} onChange={(e) => { setTestimonials(testimonials.map((x, i) => (i === index ? { ...x, author: e.target.value } : x))); setSaved(false); }} />
              <Button onClick={() => { setTestimonials(testimonials.filter((_, i) => i !== index)); setSaved(false); }} className="self-start">{t('removeTestimonial')}</Button>
            </li>
          ))}
        </ul>
        {testimonials.length < MAX_TESTIMONIALS ? (
          <Button onClick={() => { setTestimonials([...testimonials, { quote: '', author: '' }]); setSaved(false); }} className="self-start">{t('addTestimonial')}</Button>
        ) : null}
      </section>

      {checked && invalid ? <Notice tone="error">{t('fixFields')}</Notice> : null}
      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      {saved ? <p role="status" className="text-sm font-medium text-positive">{t('saved')}</p> : null}
      <div className="flex flex-wrap items-center gap-3">
        <Button variant="primary" pending={save.isPending} onClick={submit}>{t('save')}</Button>
        {origin ? <PublicLink courseId={courseId} origin={origin} /> : null}
      </div>
    </>
  );
}

/** Link xem trang công khai: trang Moov (bỏ tên trung tâm khỏi host) và slug của trung tâm lấy từ host đang mở (`<slug>.app...`). */
function PublicLink({ courseId, origin }: { courseId: string; origin: string }) {
  const t = useTranslations('centerAdmin.shop.landings');
  const url = new URL(origin);
  const slug = url.host.split('.')[0];
  const base = `${url.protocol}//${url.host.slice(url.host.indexOf('.') + 1)}`;
  return (
    <a href={`${base}/parents/${slug}/courses/${courseId}`} target="_blank" rel="noopener noreferrer" className="inline-flex min-h-11 items-center text-sm font-medium text-accent-ink underline">
      {t('viewPublic')}
    </a>
  );
}

/** Một ô ảnh: chọn file là tải lên ngay (api xử lý lại ảnh, tối đa 4MB, PNG hoặc JPG). */
function ImageSlot({ courseId, slot, url }: { courseId: string; slot: (typeof SLOTS)[number]; url?: string }) {
  const t = useTranslations('centerAdmin.shop.landings');
  const errorText = useErrorMessage();
  const client = useQueryClient();
  const input = useRef<HTMLInputElement>(null);
  const done = (next: View) => client.setQueryData(key(courseId), next);
  const upload = useMutation({
    mutationFn: (file: File) => {
      const form = new FormData();
      form.append('file', file);
      return api.putForm<View>(`/api/admin/shop/landings/${courseId}/images/${slot}`, form);
    },
    onSuccess: done,
  });
  const remove = useMutation({ mutationFn: () => api.del<View>(`/api/admin/shop/landings/${courseId}/images/${slot}`), onSuccess: done });
  const pick = (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (file) upload.mutate(file);
  };
  return (
    <div className="flex flex-col gap-2 rounded-[var(--radius-card)] bg-raised p-3">
      <p className="text-sm font-medium">{t(`slot.${slot}`)}</p>
      <div className="aspect-[16/9] overflow-hidden rounded-[var(--radius-control)] bg-surface">
        {url ? <img src={url} alt="" className="size-full object-cover" /> : <div className="grid size-full place-items-center text-sm text-muted">{t('noImage')}</div>}
      </div>
      <input ref={input} type="file" accept="image/png,image/jpeg" onChange={pick} className="sr-only" aria-label={t(`slot.${slot}`)} />
      <div className="flex flex-wrap gap-2">
        <Button pending={upload.isPending} onClick={() => input.current?.click()}>{url ? t('replaceImage') : t('addImage')}</Button>
        {url ? <Button pending={remove.isPending} onClick={() => remove.mutate()}>{t('removeImage')}</Button> : null}
      </div>
      {upload.isError ? <Notice tone="error">{errorText(upload.error)}</Notice> : null}
    </div>
  );
}
