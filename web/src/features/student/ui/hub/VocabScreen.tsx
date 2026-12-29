'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh và URL ký của thẻ, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { useEffect, useState, type FormEvent } from 'react';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { sfx } from '../fx/sfx';
import { useStudentMe } from '../useStudentMe';
import { CheckIcon, SearchIcon, Volume2Icon } from './icons';
import { BTN_ORANGE, CARD, FOCUS, H2 } from './styles';
import { OWN_COURSE_ID, useAddOwnWord, useDeleteOwnWord, useVocab, useVocabReview, VOCAB_FILTERS, VOCAB_PAGE_SIZE, type VocabCourse, type VocabFilter, type VocabItem } from './vocab';

/**
 * Sổ tay từ vựng (Figma V2-05): từ em gặp ở các thẻ từ, theo khoá. Tab Tất cả, Hay sai, Đã thuộc; tìm theo từ hoặc nghĩa; phần Ôn nhanh
 * lật từng từ rồi tự đánh giá (nhớ hoặc ôn lại). Máy tính: bộ lọc khoá bên trái, danh sách giữa, Ôn nhanh bên phải. Điện thoại: một
 * cột (Ôn nhanh trên danh sách). Mở thẳng tab Hay sai bằng `?filter=WRONG` (nhiệm vụ "ôn từ hay sai").
 */
export function VocabScreen() {
  const t = useTranslations('student.vocab');
  const me = useStudentMe();
  const params = useSearchParams();
  const initial = params.get('filter');
  const [courseId, setCourseId] = useState<string | null>(null);
  const [filter, setFilter] = useState<VocabFilter>(() => VOCAB_FILTERS.find((value) => value === initial) ?? 'ALL');
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(0);
  // Mỗi phím gõ không phải một lượt hỏi api: chờ em ngừng gõ 300ms rồi mới tìm (ô nhập vẫn theo từng phím).
  const searched = useDebounced(query.trim(), 300);
  const book = useVocab({ courseId, filter, q: searched, page });

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <div className={`mx-auto max-w-md p-6 text-center ${CARD}`}>
        <p className="text-base text-site-text-2">{t('signedOut')}</p>
        <Link href="/" className={`${BTN_ORANGE} mt-4`}>
          {t('signIn')}
        </Link>
      </div>
    );
  }

  const courses = book.data?.courses ?? [];
  const entries = book.data?.entries;
  const items = entries?.items ?? [];
  const total = entries?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / VOCAB_PAGE_SIZE));
  const learned = courses.reduce((sum, course) => sum + (course.total ?? 0), 0);
  const mastered = courses.reduce((sum, course) => sum + (course.mastered ?? 0), 0);

  const pick = (next: () => void) => {
    next();
    setPage(0);
  };

  return (
    <div className="mx-auto flex w-full max-w-[1280px] flex-col gap-5">
      <h1 className={H2}>{t('title')}</h1>
      {book.isError ? <LoadError error={book.error} onRetry={() => book.refetch()} /> : null}
      {book.isPending ? (
        <VocabSkeleton />
      ) : !book.data ? null /* lỗi lần tải đầu: chỉ có thông báo lỗi ở trên, không báo "sổ trống" (em tưởng mất hết từ) */ : learned === 0 && !searched ? (
        <Empty />
      ) : (
        <div className="grid grid-cols-1 gap-5 lg:grid-cols-[240px_minmax(0,1fr)_360px] lg:items-start">
          <aside className="grid min-w-0 gap-3 lg:sticky lg:top-24" aria-label={t('byCourse')}>
            <CourseFilter courses={courses} selected={courseId} onPick={(id) => pick(() => setCourseId(id))} />
            <div className={`p-4 ${CARD}`}>
              <p className="font-display text-sm font-semibold text-site-text-2">{t('masteredTitle')}</p>
              <p className="num mt-1 font-display text-2xl font-bold text-site-ink">
                {mastered}
                <span className="text-base font-semibold text-site-muted"> / {learned}</span>
              </p>
              <div className="mt-2">
                <ProgressBar done={mastered} total={learned} label={t('masteredTitle')} trackClass="h-3 bg-site-lift" fillClass="bg-site-green" />
              </div>
            </div>
          </aside>
          <section className="min-w-0 max-lg:order-last" aria-label={t('words')}>
            <div className="mb-4">
              <AddWordForm />
            </div>
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div role="group" aria-label={t('filters')} className="flex flex-wrap gap-2">
                {VOCAB_FILTERS.map((value) => (
                  <button
                    key={value}
                    type="button"
                    aria-pressed={value === filter}
                    onClick={() => pick(() => setFilter(value))}
                    className={`h-11 touch-manipulation rounded-xl border-b-[3px] px-4 font-display text-[15px] font-bold transition-colors duration-150 ${FOCUS} ${
                      value === filter ? 'border-site-cyan bg-site-cyan-soft text-site-ink' : 'border-transparent bg-white text-site-text-2 hover:bg-site-paper'
                    }`}
                  >
                    {t(`filter.${value}`)}
                  </button>
                ))}
              </div>
              <label className="relative block w-full sm:w-60">
                <span className="sr-only">{t('search')}</span>
                <SearchIcon size={18} className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-site-muted" />
                <input
                  type="search"
                  value={query}
                  maxLength={60}
                  onChange={(event) => pick(() => setQuery(event.target.value))}
                  placeholder={t('searchPlaceholder')}
                  className="h-11 w-full rounded-xl border-2 border-site-lift bg-white pr-3 pl-10 text-base text-site-ink placeholder:text-site-muted focus:border-site-cyan focus:outline-none"
                />
              </label>
            </div>
            {items.length === 0 ? (
              <p className={`mt-4 p-6 text-center text-site-text-2 ${CARD}`}>{searched ? t('noMatch') : t(`none.${filter}`)}</p>
            ) : (
              <ul className="mt-4 grid grid-cols-1 gap-2.5">
                {items.map((item) => (
                  <WordRow key={`${item.courseId}:${item.termKey}`} item={item} />
                ))}
              </ul>
            )}
            {/* Đang ở trang sau mà danh sách co lại (ôn xong các từ cuối trang): vẫn còn nút về trang trước. */}
            {pages > 1 || page > 0 ? <Pager page={page} pages={pages} onPage={setPage} /> : null}
          </section>
          <QuickReview items={items} />
        </div>
      )}
    </div>
  );
}

