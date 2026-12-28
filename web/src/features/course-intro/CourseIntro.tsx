'use client';

/* eslint-disable @next/next/no-img-element -- ảnh hành tinh tĩnh trong public/site */
import Link from 'next/link';
import { useTranslations } from 'next-intl';
import { useId, useState, type ReactNode } from 'react';
import { localeTag } from '@/i18n/config';
import { BTN_ORANGE, FOCUS, FOCUS_LIGHT } from '@/features/student/ui/hub/styles';
import { formatUsd } from '@/shared/price';
import { planetImage, WORLD_MAP_THEME, type WorldInfo } from '@/shared/worlds';
import type { CourseIntroData, IntroMode } from './types';

/** Cam đậm cho chữ trên nền kem/trắng: cam của logo chỉ ~2,6:1 trên nền đó; màu này đạt hơn 5:1. */
const ACCENT = 'text-[#b4440a]';
const MAX_PROJECT_CHIPS = 18;

export type IntroAction = { label: string; href?: string; onClick?: () => void };

/** `usdCents` khác null là khách trả USD: hiện giá này thay cho VND (`shared/price.ts`). */
export type IntroPrice = { priceVnd: number; usdCents?: number | null; listPriceVnd?: number | null; durationMonths: number; several: boolean };

const money = (vnd: number, locale: string) => new Intl.NumberFormat(localeTag(locale), { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }).format(vnd);
const priceText = (price: IntroPrice, locale: string) => (price.usdCents ? formatUsd(price.usdCents) : money(price.priceVnd, locale));

function ActionButton({ action, className }: { action: IntroAction; className: string }) {
  const body = (
    <>
      {action.label}
      <svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round"><path d="M5 12h14M13 6l6 6-6 6" /></svg>
    </>
  );
  return action.href ? <Link href={action.href} className={className}>{body}</Link> : <button type="button" onClick={action.onClick} className={className}>{body}</button>;
}

function Check({ className = '' }: { className?: string }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" strokeWidth="3.4" strokeLinecap="round" strokeLinejoin="round" className={className}><path d="M5 12.5l4.5 4.5L19 7" /></svg>
  );
}

/**
 * Giới thiệu khoá, MỘT component cho trang phụ huynh (`mode="public"`) và trang giới thiệu trong app (`mode="learner"`). Bố cục theo thiết kế
 * "Giới thiệu khoá – bản làm mới": hero, lộ trình chọn chặng, dải dự án, kỹ năng, chứng chỉ, phụ huynh, CTA. Chỉ trình bày: số liệu tính ở server
 * (`CourseOverviews`), tiến độ và đích "Học tiếp" do trang truyền vào.
 */
