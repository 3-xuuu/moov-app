'use client';

import 'katex/dist/katex.min.css';
import ReactMarkdown from 'react-markdown';
import rehypeKatex from 'rehype-katex';
import remarkMath from 'remark-math';
import { KATEX_OPTIONS } from './katexOptions';

/** Một công thức trong dòng chữ. Chỉ `MathText` dùng, nạp bằng `next/dynamic` như `RichText`; cũng đi qua react-markdown để không cần `dangerouslySetInnerHTML`. */
export default function Formula({ tex }: { tex: string }) {
  return (
    <ReactMarkdown
      remarkPlugins={[[remarkMath, { singleDollarTextMath: false }]]}
      rehypePlugins={[[rehypeKatex, KATEX_OPTIONS]]}
      skipHtml
      components={{ p: ({ children }) => <>{children}</> }}
    >
      {/* Một dòng: `$$` đứng riêng một dòng là công thức khối, thành thẻ div giữa câu chữ. */}
      {`$$${tex.replace(/\s+/g, ' ').trim()}$$`}
    </ReactMarkdown>
  );
}
