import { getLocale, getTranslations } from 'next-intl/server';
import type { ComponentProps, ReactNode } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { PARTNER_TERMS } from '../legal/partnerTerms';
import { LegalFrame } from './LegalDocument';
import { FOCUS } from './styles';

/** `Điều 3. ...` hay `Article 3. ...` thành `article-3`: mục lục và tiêu đề dùng chung để neo khớp nhau. */
const articleId = (title: string) => `article-${/\d+/.exec(title)?.[0]}`;

const components = (tableLabel: string): ComponentProps<typeof ReactMarkdown>['components'] => ({
  h2: ({ children }) => <h2 className="mt-7 font-display text-[28px] leading-[1.2] font-extrabold text-site-night first:mt-0">{children}</h2>,
  h3: ({ children }) => (
    <h3 id={articleId(String(children))} className="mt-5 scroll-mt-24 font-display text-xl leading-[1.3] font-extrabold text-site-night">
      {children}
    </h3>
  ),
  // pre-line: ba dòng đơn vị, trụ sở, liên hệ ở đầu văn bản xuống dòng như bản gốc.
  p: ({ children }) => <p className="whitespace-pre-line">{children}</p>,
  ol: ({ children }) => <ol className="flex list-decimal flex-col gap-2 pl-5 marker:font-semibold">{children}</ol>,
  ul: ({ children }) => <ul className="mt-2 flex list-disc flex-col gap-2 pl-5 marker:text-site-orange">{children}</ul>,
  a: ({ children, href }) => (
    <a href={href} className={`font-semibold break-words text-site-navy underline ${FOCUS}`}>
      {children}
    </a>
  ),
  // Bảng cuộn ngang trong khung riêng để trang không cuộn ngang trên điện thoại; khung nhận focus để cuộn bằng bàn phím.
  table: ({ children }) => (
    <div role="region" aria-label={tableLabel} tabIndex={0} className={`relative max-w-full overflow-x-auto ${FOCUS}`}>
      <table className="w-full min-w-[34rem] border-collapse text-[15px] leading-[1.55]">{children}</table>
    </div>
  ),
  th: ({ children }) => <th className="border border-site-line bg-site-paper-2 px-3 py-2 text-left align-top font-bold text-site-night">{children}</th>,
  td: ({ children }) => <td className="border border-site-line px-3 py-2 align-top">{children}</td>,
});

/** Điều khoản dành cho đối tác (`/terms?from=educators`). Chỉ có tiếng Việt và tiếng Anh, ngôn ngữ khác đọc bản tiếng Anh. */
export async function PartnerTerms({ note }: { note?: ReactNode }) {
  const [locale, t] = await Promise.all([getLocale(), getTranslations('site.legal.terms.partner')]);
  const text = PARTNER_TERMS[locale === 'vi' ? 'vi' : 'en'];
  const toc = [...text.matchAll(/^### (.+)$/gm)].map(([, title]) => ({ id: articleId(title), title }));

  return (
    <LegalFrame toc={toc} note={note}>
      <div className="flex flex-col gap-3 text-base leading-[1.7] text-site-text-2">
        <ReactMarkdown remarkPlugins={[remarkGfm]} skipHtml components={components(t('tableLabel'))}>
          {text}
        </ReactMarkdown>
      </div>
    </LegalFrame>
  );
}
