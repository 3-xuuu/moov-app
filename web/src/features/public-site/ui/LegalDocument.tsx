import { getTranslations } from 'next-intl/server';
import type { ReactNode } from 'react';
import { InfoIcon } from './icons';
import { FOCUS, WRAP } from './styles';

/** Các mục đánh số của một văn bản: `s1`, `s2`... Mỗi mục có `sNTitle`, tuỳ chọn `sNBody` (đoạn cách nhau bằng dòng trống), `sNList` (ý cách nhau bằng `|`) và `sNBody2`. */
const SECTIONS = ['s1', 's2', 's3', 's4', 's5', 's6', 's7', 's8'] as const;

/**
 * Khung chung của các trang văn bản pháp lý: thẻ "bản nháp chờ pháp lý duyệt" (plan mục 3: văn bản thật phải qua luật sư
 * trước pilot), mục lục dính bên trái ở màn rộng, nội dung bên phải (dòng chữ ≤ 68 ký tự cho dễ đọc). `note` là phần thêm
 * ngay dưới ngày cập nhật; `updated` là ngày riêng của văn bản đó (trống thì lấy ngày chung).
 */
export async function LegalFrame({ toc, note, updated, children }: { toc: { id: string; title: string }[]; note?: ReactNode; updated?: string; children: ReactNode }) {
  const tl = await getTranslations('site.legal');

  return (
    <div className={`site-reveal ${WRAP} grid gap-8 py-10 md:py-14 lg:grid-cols-[4fr_8fr] lg:gap-16`}>
      {/* Mục lục dài hơn màn hình thì cuộn riêng trong cột dính; -m/p chừa chỗ cho viền focus. */}
      <aside className="lg:sticky lg:top-24 lg:-m-1.5 lg:max-h-[calc(100dvh-6rem)] lg:self-start lg:overflow-y-auto lg:p-1.5">
        <p className="rounded-2xl bg-[#fff6e5] p-4 text-[15px] leading-[1.55] text-[#5c3b00]">
          <span className="mb-1 flex items-center gap-2 font-display font-bold">
            <InfoIcon size={18} className="shrink-0" />
            {tl('draftTitle')}
          </span>
          {tl('draftBody')}
        </p>
        <p className="mt-4 text-sm font-semibold text-site-muted">{updated ?? tl('updated')}</p>
        {note}
        <nav aria-label={tl('toc')} className="mt-5 hidden lg:block">
          <ul className="flex flex-col gap-1">
            {toc.map(({ id, title }) => (
              <li key={id}>
                <a href={`#${id}`} className={`block rounded-lg px-3 py-2 text-[15px] font-semibold text-site-text-2 hover:bg-site-paper-2 hover:text-site-navy ${FOCUS}`}>
                  {title}
                </a>
              </li>
            ))}
          </ul>
        </nav>
      </aside>
      <article className="min-w-0 max-w-[68ch]">{children}</article>
    </div>
  );
}

/**
 * Thân của trang Điều khoản (học sinh, phụ huynh) và Chính sách bảo mật. Chữ ở `site.legal.<doc>`; mỗi văn bản tự có số mục
 * riêng, mục nào không có `sNTitle` thì bỏ qua.
 */
export async function LegalDocument({ doc, note }: { doc: 'terms' | 'privacy'; note?: ReactNode }) {
  const t = await getTranslations(`site.legal.${doc}`);
  const sections = SECTIONS.filter((key) => t.has(`${key}Title`));

  return (
    <LegalFrame toc={sections.map((key) => ({ id: `${doc}-${key}`, title: t(`${key}Title`) }))} note={note} updated={t.has('updated') ? t('updated') : undefined}>
      {sections.map((key) => (
        <section key={key} id={`${doc}-${key}`} className="scroll-mt-24 pb-9 last:pb-0">
          <h2 className="font-display text-2xl leading-[1.25] font-extrabold">{t(`${key}Title`)}</h2>
          <div className="mt-3 flex flex-col gap-3 text-base leading-[1.7] text-site-text-2">
            {t.has(`${key}Body`)
              ? t(`${key}Body`)
                  .split('\n\n')
                  .map((paragraph) => <p key={paragraph}>{paragraph}</p>)
              : null}
            {t.has(`${key}List`) ? (
              <ul className="flex list-disc flex-col gap-2 pl-5 marker:text-site-orange">
                {t(`${key}List`)
                  .split('|')
                  .map((item) => (
                    <li key={item}>{item}</li>
                  ))}
              </ul>
            ) : null}
            {t.has(`${key}Body2`) ? <p>{t(`${key}Body2`)}</p> : null}
          </div>
        </section>
      ))}
    </LegalFrame>
  );
}