function CourseFilter({ courses, selected, onPick }: { courses: VocabCourse[]; selected: string | null; onPick: (id: string | null) => void }) {
  const t = useTranslations('student.vocab');
  const row = (active: boolean) =>
    `flex w-full min-w-0 touch-manipulation items-center gap-3 rounded-2xl border-2 p-2.5 text-left transition-colors duration-150 ${FOCUS} ${
      active ? 'border-site-cyan bg-site-cyan-soft' : 'border-site-lift bg-white hover:bg-site-paper'
    }`;
  return (
    <ul className="grid min-w-0 gap-2 max-lg:grid-flow-col max-lg:auto-cols-[minmax(220px,1fr)] max-lg:overflow-x-auto max-lg:pb-1">
      <li className="min-w-0">
        <button type="button" aria-pressed={selected === null} onClick={() => onPick(null)} className={row(selected === null)}>
          <span className="font-display text-[15px] font-bold text-site-ink">{t('allCourses')}</span>
        </button>
      </li>
      {courses.map((course) => {
        const world = worldOfCourse(course.courseId ?? '', course.world);
        return (
          <li key={course.courseId} className="min-w-0">
            <button type="button" aria-pressed={selected === course.courseId} onClick={() => onPick(course.courseId ?? null)} className={row(selected === course.courseId)}>
              <img src={planetImage(world)} alt="" width={40} height={40} className="size-10 shrink-0" />
              <span className="min-w-0">
                <span className="block truncate font-display text-[15px] font-bold text-site-ink">{course.courseId === OWN_COURSE_ID ? t('ownCourse') : (course.title ?? t('removedCourse'))}</span>
                <span className="block text-[13px] text-site-muted">{t('courseCounts', { total: course.total ?? 0, wrong: course.wrong ?? 0 })}</span>
              </span>
            </button>
          </li>
        );
      })}
    </ul>
  );
}

/** Phát âm khi em bấm (iOS không cho tự phát). Lỗi phát (URL ký hết hạn) bỏ qua: danh sách tải lại sẽ có URL mới. */
function SpeakButton({ url, label }: { url: string; label: string }) {
  return (
    <button
      type="button"
      aria-label={label}
      onClick={() => void new Audio(url).play().catch(() => undefined)}
      className={`grid size-11 shrink-0 touch-manipulation place-items-center rounded-full bg-site-cyan-soft text-site-cyan-ink hover:bg-site-lift ${FOCUS}`}
    >
      <Volume2Icon size={20} />
    </button>
  );
}

