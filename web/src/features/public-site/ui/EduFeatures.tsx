import { getTranslations } from 'next-intl/server';
import type { CSSProperties, ReactNode } from 'react';
import { CheckIcon, ChevronIcon } from './icons';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * Mảnh giao diện sản phẩm cho /educators/features: điện thoại mang thương hiệu trung tâm, cửa sổ Studio, lô mã và thẻ QR,
 * bảng báo cáo. Dựng bằng HTML theo màn quản trị và app học sinh (dữ liệu mẫu: tên trung tâm, học sinh, số liệu đều là ví
 * dụ, không phải số thật của Moov). Tất cả là hình minh hoạ nên `aria-hidden`; nội dung đọc được nằm ở chữ bên cạnh.
 * Màu thương hiệu mẫu đi qua biến CSS `--center` (AGENTS.md, mục Giao diện: không ghép class Tailwind động).
 */

function centerVars(color: string): CSSProperties & { '--center': string } {
  return { '--center': color };
}

/** Điện thoại hiện trang chủ app học của một trung tâm (theo V3-01 của Figma v3). */
export async function BrandPhone({ color = '#0e7490', name, planet = 'planet-sky', small = false }: { color?: string; name?: string; planet?: string; small?: boolean }) {
  const t = await getTranslations('site.features');
  const center = name ?? t('phoneCenter');

  return (
    <div aria-hidden="true" data-ui style={centerVars(color)} className={`relative shrink-0 rounded-[38px] border-[7px] border-site-night bg-site-night shadow-[0_24px_60px_rgba(11,31,68,0.35)] ${small ? 'w-[200px]' : 'w-[270px]'}`}>
      <div className="overflow-hidden rounded-[30px] bg-[#f3f7fb]">
        <div className={`flex items-center gap-2 bg-(--center) text-white ${small ? 'px-3 pt-6 pb-3' : 'px-4 pt-8 pb-4'}`}>
          <span className={`grid shrink-0 place-items-center rounded-xl bg-white font-display font-extrabold text-(--center) ${small ? 'size-7 text-xs' : 'size-9 text-sm'}`}>{center.slice(0, 1)}</span>
          <span className={`truncate font-display font-extrabold ${small ? 'text-[13px]' : 'text-[15px]'}`}>{center}</span>
        </div>
        <div className={small ? 'p-2.5' : 'p-3.5'}>
          <div className="flex items-center justify-between">
            <span className={`font-display font-extrabold text-site-text ${small ? 'text-[13px]' : 'text-base'}`}>{t('phoneHello')}</span>
            <span className="flex shrink-0 items-center gap-1 rounded-full bg-[#fff1e6] px-2 py-0.5 text-[11px] font-bold whitespace-nowrap text-[#9a3c0a]">
              <img src="/site/badge-streak.webp" alt="" width={320} height={320} className="size-3.5" />
              {small ? '12' : t('phoneStreak')}
            </span>
          </div>
          <div className={`mt-2.5 rounded-2xl bg-site-night text-white ${small ? 'p-2.5' : 'p-3.5'}`}>
            <div className="flex items-center gap-2.5">
              <img src={`/site/${planet}.webp`} alt="" width={190} height={190} className={small ? 'size-10' : 'size-14'} />
              <div className="min-w-0">
                <p className={`truncate font-display font-extrabold ${small ? 'text-xs' : 'text-sm'}`}>{t('phoneCourse')}</p>
                <p className="truncate text-[11px] text-site-sky-text">{t('phoneLesson')}</p>
              </div>
            </div>
            <span className="mt-2 block h-1.5 rounded-full bg-white/20">
              <span className="block h-full w-2/5 rounded-full bg-site-cyan" />
            </span>
            <span className={`mt-2.5 flex items-center justify-center rounded-xl bg-site-orange font-display font-extrabold text-site-night ${small ? 'h-7 text-xs' : 'h-9 text-sm'}`}>{t('phoneContinue')}</span>
          </div>
          {small ? null : (
            <>
              <p className="mt-3 font-display text-xs font-bold text-site-text-2">{t('phoneMine')}</p>
              <div className="mt-1.5 grid grid-cols-2 gap-2">
                {['planet-ocean', 'planet-robot'].map((img) => (
                  <span key={img} className="grid place-items-center rounded-xl bg-white p-2">
                    <img src={`/site/${img}.webp`} alt="" width={190} height={190} className="size-12" />
                  </span>
                ))}
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}

/** Cửa sổ Studio: cây khoá học, một bài đang mở với các bài tập và nút xuất bản (theo màn Studio của khu quản trị). */
export async function StudioWindow() {
  const t = await getTranslations('site.features');
  const tw = await getTranslations('site.worlds');
  const lessons = [
    { stage: 1, name: 'Hello!', items: ['Hi there!', 'My name is…'] },
    { stage: 2, name: 'Animals', items: ['Pets at home', 'At the zoo'] },
  ];
  const exercises = [
    { type: 'flashcard', title: 'Zoo animals', points: 0 },
    { type: 'mcq', title: 'Where is the lion?', points: 10 },
    { type: 'match', title: 'Animal names', points: 10 },
    { type: 'dialogue', title: 'At the ticket office', points: 15 },
  ] as const;

  return (
    <div aria-hidden="true" data-ui className="overflow-hidden rounded-[22px] border border-site-line bg-white shadow-[0_24px_60px_rgba(11,31,68,0.14)]">
      <div className="flex items-center gap-2 border-b border-site-line bg-site-paper-2 px-4 py-2.5">
        <span className="size-2.5 rounded-full bg-[#ff6159]" />
        <span className="size-2.5 rounded-full bg-[#ffbd2e]" />
        <span className="size-2.5 rounded-full bg-[#28c941]" />
        <span className="ml-3 truncate text-xs font-semibold text-site-muted">Studio · {t('studioCourse')}</span>
      </div>
      <div className="grid md:grid-cols-[210px_1fr]">
        <div className="hidden border-r border-site-line p-3 md:block">
          {lessons.map((lesson) => (
            <div key={lesson.stage} className="mb-3">
              <p className="flex items-center gap-1.5 px-1 font-display text-[13px] font-extrabold text-site-text">
                <ChevronIcon dir="right" size={14} stroke={2.5} className="rotate-90" />
                {t('studioStage')} {lesson.stage}: {lesson.name}
              </p>
              {lesson.items.map((item, i) => {
                const active = lesson.stage === 2 && i === 1;
                return (
                  <p key={item} className={`mt-1 flex items-center gap-2 rounded-lg px-2.5 py-1.5 text-[13px] font-semibold ${active ? 'bg-site-night text-white' : 'text-site-text-2'}`}>
                    <span className="text-site-muted">⋮⋮</span>
                    {t('studioLessonWord')} {(lesson.stage - 1) * 2 + i + 1} · {item}
                  </p>
                );
              })}
            </div>
          ))}
        </div>
        <div className="p-4 md:p-5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <p className="font-display text-lg font-extrabold">{t('studioLessonWord')} 4 · At the zoo</p>
              <p className="mt-0.5 flex items-center gap-1.5 text-xs font-semibold text-[#9a3c0a]">
                <span className="size-2 rounded-full bg-site-orange" />
                {t('studioDraft')}
              </p>
            </div>
            <span className="flex h-9 items-center rounded-xl bg-site-orange px-4 font-display text-sm font-extrabold text-site-night shadow-[0_3px_0_var(--site-orange-edge)]">{t('studioPublish')}</span>
          </div>
          <ol className="mt-4 flex flex-col gap-2">
            {exercises.map((exercise, i) => (
              <li key={exercise.title} className={`flex items-center gap-3 rounded-xl border-2 px-3 py-2.5 ${i === 2 ? 'border-site-cyan bg-[#e6f8fb] md:translate-x-2' : 'border-site-line bg-white'}`}>
                <span className="text-site-muted">⋮⋮</span>
                <span className="rounded-md bg-site-paper-2 px-2 py-0.5 text-[11px] font-bold text-site-text-2">{tw(`${exercise.type}Title`)}</span>
                <span className="min-w-0 flex-1 truncate text-sm font-semibold">{exercise.title}</span>
                <span className="text-xs font-bold text-site-muted tabular-nums">{exercise.points > 0 ? `+${exercise.points}` : ''}</span>
              </li>
            ))}
          </ol>
          <p className="mt-3 flex h-10 items-center justify-center rounded-xl border-2 border-dashed border-site-line-2 text-sm font-bold text-site-text-2">+ {t('studioAdd')}</p>
        </div>
      </div>
    </div>
  );
}

/** Ô vuông giống mã QR, sinh cố định từ một chuỗi (chỉ để minh hoạ thẻ in, không quét được). */
function FakeQr({ seed, size = 84 }: { seed: string; size?: number }) {
  const n = 21;
  let hash = Array.from(seed).reduce((sum, char) => (sum * 31 + char.charCodeAt(0)) >>> 0, 17);
  const finder = (x: number, y: number) => {
    const inBox = (ox: number, oy: number) => x >= ox && x < ox + 7 && y >= oy && y < oy + 7;
    for (const [ox, oy] of [[0, 0], [n - 7, 0], [0, n - 7]]) {
      if (inBox(ox, oy)) {
        const dx = x - ox;
        const dy = y - oy;
        return dx === 0 || dy === 0 || dx === 6 || dy === 6 || (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4) ? 1 : 0;
      }
    }
    return -1;
  };
  const cells: { x: number; y: number }[] = [];
  for (let y = 0; y < n; y += 1) {
    for (let x = 0; x < n; x += 1) {
      const f = finder(x, y);
      hash = (hash * 1103515245 + 12345) >>> 0;
      if (f === 1 || (f === -1 && hash % 7 < 3)) cells.push({ x, y });
    }
  }
  return (
    <svg width={size} height={size} viewBox={`0 0 ${n} ${n}`} shapeRendering="crispEdges" className="shrink-0">
      <rect width={n} height={n} fill="#fff" />
      {cells.map((cell) => (
        <rect key={`${cell.x}-${cell.y}`} x={cell.x} y={cell.y} width={1} height={1} fill="#0b1f44" />
      ))}
    </svg>
  );
}

/** Lô mã (theo màn Lô mã của khu quản trị) và hai thẻ in có QR xếp chồng. */
export async function CodeBatch() {
  const t = await getTranslations('site.features');

  return (
    <div aria-hidden="true" data-ui className="relative pb-20">
      <div className="rounded-[22px] border border-site-line bg-white p-5 shadow-[0_24px_60px_rgba(11,31,68,0.14)]">
        <div className="flex items-start justify-between gap-3">
          <div>
            <p className="font-display text-lg font-extrabold">{t('batchTitle')}</p>
            <p className="mt-0.5 text-[13px] text-site-muted">{t('batchMeta')}</p>
          </div>
          <img src="/site/icon-coin.webp" alt="" width={200} height={200} className="size-10" />
        </div>
        <p className="mt-4 flex justify-between text-[13px] font-bold text-site-text-2">
          {t('batchUsed')}
          <span className="tabular-nums">32/50</span>
        </p>
        <span className="mt-1.5 block h-2.5 rounded-full bg-site-line">
          <span className="block h-full w-[64%] rounded-full bg-[#22a55b]" />
        </span>
        <div className="mt-4 flex flex-wrap gap-2">
          <span className="flex h-10 items-center rounded-xl bg-site-night px-4 font-display text-sm font-extrabold text-white">{t('batchPdf')}</span>
          <span className="flex h-10 items-center rounded-xl border-2 border-site-line px-4 font-display text-sm font-extrabold text-site-text-2">{t('batchExcel')}</span>
        </div>
        <ul className="mt-4 flex flex-col gap-1.5 font-display text-[13px] font-bold tabular-nums">
          {['7KQM-2XHD-9PRA-LWEF', 'B3NT-QY8C-HM4U-ZK2S', 'R9VA-5JDG-WX7E-NQ3P'].map((code, i) => (
            <li key={code} className="flex items-center justify-between rounded-lg bg-site-paper-2 px-3 py-2">
              {code}
              <span className={`rounded-full px-2 py-0.5 text-[11px] ${i === 0 ? 'bg-[#e8f8ee] text-[#0f5132]' : 'bg-white text-site-muted'}`}>{i === 0 ? '✓' : '—'}</span>
            </li>
          ))}
        </ul>
      </div>
      <div className="absolute right-4 bottom-0 flex w-[260px] -rotate-3 items-center gap-3 rounded-2xl border border-site-line bg-white p-3 shadow-[0_16px_40px_rgba(11,31,68,0.18)]">
        <FakeQr seed="moov-card" size={76} />
        <div className="min-w-0">
          <p className="truncate font-display text-[13px] font-extrabold">{t('phoneCenter')}</p>
          <p className="mt-0.5 font-display text-xs font-bold text-site-text-2 tabular-nums">B3NT-QY8C-HM4U-ZK2S</p>
          <p className="mt-1 text-[11px] leading-tight text-site-muted">{t('cardScan')}</p>
        </div>
      </div>
    </div>
  );
}

/** Bảng báo cáo học sinh (theo báo cáo giáo viên B6): biệt danh, liên hệ dạng che, tiến độ, chuỗi ngày. */
export async function ReportTable() {
  const t = await getTranslations('site.features');
  const rows = [
    { nick: 'Sao Mai', contact: '+84•••••678', course: 'Starters', done: 82, streak: 12, last: t('lastToday') },
    { nick: 'Cá Heo', contact: 'b•••@gmail.com', course: 'Starters', done: 64, streak: 5, last: t('lastToday') },
    { nick: 'Robo Kid', contact: '+84•••••215', course: 'Movers', done: 41, streak: 2, last: t('lastYesterday') },
    { nick: 'Mây Xanh', contact: '+84•••••903', course: 'Movers', done: 23, streak: 0, last: t('lastDays', { n: 4 }) },
  ];

  return (
    <div aria-hidden="true" data-ui className="overflow-hidden rounded-[22px] border border-site-line bg-white shadow-[0_24px_60px_rgba(11,31,68,0.14)]">
      <div className="flex items-center justify-between gap-3 border-b border-site-line px-5 py-3.5">
        <p className="font-display text-base font-extrabold">{t('reportsTitle')}</p>
        <span className="flex h-9 items-center rounded-xl border-2 border-site-line px-3 font-display text-[13px] font-extrabold text-site-text-2">{t('reportsExport')}</span>
      </div>
      <div className="overflow-x-auto">
        <table className="w-full min-w-[560px] text-left text-[13px]">
          <thead className="bg-site-paper-2 text-xs font-bold text-site-muted">
            <tr>
              {['colStudent', 'colCourse', 'colProgress', 'colStreak', 'colLast'].map((key) => (
                <th key={key} className="px-5 py-2.5 font-bold">
                  {t(key)}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.nick} className="border-t border-site-line">
                <td className="px-5 py-3">
                  <p className="font-display font-extrabold text-site-text">{row.nick}</p>
                  <p className="text-xs text-site-muted tabular-nums">{row.contact}</p>
                </td>
                <td className="px-5 py-3 font-semibold text-site-text-2">{row.course}</td>
                <td className="px-5 py-3">
                  <span className="flex items-center gap-2">
                    <span className="block h-2 w-24 rounded-full bg-site-line">
                      <span className="block h-full rounded-full bg-site-cyan" style={{ width: `${row.done}%` }} />
                    </span>
                    <span className="font-bold tabular-nums">{row.done}%</span>
                  </span>
                </td>
                <td className="px-5 py-3 font-bold tabular-nums">
                  {row.streak > 0 ? (
                    <span className="flex items-center gap-1">
                      <img src="/site/badge-streak.webp" alt="" width={320} height={320} className="size-4" />
                      {row.streak}
                    </span>
                  ) : (
                    '–'
                  )}
                </td>
                <td className="px-5 py-3 text-site-text-2">{row.last}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

/** Màn hình chính của học sinh với biểu tượng app của vài trung tâm (icon PWA cắt từ logo trung tâm, plan mục 4.8). */
export async function HomeScreenIcons() {
  const t = await getTranslations('site.features');
  const apps = [
    { name: 'Sao Biển', color: '#0e7490' },
    { name: 'Ánh Dương', color: '#f59e0b' },
    { name: 'Robo Kids', color: '#7c3aed' },
    { name: 'Hoa Mai', color: '#16a34a' },
  ];
  return (
    <div aria-hidden="true" data-ui className="rounded-[22px] bg-white/[0.07] p-4">
      <p className="text-[13px] font-semibold text-site-sky-text">{t('brandHome')}</p>
      <div className="mt-3 grid grid-cols-4 gap-3">
        {apps.map((app) => (
          <span key={app.name} className="flex flex-col items-center gap-1.5">
            <span style={centerVars(app.color)} className="grid size-14 place-items-center rounded-2xl bg-(--center) font-display text-xl font-extrabold text-white shadow-[0_6px_16px_rgba(0,0,0,0.3)]">
              {app.name.slice(0, 1)}
            </span>
            <span className="max-w-full truncate text-[11px] font-semibold text-white">{app.name}</span>
          </span>
        ))}
      </div>
    </div>
  );
}

/** Danh sách có dấu tích, dùng cho các điểm bên cạnh mảnh giao diện. */
export function TickList({ items }: { items: { key: string; content: ReactNode }[] }) {
  return (
    <ul className="mt-6 flex flex-col gap-3">
      {items.map((item) => (
        <li key={item.key} className="flex gap-3 text-base leading-[1.55]">
          <span aria-hidden="true" className="mt-0.5 grid size-6 shrink-0 place-items-center rounded-full bg-[#22a55b] text-white">
            <CheckIcon size={14} />
          </span>
          <span>{item.content}</span>
        </li>
      ))}
    </ul>
  );
}
