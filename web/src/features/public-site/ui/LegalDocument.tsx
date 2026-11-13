import { getTranslations } from 'next-intl/server';
import { InfoIcon } from './icons';
import { FOCUS, WRAP } from './styles';

/** Các mục đánh số của một văn bản: `s1`, `s2`... Mỗi mục có `sNTitle`, tuỳ chọn `sNBody` (đoạn cách nhau bằng dòng trống), `sNList` (ý cách nhau bằng `|`) và `sNBody2`. */
const SECTIONS = ['s1', 's2', 's3', 's4', 's5', 's6', 's7', 's8'] as const;

/**
 * Thân của trang Điều khoản và Chính sách bảo mật: thẻ "bản nháp chờ pháp lý duyệt" (plan mục 3: văn bản thật phải qua luật
 * sư trước pilot), mục lục dính bên trái ở màn rộng, nội dung bên phải (dòng chữ ≤ 68 ký tự cho dễ đọc). Chữ ở
 * `site.legal.<doc>`; mỗi văn bản tự có số mục riêng, mục nào không có `sNTitle` thì bỏ qua.
 */
export async function LegalDocument({ doc }: { doc: 'terms' | 'privacy' }) {
  const [t, tl] = await Promise.all([getTranslations(`site.legal.${doc}`), getTranslations('site.legal')]);
  const sections = SECTIONS.filter((key) => t.has(`${key}Title`));

  return (
    <div className={`site-reveal ${WRAP} grid gap-8 py-10 md:py-14 lg:grid-cols-[4fr_8fr] lg:gap-16`}>
      <aside className="lg:sticky lg:top-24 lg:self-start">
        <p className="rounded-2xl bg-[#fff6e5] p-4 text-[15px] leading-[1.55] text-[#5c3b00]">
          <span className="mb-1 flex items-center gap-2 font-display font-bold">
            <InfoIcon size={18} className="shrink-0" />
            {tl('draftTitle')}
          </span>
          {tl('draftBody')}
        </p>
        <p className="mt-4 text-sm font-semibold text-site-muted">{tl('updated')}</p>
        <nav aria-label={tl('toc')} className="mt-5 hidden lg:block">
          <ul className="flex flex-col gap-1">
            {sections.map((key) => (
              <li key={key}>
                <a href={`#${doc}-${key}`} className={`block rounded-lg px-3 py-2 text-[15px] font-semibold text-site-text-2 hover:bg-site-paper-2 hover:text-site-navy ${FOCUS}`}>
                  {t(`${key}Title`)}
                </a>
              </li>
            ))}
          </ul>
        </nav>
      </aside>
      <article className="max-w-[68ch]">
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
      </article>
    </div>
  );
}