function WordRow({ item }: { item: VocabItem }) {
  const t = useTranslations('student.vocab');
  const remove = useDeleteOwnWord();
  const own = item.courseId === OWN_COURSE_ID && !!item.termKey;
  return (
    <li className="flex flex-wrap items-center gap-3 rounded-2xl border-2 border-site-lift bg-white p-3">
      {item.audioUrl ? <SpeakButton url={item.audioUrl} label={t('listen', { term: item.term ?? '' })} /> : null}
      <div className="min-w-0 flex-1">
        <p className="flex flex-wrap items-baseline gap-x-2 font-display text-lg font-bold text-site-ink">
          {item.term}
          {item.phonetic ? <span className="font-body text-sm font-medium text-site-muted">{item.phonetic}</span> : null}
        </p>
        <p className="text-[15px] text-site-text-2">{item.meaning}</p>
        {item.example ? <p className="mt-0.5 text-[13px] text-site-muted italic">{item.example}</p> : null}
      </div>
      <div className="flex shrink-0 flex-col items-end gap-1 text-right">
        {item.mastered ? (
          <span className="flex items-center gap-1 rounded-full bg-pill-positive-bg px-2.5 py-0.5 font-display text-xs font-bold text-pill-positive-ink">
            <CheckIcon size={12} />
            {t('mastered')}
          </span>
        ) : (item.wrongCount ?? 0) > 0 ? (
          <span className="num rounded-full bg-site-orange-soft px-2.5 py-0.5 font-display text-xs font-bold text-site-orange-ink">{t('wrongCount', { count: item.wrongCount ?? 0 })}</span>
        ) : null}
        {own ? (
          <button
            type="button"
            disabled={remove.isPending}
            aria-label={t('own.delete', { term: item.term ?? '' })}
            onClick={() => remove.mutate(item.termKey ?? '')}
            className={`grid size-11 touch-manipulation place-items-center rounded-full text-site-muted hover:bg-site-paper hover:text-site-ink disabled:opacity-50 ${FOCUS}`}
          >
            <span aria-hidden="true" className="text-xl leading-none">×</span>
          </button>
        ) : null}
      </div>
      {remove.isError ? (
        <div className="w-full">
          <ErrorNotice error={remove.error} />
        </div>
      ) : null}
    </li>
  );
}

function Pager({ page, pages, onPage }: { page: number; pages: number; onPage: (page: number) => void }) {
  const t = useTranslations('student.vocab');
  const format = useFormatter();
  const button = `h-11 touch-manipulation rounded-xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-navy hover:bg-site-paper disabled:opacity-50 ${FOCUS}`;
  return (
    <nav aria-label={t('pages')} className="mt-4 flex items-center justify-between gap-3">
      <button type="button" disabled={page === 0} onClick={() => onPage(page - 1)} className={button}>
        {t('previous')}
      </button>
      <span className="num font-display text-sm font-bold text-site-text-2">{t('pageOf', { page: format.number(page + 1), pages: format.number(pages) })}</span>
      <button type="button" disabled={page >= pages - 1} onClick={() => onPage(page + 1)} className={button}>
        {t('next')}
      </button>
    </nav>
  );
}

/**
 * Ôn nhanh (V2-05 cột phải): chụp ảnh các từ CHƯA thuộc của trang đang xem lúc em bấm Bắt đầu, rồi lật từng từ và tự đánh giá. Phải
 * chụp: mỗi lần đánh giá api đổi sổ và danh sách (từ vừa thuộc rời tab Hay sai), nên hàng đợi sống theo danh sách sẽ nhảy dưới tay em.
 */