export function CourseIntro({ mode, data, world, locale, back, byline, languageBlock, learner, cta, contentLang, ctaNote }: {
  mode: IntroMode;
  data: CourseIntroData;
  world: WorldInfo;
  locale: string;
  back: { href: string; label: string };
  /** Ngay dưới tên khoá, như dòng nhà phát triển của App Store (trang công khai: trung tâm dạy và nước bán). */
  byline?: ReactNode;
  /** Khối "Học bằng"; bỏ trống thì không hiện. */
  languageBlock?: ReactNode;
  /** Chỉ mode learner: tiến độ và nút đi tiếp. `stageIndex` là chặng mở sẵn trong lộ trình. */
  learner?: { done: number; total: number; stageIndex: number; stageTitle: string | null; action: IntroAction; /** Nút ở CTA cuối trang; bỏ trống thì không có (lần đầu vào khoá chỉ có một nút, ở hero). */ bottomAction?: IntroAction };
  /** Chỉ mode public: giá (cửa hàng của trung tâm) và nút đăng ký. Bỏ trống (khoá không bán ở nước của khách) thì không có khối kêu gọi. */
  cta?: { price: IntroPrice | null; action: IntroAction };
  /** Chữ của khoá khác tiếng giao diện: `title` cho tên khoá, `text` cho mô tả, chặng, bài, kỹ năng… (thuộc tính `lang`). Bỏ trống là cùng tiếng. */
  contentLang?: { title?: string; text?: string };
  /** Dòng ngay trên nút đăng ký cuối trang (khoá không dạy bằng tiếng đang xem). */
  ctaNote?: string;
}) {
  const t = useTranslations('courseIntro');
  const theme = WORLD_MAP_THEME[world.slug];
  const [selected, setSelected] = useState(mode === 'learner' ? (learner?.stageIndex ?? 0) : 0);
  const panelId = useId();
  // Trang công khai cùng khung rộng với các mục còn lại của trang phụ huynh; trong app là cột 6xl.
  const MAXW = mode === 'public' ? 'max-w-[1440px]' : 'max-w-6xl';
  const PX = mode === 'public' ? 'px-4 sm:px-8 lg:px-20' : 'px-4 sm:px-7';
  const { stages } = data;
  const lang = contentLang?.text;
  const current = Math.min(selected, Math.max(stages.length - 1, 0));
  const stage = stages[current];
  const kidSmall = (data.ageMax ?? 99) <= 8;
  const kid = t(kidSmall ? 'kidSmall' : 'kidBig');
  const Kid = kid.charAt(0).toLocaleUpperCase(locale) + kid.slice(1);
  // Mọi chuỗi có thể gọi trẻ là "bé" (đến 8 tuổi) hay "con": {kid} giữa câu, {Kid} đầu câu.
  const tt = (key: string, values?: Record<string, string | number>) => t(key as never, { kid, Kid, ...values } as never);
  const withCourseText = (key: string, name: string, value: string) => {
    const [before, after = ''] = tt(key, { [name]: '\u0000' }).split('\u0000');
    return <>{before}<span lang={lang}>{value}</span>{after}</>;
  };
  const age = data.ageMin && data.ageMax ? tt('ages', { min: data.ageMin, max: data.ageMax }) : data.ageMin ? tt('ageFrom', { Kid, n: data.ageMin }) : null;
  const badges = [...(age ? [{ label: age, lang: undefined }] : []), ...data.badges.map((badge) => ({ label: badge.title, lang }))];
  const projectsTotal = data.projects.length;
  const stats = [
    stages.length ? { value: stages.length, label: tt('statCount.stages', { n: stages.length }) } : null,
    data.lessonsTotal ? { value: data.lessonsTotal, label: tt('statCount.lessons', { n: data.lessonsTotal }) } : null,
    projectsTotal ? { value: projectsTotal, label: tt('statCount.projects', { n: projectsTotal }) } : null,
    data.hasCertificate ? { value: 1, label: tt('stats.certificate') } : null,
  ].filter((stat): stat is { value: number; label: string } => stat !== null);
  const percent = learner && learner.total > 0 ? Math.round((learner.done / learner.total) * 100) : 0;
  const shownProjects = data.projects.slice(0, MAX_PROJECT_CHIPS);
  const price = cta?.price ?? null;

  return (
    <div className="text-site-ink">
      {/* 1. Hero */}
      <section className="bg-site-orange-soft" aria-labelledby={`${panelId}-title`}>
        <div className={`mx-auto grid ${MAXW} gap-6 ${PX} pb-10 pt-[max(0.5rem,env(safe-area-inset-top))] lg:grid-cols-[minmax(0,1fr)_minmax(0,380px)] lg:gap-10 lg:pb-14`}>
          <div className="min-w-0">
            <Link href={back.href} className={`inline-flex min-h-12 items-center gap-2 rounded-xl pr-2 font-display font-bold ${FOCUS}`}>
              <svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round"><path d="M19 12H5M11 6l-6 6 6 6" /></svg>
              {back.label}
            </Link>
            {badges.length ? (
              <ul className="mt-2 flex flex-wrap gap-2">
                {badges.map(({ label, lang: badgeLang }, index) => (
                  <li key={`${index}-${label}`} lang={badgeLang} className={`rounded-full border px-3 py-1.5 font-display text-sm font-bold ${index === 0 ? 'border-site-night bg-site-night text-white' : 'border-[#e8cfa8] bg-white/70'}`}>{label}</li>
                ))}
              </ul>
            ) : null}
            <h1 id={`${panelId}-title`} lang={contentLang?.title} className="mt-4 font-display text-4xl font-extrabold leading-[1.1] break-words sm:text-5xl lg:text-[56px]">{data.title}</h1>
            {byline}
            {data.description ? <p lang={lang} className="mt-4 max-w-[34rem] whitespace-pre-line break-words text-lg leading-relaxed text-site-text-2">{data.description}</p> : null}
            {stats.length ? (
              <dl className="mt-6 grid grid-cols-2 gap-3 sm:grid-cols-4 lg:max-w-[40rem]">
                {stats.map((stat) => (
                  <div key={stat.label} className="rounded-2xl border border-[#f1dcc0] bg-white px-4 py-3">
                    <dd className={`font-display text-3xl font-extrabold ${ACCENT}`}>{stat.value}</dd>
                    <dt className="text-sm font-semibold leading-snug">{stat.label}</dt>
                  </div>
                ))}
              </dl>
            ) : null}
            {mode === 'learner' && learner ? (
              <div className="mt-5 flex flex-col gap-3 rounded-2xl bg-site-night p-4 text-white sm:flex-row sm:items-center lg:max-w-[40rem]">
                <div className="min-w-0 flex-1">
                  <p className="text-sm font-semibold text-site-sky-text">
                    {learner.stageTitle ? tt('learner.studying', { Kid, stage: learner.stageTitle }) : tt('learner.finished')}
                  </p>
                  <div className="mt-2 flex items-center gap-3">
                    <div role="progressbar" aria-label={tt('learner.progress')} aria-valuemin={0} aria-valuemax={learner.total} aria-valuenow={learner.done} className="h-2.5 flex-1 overflow-hidden rounded-full bg-white/25">
                      <div className="h-full rounded-full bg-site-orange" style={{ width: `${percent}%` }} />
                    </div>
                    <span className="font-display text-sm font-extrabold whitespace-nowrap">{tt('learner.count', { done: learner.done, total: learner.total })} · {percent}%</span>
                  </div>
                </div>
                <ActionButton action={learner.action} className={`${BTN_ORANGE} h-12 px-5 text-base`} />
              </div>
            ) : null}
          </div>
          <div className="flex min-w-0 flex-col gap-4">
            <div className="grid min-h-48 place-items-center rounded-[28px] p-6 lg:flex-1" style={{ backgroundColor: theme.bg }}>
              <img src={planetImage(world)} alt="" width={240} height={240} className="size-40 object-contain sm:size-56" />
            </div>
            {languageBlock ? <div className="rounded-2xl border border-[#f1dcc0] bg-white p-4">{languageBlock}</div> : null}
          </div>
        </div>
      </section>

      {/* 2. Lộ trình */}
      {stages.length ? (
        <section className="bg-white" aria-labelledby={`${panelId}-path`}>
          <div className={`mx-auto ${MAXW} ${PX} py-12 lg:py-16`}>
            <p className={`font-display text-sm font-extrabold uppercase tracking-wide ${ACCENT}`}>{tt('path.eyebrow')}</p>
            <h2 id={`${panelId}-path`} className="mt-1 max-w-3xl font-display text-3xl font-extrabold leading-tight sm:text-4xl">{data.hasCertificate ? tt('path.title', { n: stages.length }) : tt('path.titleShort', { n: stages.length })}</h2>
            <p className="mt-3 max-w-2xl text-lg text-site-text-2">{tt('path.lead')}</p>

            <div className="-mx-4 mt-8 overflow-x-auto px-4 pb-3 sm:mx-0 sm:px-0">
              <ol className="flex min-w-max items-start sm:min-w-0">
                {stages.map((item, index) => {
                  const on = index === current;
                  return (
                    <li key={item.id} className={`relative min-w-[8.5rem] flex-1 ${index < stages.length - 1 ? "after:absolute after:left-[calc(50%+2.25rem)] after:right-[calc(-50%+2.25rem)] after:top-8 after:border-t-4 after:border-dashed after:border-[#f3d6ad] after:content-['']" : ''}`}>
                      <button type="button" aria-pressed={on} aria-controls={panelId} onClick={() => setSelected(index)} className={`relative z-10 flex w-full flex-col items-center gap-2 rounded-2xl px-1 py-1 text-center ${FOCUS}`}>
                        <span className={`grid size-16 place-items-center rounded-2xl border-2 font-display text-2xl font-extrabold shadow-[0_4px_0_#f3d6ad] ${on ? 'border-site-orange bg-site-orange text-site-night shadow-[0_4px_0_var(--site-orange-edge)]' : 'border-[#f3d6ad] bg-white'}`}>{index + 1}</span>
                        <span lang={lang} className="font-display text-sm font-extrabold leading-snug sm:text-base">{item.title}</span>
                        <span className="text-sm font-semibold text-site-muted">{tt('path.lessons', { n: item.lessons.length })}</span>
                      </button>
                    </li>
                  );
                })}
              </ol>
            </div>

            {stage ? (
              <div id={panelId} role="region" aria-label={tt('path.stageLabel', { n: current + 1, title: stage.title })} className="mt-6 grid gap-6 rounded-3xl border border-site-line bg-white p-5 shadow-[0_8px_30px_rgb(11_37_81/0.07)] sm:p-8 lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)] lg:gap-10">
                <div className="min-w-0">
                  <p className="flex items-center gap-3">
                    <span className="rounded-full bg-site-orange-soft px-3 py-1 font-display text-sm font-extrabold">{tt('path.stage', { n: current + 1 })}</span>
                    <span className="text-sm font-semibold text-site-muted">{tt('path.lessons', { n: stage.lessons.length })}</span>
                  </p>
                  <h3 lang={lang} className="mt-3 font-display text-3xl font-extrabold leading-tight break-words">{stage.title}</h3>
                  {stage.theme ? <p className="mt-2 text-lg font-semibold text-site-text-2">{withCourseText('path.theme', 'theme', stage.theme)}</p> : null}
                  {stage.outcome ? (
                    <div className="mt-4 rounded-2xl bg-[#eaf7f0] p-4">
                      <p className="flex items-center gap-2 font-display text-sm font-extrabold text-[#0f6b3a]"><Check />{tt('path.outcome')}</p>
                      <p lang={lang} className="mt-1 text-lg leading-snug">{stage.outcome}</p>
                    </div>
                  ) : null}
                </div>
                <div className="min-w-0">
                  <h4 className="font-display text-base font-extrabold">{tt('path.stageLessons')}</h4>
                  <ul className="mt-3 grid gap-2 sm:grid-cols-2">
                    {stage.lessons.map((lesson, index) => (
                      <li key={lesson.id} className={`flex min-h-12 items-center gap-3 rounded-xl px-3 py-2 ${lesson.done ? 'bg-[#eaf7f0]' : 'bg-site-orange-soft'}`}>
                        {lesson.done ? (
                          <span className="grid size-7 shrink-0 place-items-center rounded-full bg-[#0f6b3a] text-white"><Check /><span className="sr-only">{tt('path.done')}</span></span>
                        ) : (
                          <span className="grid size-7 shrink-0 place-items-center rounded-full bg-white font-display text-sm font-extrabold">{index + 1}</span>
                        )}
                        <span lang={lang} className="min-w-0 font-display text-[15px] font-bold leading-snug break-words">{lesson.title}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              </div>
            ) : null}

            <ul className="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              {(['explore', 'steps', 'project', 'quiz'] as const).filter((key) => key !== 'project' || projectsTotal > 0).map((key) => (
                <li key={key} className="rounded-2xl border border-site-line bg-white p-5">
                  <h3 className="font-display text-lg font-extrabold">{tt(`formats.${key}.title`)}</h3>
                  <p className="mt-1 text-[15px] leading-relaxed text-site-text-2">{tt(`formats.${key}.body`)}</p>
                </li>
              ))}
            </ul>
          </div>
        </section>
      ) : null}

      {/* 3. Dải dự án */}
      {projectsTotal ? (
        <section className="bg-site-night text-white" aria-labelledby={`${panelId}-projects`}>
          <div className={`mx-auto grid ${MAXW} gap-6 ${PX} py-12 lg:grid-cols-[minmax(0,2fr)_minmax(0,3fr)] lg:gap-12 lg:py-14`}>
            <div>
              <p className="font-display text-sm font-extrabold uppercase tracking-wide text-site-orange">{tt('projects.eyebrow')}</p>
              <h2 id={`${panelId}-projects`} className="mt-1 font-display text-3xl font-extrabold leading-tight">{tt('projects.title', { n: projectsTotal })}</h2>
              <p className="mt-3 text-site-sky-text">{tt('projects.lead')}</p>
            </div>
            <ul className="flex flex-wrap content-start gap-2">
              {shownProjects.map((name, index) => <li key={`${index}-${name}`} lang={lang} className="rounded-full border border-white/25 bg-white/10 px-4 py-2 font-display text-sm font-bold">{name}</li>)}
              {projectsTotal > shownProjects.length ? <li className="rounded-full border border-site-orange px-4 py-2 font-display text-sm font-bold text-site-orange">{tt('projects.more', { n: projectsTotal - shownProjects.length })}</li> : null}
            </ul>
          </div>
        </section>
      ) : null}

      {/* 4. Kỹ năng */}
      {data.skills.length ? (
        <section className="bg-white" aria-labelledby={`${panelId}-skills`}>
          <div className={`mx-auto ${MAXW} ${PX} py-12 lg:py-16`}>
            <h2 id={`${panelId}-skills`} className="font-display text-3xl font-extrabold">{tt('skills.title')}</h2>
            <ol className="mt-6 grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
              {data.skills.map((skill, index) => (
                <li key={`${index}-${skill.title}`} className="rounded-2xl bg-site-orange-soft p-5">
                  <p className={`font-display text-2xl font-extrabold ${ACCENT}`} aria-hidden="true">{String(index + 1).padStart(2, '0')}</p>
                  <h3 lang={lang} className="mt-1 font-display text-base font-extrabold leading-snug">{skill.title}</h3>
                  {skill.body ? <p lang={lang} className="mt-1 text-sm leading-relaxed text-site-text-2">{skill.body}</p> : null}
                </li>
              ))}
            </ol>
          </div>
        </section>
      ) : null}

      {/* 5. Chứng chỉ */}
      {data.hasCertificate && data.certificate.length ? (
        <section className={`bg-white ${PX} pb-12 lg:pb-16`} aria-labelledby={`${panelId}-cert`}>
          <div className={`mx-auto ${MAXW} rounded-3xl border border-site-line p-5 sm:p-8`}>
            <div className="flex flex-col gap-3 lg:flex-row lg:items-end lg:justify-between">
              <div>
                <p className={`font-display text-sm font-extrabold uppercase tracking-wide ${ACCENT}`}>{tt('certificate.eyebrow')}</p>
                <h2 id={`${panelId}-cert`} className="mt-1 font-display text-3xl font-extrabold">{tt('certificate.title', { n: data.certificate.length })}</h2>
              </div>
              <p className="max-w-md text-[15px] text-site-text-2">{tt('certificate.note')}</p>
            </div>
            <ol className="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              {data.certificate.map((step, index) => (
                <li key={`${index}-${step.title}`} className={`rounded-2xl border p-5 ${index === data.certificate.length - 1 ? 'border-[#f1dcc0] bg-site-orange-soft' : 'border-site-line bg-white'}`}>
                  <span className={`grid size-10 place-items-center rounded-xl font-display text-lg font-extrabold ${index === data.certificate.length - 1 ? 'bg-site-orange text-site-night' : 'bg-site-night text-white'}`} aria-hidden="true">{index + 1}</span>
                  <h3 lang={lang} className="mt-3 font-display text-lg font-extrabold leading-snug">{step.title}</h3>
                  <p lang={lang} className="mt-1 text-[15px] leading-relaxed text-site-text-2">{step.body}</p>
                </li>
              ))}
            </ol>
          </div>
        </section>
      ) : null}

      {/* 6. Ba mẹ đồng hành */}
      {data.parentTools.length ? (
        <section className="bg-site-cyan-soft" aria-labelledby={`${panelId}-parents`}>
          <div className={`mx-auto ${MAXW} ${PX} py-12 lg:py-16`}>
            <h2 id={`${panelId}-parents`} className="font-display text-3xl font-extrabold">{tt('parents.title')}</h2>
            <ul className="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              {data.parentTools.map((tool, index) => (
                <li key={`${index}-${tool.title}`} lang={lang} className="rounded-2xl bg-white p-5">
                  <h3 className="font-display text-lg font-extrabold leading-snug">{tool.title}</h3>
                  <p className="mt-1 text-[15px] leading-relaxed text-site-text-2">{tool.body}</p>
                </li>
              ))}
            </ul>
          </div>
        </section>
      ) : null}

      {/* 7. CTA */}
      {mode === 'public' && !cta ? null : (
        <section className={`bg-white ${PX} py-10 lg:py-14`} aria-labelledby={`${panelId}-cta`}>
          <div className={`mx-auto flex ${MAXW} flex-col gap-6 rounded-[32px] bg-site-night p-6 text-white sm:p-10 lg:flex-row lg:items-center lg:justify-between`}>
            <div className="max-w-xl">
              <h2 id={`${panelId}-cta`} className="font-display text-3xl font-extrabold leading-tight">{tt('cta.title')}</h2>
              <p className="mt-2 text-site-sky-text">{tt('cta.lead')}</p>
              {ctaNote ? <p className="mt-2 font-bold">{ctaNote}</p> : null}
            </div>
            <div className="flex flex-col gap-4 sm:flex-row sm:items-center">
              {mode === 'public' ? (
                <div>
                  {price ? (
                    <>
                      {!price.usdCents && price.listPriceVnd && price.listPriceVnd > price.priceVnd ? <s className="block text-sm text-site-sky-text">{money(price.listPriceVnd, locale)}</s> : null}
                      <p className="font-display text-4xl font-extrabold text-site-orange">{price.several ? tt('cta.from', { price: priceText(price, locale) }) : priceText(price, locale)}</p>
                      <p className="text-sm text-site-sky-text">{tt('cta.duration', { n: price.durationMonths })}</p>
                    </>
                  ) : (
                    <p className="font-display text-lg font-extrabold">{tt('cta.contact')}</p>
                  )}
                </div>
              ) : null}
              {mode === 'public' && cta ? <ActionButton action={cta.action} className={`${BTN_ORANGE} ${FOCUS_LIGHT}`} /> : null}
              {mode === 'learner' && learner?.bottomAction ? <ActionButton action={learner.bottomAction} className={`${BTN_ORANGE} ${FOCUS_LIGHT}`} /> : null}
            </div>
          </div>
        </section>
      )}
    </div>
  );
}
