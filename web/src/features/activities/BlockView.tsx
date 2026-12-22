import dynamic from 'next/dynamic';
import { useTranslations } from 'next-intl';
import { Fragment, useEffect, useId, useMemo, useRef } from 'react';
import { resolveBlockTokens } from './blockTokens';
import { AutoReadToggle } from './readAloud/AutoReadToggle';
import { playQueue } from './readAloud/playback';
import { canAutoplay, releaseAudio, speak, stop, type Speakable } from './readAloud/readAloud';
import { SpeakButton } from './readAloud/SpeakButton';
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
export function BlockView({ blocks, noAutoplay = false }: { blocks: Block[]; /** Trong cảnh truyện, `NarratorBubble` đã tự đọc SAY: BlockView không tự đọc (tránh hai nguồn cắt nhau) và không hiện công tắc "Tự đọc" lần hai. */ noAutoplay?: boolean }) {
  const t = useTranslations('student.learn');
  const baseId = useId();
  // Đọc to (K8): các khối chữ có `speak`, theo thứ tự hiện. `autoKey` đổi khi bộ khối tự đọc đổi (sang bài khác), nên mỗi bài đọc lại từ đầu đúng một lần.
  const speakables = useMemo<Array<Speakable & { autoplay: boolean }>>(() => {
    // Giọng của máy đọc tên khối em thấy trên màn, không đọc mã `{{block:...}}` (xem RichText).
    const spoken = (markdown: string) => resolveBlockTokens(markdown, (opcode) => (t.has(`stage.opcode.${opcode}`) ? t(`stage.opcode.${opcode}`) : null));
    return blocks.flatMap((block, index) =>
      (block.type === 'TEXT' || block.type === 'SAY' || block.type === 'STEP') && block.speak
        ? [{ id: `${baseId}-${index}`, markdown: block.type === 'TEXT' ? spoken(block.markdown) : block.text, lang: block.lang, audioUrl: block.audioUrl, autoplay: !noAutoplay && block.type !== 'STEP' && block.autoplay === true }]
        : [],
    );
  }, [blocks, baseId, noAutoplay, t]);
  const autoKey = speakables.filter((item) => item.autoplay).map((item) => `${item.id}:${item.audioUrl ?? ''}:${item.markdown}`).join('|');
  const latest = useRef(speakables);
  useEffect(() => {
    latest.current = speakables;
  });
  useEffect(() => {
    // Chưa có cử chỉ của em hay em đã tắt tự đọc: không tự đọc, nút loa vẫn dùng được.
    if (!autoKey || !canAutoplay()) return;
    const items = latest.current.filter((item) => item.autoplay);
    let cancelled = false;
    // `speak` báo false khi đoạn bị cắt (em bấm loa ở đoạn khác hay bấm dừng): hàng đợi dừng ngay, không đọc đè lên lựa chọn của em.
    void playQueue(items, speak, () => cancelled);
    return () => {
      cancelled = true;
      stop();
    };
  }, [autoKey]);
  // Rời bài thì trả bộ nhớ của audio đã tải (blob), trừ đoạn đang phát.
  useEffect(() => releaseAudio, []);
  return (
    <div className="flex flex-col gap-3">
      {speakables.some((item) => item.autoplay) ? (
        <div>
          <AutoReadToggle />
        </div>
      ) : null}
      {blocks.map((block, index) => {
        // Khối không có id riêng: danh sách chỉ đọc, không đổi thứ tự trong lúc xem, nên index đủ làm key.
        switch (block.type) {
          // SAY và STEP ngoài `StoryPlayer` (xem trước ở Studio, đề thi, Kho Moov) hiện như chữ thường.
          case 'TEXT':
          case 'SAY':
          case 'STEP': {
            const markdown = block.type === 'TEXT' ? block.markdown : block.text;
            const text = NEEDS_RICH.test(markdown) ? (
              <RichText markdown={markdown} />
            ) : (
              <p className="whitespace-pre-line text-[length:var(--content-text)] leading-relaxed">{markdown}</p>
            );
            return block.speak ? (
              <div key={index} className="flex items-start gap-2">
                <SpeakButton item={{ id: `${baseId}-${index}`, markdown, lang: block.lang, audioUrl: block.audioUrl }} />
                <div className="min-w-0 flex-1 pt-1.5">{text}</div>
              </div>
            ) : (
              <Fragment key={index}>{text}</Fragment>
            );
          }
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