function QuickReview({ items }: { items: VocabItem[] }) {
  const t = useTranslations('student.vocab');
  const errorText = useErrorMessage();
  const review = useVocabReview();
  const [queue, setQueue] = useState<VocabItem[] | null>(null);
  const [index, setIndex] = useState(0);
  const [flipped, setFlipped] = useState(false);
  const [remembered, setRemembered] = useState(0);
  // Thẻ thiếu mã khoá hay mã từ không đánh giá được (nút sẽ không làm gì): bỏ khỏi hàng đợi.
  const candidates = items.filter((item) => !item.mastered && item.courseId && item.termKey);

  if (!queue) {
    return (
      <aside className={`p-5 text-center lg:sticky lg:top-24 ${CARD}`} aria-label={t('quick')}>
        <h2 className="font-display text-lg font-bold text-site-ink">{t('quick')}</h2>
        <p className="mt-1 text-[15px] text-site-text-2">{candidates.length > 0 ? t('quickHint', { count: candidates.length }) : t('quickNone')}</p>
        <button
          type="button"
          disabled={candidates.length === 0}
          onClick={() => {
            setQueue(candidates);
            setIndex(0);
            setFlipped(false);
            setRemembered(0);
          }}
          className={`${BTN_ORANGE} mt-4 w-full disabled:opacity-50`}
        >
          {t('quickStart')}
        </button>
      </aside>
    );
  }

  const card = queue[index];
  const finish = () => setQueue(null);
  if (!card) {
    return (
      <aside className={`p-5 text-center lg:sticky lg:top-24 ${CARD}`} aria-label={t('quick')}>
        <h2 className="font-display text-lg font-bold text-site-ink">{t('quickDone')}</h2>
        <p role="status" className="mt-1 text-[15px] text-site-text-2">
          {t('quickResult', { remembered, total: queue.length })}
        </p>
        <button type="button" onClick={finish} className={`${BTN_ORANGE} mt-4 w-full`}>
          {t('quickClose')}
        </button>
      </aside>
    );
  }

  const rate = (result: 'REMEMBERED' | 'AGAIN') => {
    if (!card.courseId || !card.termKey) return;
    review.mutate(
      { courseId: card.courseId, termKey: card.termKey, result },
      {
        onSuccess: () => {
          // Nhớ: tiếng đúng. Ôn lại: tiếng nhẹ của "đúng một phần", không phải tiếng sai (không có lỗi ở đây, chỉ là cần ôn thêm).
          if (result === 'REMEMBERED') sfx.correct();
          else sfx.partial();
          if (result === 'REMEMBERED') setRemembered((count) => count + 1);
          setIndex((value) => value + 1);
          setFlipped(false);
        },
      },
    );
  };

  return (
    <aside className={`p-5 lg:sticky lg:top-24 ${CARD}`} aria-label={t('quick')}>
      <div className="flex items-center justify-between">
        <h2 className="font-display text-lg font-bold text-site-ink">{t('quick')}</h2>
        <span className="num font-display text-sm font-bold text-site-text-2">{t('quickPosition', { n: index + 1, total: queue.length })}</span>
      </div>
      <button
        type="button"
        onClick={() => setFlipped((value) => !value)}
        aria-label={flipped ? t('showFront') : t('showBack')}
        className={`mt-3 flex min-h-56 w-full touch-manipulation flex-col items-center justify-center gap-2 rounded-[calc(22px*var(--tenant-radius-scale,1))] border-2 border-b-[6px] p-5 text-center transition-colors duration-150 active:translate-y-0.5 motion-reduce:transition-none ${FOCUS} ${
          flipped ? 'border-site-navy bg-site-navy text-white' : 'border-site-cyan bg-site-cyan-soft text-site-ink'
        }`}
      >
        {!flipped && card.imageUrl ? <img src={card.imageUrl} alt="" width={160} height={110} className="max-h-28 w-auto rounded-xl" /> : null}
        <span aria-live="polite" className="font-display text-3xl leading-tight font-bold">
          {flipped ? card.meaning : card.term}
        </span>
        {!flipped && card.phonetic ? <span className="text-base text-site-muted">{card.phonetic}</span> : null}
        <span className={`text-sm ${flipped ? 'text-site-sky-text' : 'text-site-muted'}`}>{flipped ? t('showFront') : t('showBack')}</span>
      </button>
      {card.audioUrl ? (
        <div className="mt-3 flex justify-center">
          <SpeakButton url={card.audioUrl} label={t('listen', { term: card.term ?? '' })} />
        </div>
      ) : null}
      {flipped ? (
        <div className="mt-4 grid grid-cols-2 gap-2">
          <button type="button" disabled={review.isPending} onClick={() => rate('AGAIN')} className={`h-12 touch-manipulation rounded-xl border-2 border-site-lift bg-white font-display font-bold text-site-ink hover:bg-site-paper disabled:opacity-60 ${FOCUS}`}>
            {t('again')}
          </button>
          <button type="button" disabled={review.isPending} onClick={() => rate('REMEMBERED')} className={`h-12 touch-manipulation rounded-xl bg-site-green font-display font-bold text-white disabled:opacity-60 ${FOCUS}`}>
            {t('remembered')}
          </button>
        </div>
      ) : null}
      {review.isError ? (
        <p role="alert" className="mt-3 text-sm text-site-red-ink">
          {errorText(review.error)}
        </p>
      ) : null}
      <button type="button" onClick={finish} className={`mt-3 h-11 w-full touch-manipulation rounded-lg font-display text-sm font-bold text-site-muted hover:text-site-ink ${FOCUS}`}>
        {t('quickStop')}
      </button>
    </aside>
  );
}

