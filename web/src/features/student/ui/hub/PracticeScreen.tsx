'use client';

import { useTranslations } from 'next-intl';
import { useSyncExternalStore } from 'react';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { LoadError } from '@/shared/ui/LoadError';
import { useStudentMe } from '../useStudentMe';
import { ChevronLeftIcon, ChevronRightIcon } from './icons';
import { PRACTICE_TYPES, usePractice, type PracticeItem, type PracticeType } from './practice';
import { PracticeCard } from './PracticeCard';
import { chosenSystem, COURSE, systemsOf, type SystemKey } from './practiceSystems';
import { BTN_ORANGE, CARD, FOCUS, H2 } from './styles';

const PAGE_SIZE = 6;
const never = () => () => {};

/**
 * Trang chọn đề của Luyện nói và Luyện viết (mockup 80, khung 00 và 01): chọn hệ thi, mỗi đề một thẻ có trạng thái, điểm cao nhất và đúng một nút cho trạng thái đó. Hệ đang chọn và trang nằm trên
 * địa chỉ (`?system=`, `?page=`) để quay lại đúng chỗ. Luyện nói cần Moov AI chấm phát âm, nhưng bài vẫn mở được khi AI tắt.
 */
export function PracticeScreen({ type }: { type: PracticeType }) {
  const t = useTranslations('student.practice');
  const tType = useTranslations(`student.practice.${type}`);
  const tHub = useTranslations('student.practiceHub');
  const me = useStudentMe();
  const practice = usePractice(type);
  const params = useSearchParams();
  const pathname = usePathname();
  const router = useRouter();
  // Vùng này hydrate muộn hơn khung app: lúc đó `me` có thể đã đọc xong, vẽ ngay thì lệch HTML của server.
  const hydrated = useSyncExternalStore(never, () => true, () => false);

  if (!hydrated || me.isPending) return null;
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

  const all = practice.data?.items ?? [];
  const systems = systemsOf(practice.data);
  const system = chosenSystem(systems, all, params.get('system'));
  const courses = new Map(all.filter((item) => !item.system).map((item) => [item.courseId, item.courseTitle]));
  const course = system === COURSE && courses.has(params.get('course') ?? '') ? params.get('course') : null;
  const numbers = new Map(all.filter((item) => (item.system ?? COURSE) === system).map((item, index) => [item.lessonId, index + 1]));
  const items = all.filter((item) => (item.system ?? COURSE) === system && (!course || item.courseId === course))
    .sort((a, b) => Number(b.learned ?? false)
      - Number(a.learned ?? false));
  const pages = Math.max(1, Math.ceil(items.length / PAGE_SIZE));
  const page = Math.min(pages, Math.max(1, Number(params.get('page')) || 1));
  const resume = items.find((item) => item.state === 'DOING');
  const show = (next: SystemKey, nextPage = 1) => router.replace(`${pathname}?system=${next}${course && next === COURSE ? `&course=${course}` : ''}${nextPage > 1 ? `&page=${nextPage}` : ''}`, { scroll: false });
  const name = (key: SystemKey) => (key === COURSE ? tHub('systems.course') : (systems.find((entry) => entry.key === key)?.name ?? key));

  return (
    <div className="mx-auto flex w-full max-w-[1100px] flex-col gap-4">
      <h1 className={H2}>{tType('title')}</h1>
      <nav aria-label={tHub('tabs.label')} className="grid grid-cols-2 sm:grid-cols-4 gap-1.5 self-center rounded-2xl bg-site-lift p-1.5 sm:min-w-80">
        {PRACTICE_TYPES.map((value) => (
          <Link
            key={value}
            href={`/practice/${value.toLowerCase()}${params.get('system') ? `?system=${params.get('system')}` : ''}`}
            aria-current={value === type ? 'page' : undefined}
            className={`flex h-11 items-center justify-center rounded-xl px-6 font-display font-bold ${FOCUS} ${value === type ? 'bg-site-navy text-white' : 'text-site-ink'}`}
          >
            {tHub(`tabs.${value}`)}
          </Link>
        ))}
      </nav>
      {system === COURSE && courses.size > 1 && (
        <select className="min-h-12 rounded-xl bg-white px-4 font-bold" aria-label={tHub('systems.course')} value={course ?? ''}
          onChange={(event) => router.replace(`${pathname}?system=${COURSE}&course=${event.target.value}`, { scroll: false })}>
          <option value="">{t('allCourses')}</option>
          {[...courses].map(([id, title]) => <option key={id} value={id}>{title}</option>)}
        </select>
      )}
      {practice.isError ? <LoadError error={practice.error} onRetry={() => practice.refetch()} /> : null}
      {practice.isPending ? (
        <div className={`h-40 animate-pulse motion-reduce:animate-none ${CARD}`} aria-hidden="true" />
      ) : all.length > 0 && system ? (
        <>
          {systems.length > 1 ? (
            <div role="group" aria-label={tHub('systems.label')} className="flex flex-wrap gap-2.5">
              {systems.map((entry) => (
                <button
                  key={entry.key}
                  type="button"
                  aria-pressed={entry.key === system}
                  onClick={() => show(entry.key)}
                  className={`flex min-h-12 touch-manipulation items-center gap-2 rounded-2xl border-2 px-4 font-display font-bold ${FOCUS} ${entry.key === system ? 'border-site-navy bg-site-navy text-white' : 'border-site-lift bg-white text-site-ink'}`}
                >
                  {name(entry.key)}
                  {entry.level ? <span className="text-xs font-semibold opacity-80">{entry.level}</span> : null}
                  <span className="num text-xs font-semibold opacity-80">{tHub('systems.count', { n: entry.count })}</span>
                </button>
              ))}
            </div>
          ) : (
            <p className="font-display font-bold text-site-ink">
              {name(system)} <span className="num text-sm font-semibold text-site-muted">{tHub('systems.count', { n: items.length })}</span>
            </p>
          )}
          <Summary type={type} label={system === COURSE ? name(system) : `${name(system)} ${tHub(`skill.${type}`)}`} items={items} />
          <ul className="grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-3 lg:gap-4" aria-label={tType('title')}>
            {items.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE).map((item) => (
              <PracticeCard key={item.lessonId} item={item} type={type} number={numbers.get(item.lessonId) ?? 0} primary={item === resume} />
            ))}
          </ul>
          {pages > 1 ? (
            <nav aria-label={tHub('pages.label')} className="flex items-center justify-center gap-3">
              <button type="button" aria-label={tHub('pages.previous')} disabled={page === 1} onClick={() => show(system, page - 1)} className={`grid size-12 place-items-center rounded-2xl border-2 border-site-lift bg-white text-site-ink disabled:opacity-40 ${FOCUS}`}>
                <ChevronLeftIcon />
              </button>
              <p className="num font-display font-bold text-site-ink">{tHub('pages.of', { page, pages })}</p>
              <button type="button" aria-label={tHub('pages.next')} disabled={page === pages} onClick={() => show(system, page + 1)} className={`grid size-12 place-items-center rounded-2xl border-2 border-site-lift bg-white text-site-ink disabled:opacity-40 ${FOCUS}`}>
                <ChevronRightIcon />
              </button>
            </nav>
          ) : null}
        </>
      ) : practice.isSuccess ? (
        <div className={`p-6 text-center ${CARD}`}>
          <p className="font-display text-lg font-bold text-site-ink">{tType('emptyTitle')}</p>
          <p className="mt-1 text-[15px] text-site-text-2">{tType('emptyText')}</p>
        </div>
      ) : null}
    </div>
  );
}

/** Một câu tóm tắt hệ đang xem: đã chấm, đã làm, đang chờ chấm, đang làm dở; chưa làm đề nào thì nói số đề chưa làm. */
function Summary({ type, label, items }: { type: PracticeType; label: string; items: PracticeItem[] }) {
  const t = useTranslations('student.practiceHub.summary');
  const graded = (item: PracticeItem) => type === 'WRITING' && item.lessonKind === 'EXAM';
  const counts = [
    ['graded', items.filter((item) => item.state === 'DONE' && graded(item)).length],
    ['done', items.filter((item) => item.state === 'DONE' && !graded(item)).length],
    ['waiting', items.filter((item) => item.state === 'WAITING').length],
    ['doing', items.filter((item) => item.state === 'DOING').length],
  ] as const;
  const parts = counts.filter(([, n]) => n > 0).map(([key, n]) => t(key, { n }));
  return <p className="num text-[15px] text-site-text-2">{`${label}: ${parts.length > 0 ? parts.join(', ') : t('new', { n: items.length })}.`}</p>;
}
