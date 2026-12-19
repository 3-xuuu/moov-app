'use client';

import 'katex/dist/katex.min.css';
import { useTranslations } from 'next-intl';
import type { ComponentProps } from 'react';
import ReactMarkdown from 'react-markdown';
import rehypeKatex from 'rehype-katex';
import remarkGfm from 'remark-gfm';
import remarkMath from 'remark-math';
import { resolveBlockTokens } from './blockTokens';

/**
 * Chữ của bài: Markdown cơ bản và công thức `$...$` / `$$...$$` (KaTeX). Nội dung do giáo viên gõ nên KHÔNG tin:
 * - react-markdown dựng cây phần tử React, không có `dangerouslySetInnerHTML`; HTML thô trong chữ bị bỏ (`skipHtml`).
 * - KaTeX `trust: false` (không cho `\href`, `\includegraphics`, `\url`...), `maxExpand` và `maxSize` chặn công thức phình vô hạn,
 *   `strict: 'ignore'` để cú pháp lạ không ném lỗi; lỗi công thức hiện nguyên mã thay vì làm vỡ trang. Dùng katex >= 0.18.2
 *   (bản cũ hơn có lỗi bypass `trust`, GHSA-238p-pmpm-9mq7; `overrides` trong package.json giữ bản mới).
 * - Bảng GFM hiện được (remark-gfm). Ô checkbox của GFM là phần tử `input`, không có trong COMPONENTS nên react-markdown vẫn dựng `<input disabled>`; bài không dùng.
 * - Ảnh trong Markdown bị bỏ: ảnh của bài là khối IMAGE tham chiếu thư viện media, không phải URL tự do (theo dõi người học).
 * - Link chỉ http, https, mailto (`safeUrl` bên dưới): `urlTransform` mặc định của react-markdown còn nhận URL tương đối (`/api/...`,
 *   `//host`), irc và xmpp. Mở tab mới, không gửi referrer.
 * Nạp bằng `next/dynamic` (AGENTS.md, mục Bundle): chỉ trang có chữ cần định dạng mới tải KaTeX.
 */
const COMPONENTS: ComponentProps<typeof ReactMarkdown>['components'] = {
  // pre-line: markdown gộp một dấu xuống dòng thành khoảng trắng, còn đường chữ thường (BlockView) giữ xuống dòng. Hai đường phải giống nhau.
  p: ({ children }) => <p className="whitespace-pre-line text-[length:var(--content-text)] leading-relaxed">{children}</p>,
  ul: ({ children }) => <ul className="list-disc pl-6 text-[length:var(--content-text)] leading-relaxed">{children}</ul>,
  ol: ({ children }) => <ol className="list-decimal pl-6 text-[length:var(--content-text)] leading-relaxed">{children}</ol>,
  h1: ({ children }) => <p className="text-[length:calc(var(--content-text)*1.4)] font-semibold">{children}</p>,
  h2: ({ children }) => <p className="text-[length:calc(var(--content-text)*1.2)] font-semibold">{children}</p>,
  h3: ({ children }) => <p className="text-[length:var(--content-text)] font-semibold">{children}</p>,
  blockquote: ({ children }) => <blockquote className="border-l-4 border-accent-track pl-4 text-[length:var(--content-text)] text-muted">{children}</blockquote>,
  // Bảng (remark-gfm): bọc div cuộn ngang để bảng rộng không làm vỡ trang trên điện thoại.
  table: ({ children }) => (
    <div className="max-w-full overflow-x-auto">
      <table className="w-full border-collapse text-[length:var(--content-text)] leading-relaxed">{children}</table>
    </div>
  ),
  th: ({ children, style }) => (
    <th style={style} className="border border-border px-3 py-2 text-left font-semibold">
      {children}
    </th>
  ),
  td: ({ children, style }) => (
    <td style={style} className="border border-border px-3 py-2 align-top">
      {children}
    </td>
  ),
  code: ({ children }) => <code className="rounded bg-raised px-1 py-0.5 text-[0.9em]">{children}</code>,
  // Link bị `urlTransform` bỏ href (giao thức không cho phép, như javascript:) chỉ còn là chữ, không phải thẻ <a> không đi đâu.
  a: ({ href, children }) =>
    href ? (
      <a href={href} target="_blank" rel="noopener noreferrer" className="text-accent-ink underline underline-offset-2">
        {children}
      </a>
    ) : (
      <span>{children}</span>
    ),
};

/** Chỉ http, https, mailto; còn lại trả chuỗi rỗng (link thành chữ thường, xem `a` ở trên). */
const safeUrl = (url: string): string => (/^(https?:|mailto:)/i.test(url) ? url : '');

export default function RichText({ markdown }: { markdown: string }) {
  const t = useTranslations('student.learn.stage');
  // Mã tên khối `{{block:opcode}}` đổi sang tên khối ở ngôn ngữ của người học (xem blockTokens.ts).
  const text = markdown.includes('{{block:') ? resolveBlockTokens(markdown, (opcode) => (t.has(`opcode.${opcode}`) ? t(`opcode.${opcode}`) : null)) : markdown;
  return (
    <div className="flex flex-col gap-3">
      <ReactMarkdown
        // singleDollarTextMath: false — công thức chỉ trong `$$...$$` (cùng dòng là công thức nội dòng, riêng dòng là công thức khối); một
        // dấu `$` giữ nguyên là chữ, vì bài tiếng Anh/STEM có giá tiền ("$5 and $10").
        // remarkGfm: bảng. Tắt `~chữ~` (singleTilde) vì "~5 phút" là cách viết xấp xỉ, không phải gạch ngang; `~~chữ~~` AI không dùng.
        remarkPlugins={[[remarkGfm, { singleTilde: false }], [remarkMath, { singleDollarTextMath: false }]]}
        rehypePlugins={[[rehypeKatex, { trust: false, strict: 'ignore', maxExpand: 1000, maxSize: 20, throwOnError: false }]]}
        skipHtml
        urlTransform={safeUrl}
        disallowedElements={['img']}
        components={COMPONENTS}
      >
        {text}
      </ReactMarkdown>
    </div>
  );
}