/** Em tự thêm một từ vào sổ (từ tự thêm dùng để ôn, không tính vào nhiệm vụ). Chữ qua bộ lọc của api; lỗi hiện ngay dưới form. */
function AddWordForm() {
  const t = useTranslations('student.vocab');
  const add = useAddOwnWord();
  const [term, setTerm] = useState('');
  const [meaning, setMeaning] = useState('');
  const [example, setExample] = useState('');
  const submit = (event: FormEvent) => {
    event.preventDefault();
    add.mutate(
      { term, meaning, example },
      {
        onSuccess: () => {
          setTerm('');
          setMeaning('');
          setExample('');
        },
      },
    );
  };
  const input = 'h-11 w-full rounded-xl border-2 border-site-lift bg-white px-3 text-base text-site-ink placeholder:text-site-muted focus:border-site-cyan focus:outline-none';
  return (
    <form onSubmit={submit} className={`grid gap-3 p-4 ${CARD}`} aria-label={t('own.title')}>
      <div>
        <h2 className="font-display text-base font-bold text-site-ink">{t('own.title')}</h2>
        <p className="text-[13px] text-site-muted">{t('own.hint')}</p>
      </div>
      <div className="grid gap-2.5 sm:grid-cols-2">
        <label className="grid gap-1 text-sm font-semibold text-site-text-2">
          {t('own.term')}
          <input value={term} onChange={(event) => setTerm(event.target.value)} maxLength={60} required className={input} />
        </label>
        <label className="grid gap-1 text-sm font-semibold text-site-text-2">
          {t('own.meaning')}
          <input value={meaning} onChange={(event) => setMeaning(event.target.value)} maxLength={200} required className={input} />
        </label>
      </div>
      <label className="grid gap-1 text-sm font-semibold text-site-text-2">
        {t('own.example')}
        <input value={example} onChange={(event) => setExample(event.target.value)} maxLength={200} className={input} />
      </label>
      <div className="flex flex-wrap items-center gap-3">
        <button type="submit" disabled={add.isPending || !term.trim() || !meaning.trim()} aria-busy={add.isPending} className={`${BTN_ORANGE} !h-12 disabled:opacity-50`}>
          {t('own.add')}
        </button>
      </div>
      {add.isError ? <ErrorNotice error={add.error} /> : null}
    </form>
  );
}

function Empty() {
  const t = useTranslations('student.vocab');
  return (
    <div className={`mx-auto flex max-w-xl flex-col items-center gap-3 p-8 text-center ${CARD}`}>
      <img src="/site/mascot-empty.webp" alt="" width={160} height={160} className="size-40" />
      <h2 className="font-display text-2xl font-bold text-site-ink">{t('empty.title')}</h2>
      <p className="text-site-text-2">{t('empty.text')}</p>
      <Link href="/map" className={BTN_ORANGE}>
        {t('empty.action')}
      </Link>
      {/* Sổ trống thì form thêm từ vẫn phải có: khoá lập trình không có thẻ từ nên đây là cách duy nhất để sổ có từ. */}
      <div className="mt-2 w-full text-left">
        <AddWordForm />
      </div>
    </div>
  );
}

function VocabSkeleton() {
  return (
    <div aria-hidden="true" className="grid grid-cols-1 gap-5 lg:grid-cols-[240px_1fr_360px]">
      <div className="h-40 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />
      <div className="grid grid-cols-1 gap-2.5">
        <div className="h-20 animate-pulse rounded-2xl bg-site-lift motion-reduce:animate-none" />
        <div className="h-20 animate-pulse rounded-2xl bg-site-lift motion-reduce:animate-none" />
        <div className="h-20 animate-pulse rounded-2xl bg-site-lift motion-reduce:animate-none" />
      </div>
      <div className="h-72 animate-pulse rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />
    </div>
  );
}

/** Giá trị đã "lắng" sau `delay` ms không đổi (ô tìm kiếm). */
function useDebounced<T>(value: T, delay: number): T {
  const [settled, setSettled] = useState(value);
  useEffect(() => {
    const timer = window.setTimeout(() => setSettled(value), delay);
    return () => window.clearTimeout(timer);
  }, [value, delay]);
  return settled;
}
