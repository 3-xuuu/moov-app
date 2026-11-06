import { useTranslations } from 'next-intl';
import type { Block } from './types';

/**
 * Khối nội dung của bài (chữ, ảnh, audio, video, đồ thị). Chữ render thành văn bản thuần: KHÔNG dùng
 * dangerouslySetInnerHTML với nội dung soạn trong Studio (AGENTS.md, mục Bảo mật). Markdown có sanitize và KaTeX
 * (`trust: false`) làm ở bước sau; đồ thị cần `function-plot` nạp bằng next/dynamic.
 */
export function BlockView({ blocks }: { blocks: Block[] }) {
  const t = useTranslations('student.learn');
  return (
    <div className="flex flex-col gap-3">
      {blocks.map((block, index) => {
        // Khối không có id riêng: danh sách chỉ đọc, không đổi thứ tự trong lúc xem, nên index đủ làm key.
        switch (block.type) {
          case 'TEXT':
            return (
              <p key={index} className="whitespace-pre-line text-base leading-relaxed">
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
            return (
              <p key={index} className="rounded-[var(--radius-card)] border border-border bg-raised px-3 py-2 text-sm text-muted">
                {t('graph', { expressions: block.expressions.join(', ') })}
              </p>
            );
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
