import dynamic from 'next/dynamic';
import { useTranslations } from 'next-intl';
import type { Block } from './types';

// KaTeX và function-plot nặng: nạp khi cần (AGENTS.md, mục Bundle), không vào bundle chung của app học sinh.
const RichText = dynamic(() => import('./RichText'), { ssr: false, loading: () => <p aria-hidden="true" className="h-6 animate-pulse rounded bg-raised" /> });
const GraphPlot = dynamic(() => import('./GraphPlot'), { ssr: false, loading: () => <div aria-hidden="true" className="aspect-[10/7] w-full animate-pulse rounded-[var(--radius-card)] bg-raised" /> });

// Chữ có ký hiệu định dạng (công thức $$, nhấn mạnh * _, mã `, tiêu đề #, trích >, liên kết [], danh sách) mới cần Markdown/KaTeX;
// chữ thường (phần lớn đề bài) hiện ngay, không chờ tải thư viện. Công thức chỉ dùng `$$...$$`: một dấu `$` là chữ thường, để
// "giá 5$ hoặc 10$" trong bài không bị đọc thành công thức.
const NEEDS_RICH = /\$\$|[*_`#>\[\]\\~|]|^\s*([-+]|\d+\.)\s/m;

/**
 * Khối nội dung của bài (chữ, ảnh, audio, video, đồ thị). KHÔNG dùng dangerouslySetInnerHTML với nội dung soạn trong Studio
 * (AGENTS.md, mục Bảo mật): chữ qua `RichText` (Markdown, KaTeX `trust: false`, HTML thô bị bỏ), chữ thường là văn bản thuần.
 */
export function BlockView({ blocks }: { blocks: Block[] }) {
  const t = useTranslations('student.learn');
  return (
    <div className="flex flex-col gap-3">
      {blocks.map((block, index) => {
        // Khối không có id riêng: danh sách chỉ đọc, không đổi thứ tự trong lúc xem, nên index đủ làm key.
        switch (block.type) {
          case 'TEXT':
            return NEEDS_RICH.test(block.markdown) ? (
              <RichText key={index} markdown={block.markdown} />
            ) : (
              <p key={index} className="whitespace-pre-line text-[length:var(--content-text)] leading-relaxed">
                {block.markdown}
              </p>
            );
          case 'IMAGE':
            // eslint-disable-next-line @next/next/no-img-element -- URL ký đổi mỗi giờ, image optimizer không có lợi (AGENTS.md, mục Giao diện)
            return block.url ? <img key={index} src={block.url} alt={block.alt ?? ''} width={800} height={450} className="h-auto max-w-full rounded-[var(--radius-card)]" /> : null;
          case 'AUDIO':
            return block.url ? <audio key={index} controls preload="metadata" src={block.url} className="w-full" aria-label={t('audio')} /> : null;
          case 'VIDEO':
            return <VideoEmbed key={index} url={block.url} title={t('video')} />;
          case 'GRAPH':
            return <GraphPlot key={index} expressions={block.expressions} xMin={block.xMin} xMax={block.xMax} yMin={block.yMin} yMax={block.yMax} />;
        }
      })}
    </div>
  );
}

/** Nhúng theo mã video do api chuẩn hoá (chỉ YouTube và Vimeo), không theo chuỗi người dùng gõ. */
function VideoEmbed({ url, title }: { url: string; title: string }) {
  const src = embedUrl(url);
  if (!src) return null;
  return (
    <div className="aspect-video w-full overflow-hidden rounded-[var(--radius-card)] bg-raised">
      <iframe src={src} title={title} loading="lazy" allowFullScreen referrerPolicy="strict-origin-when-cross-origin" className="h-full w-full border-0" />
    </div>
  );
}

function embedUrl(url: string): string | null {
  const youtube = /^https:\/\/www\.youtube\.com\/watch\?v=([A-Za-z0-9_-]{11})$/.exec(url);
  if (youtube) return `https://www.youtube-nocookie.com/embed/${youtube[1]}`;
  const vimeo = /^https:\/\/vimeo\.com\/(\d{1,12})$/.exec(url);
  if (vimeo) return `https://player.vimeo.com/video/${vimeo[1]}`;
  return null;
}
