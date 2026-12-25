'use client';

/* eslint-disable @next/next/no-img-element -- URL ký đổi mỗi giờ, image optimizer không có lợi (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useRef, type ReactNode } from 'react';
import { FOCUS } from '@/features/student/ui/hub/styles';
import { XIcon } from '@/features/student/ui/hub/icons';
import { BlockView } from '../BlockView';
import type { Activity, Block } from '../types';
import { ZoomIcon } from './icons';

type Talk = Extract<Activity, { type: 'TALK' }>;

/** Ảnh của đề bấm vào xem to (đề tả tranh): hộp thoại gốc, đóng bằng nút, Esc hay bấm ra ngoài. */
function Picture({ url, alt }: { url: string; alt: string }) {
  const t = useTranslations('student.speakingRoom');
  const dialog = useRef<HTMLDialogElement>(null);
  return (
    <>
      <button type="button" aria-haspopup="dialog" onClick={() => dialog.current?.showModal()} className={`relative block w-full touch-manipulation overflow-hidden rounded-2xl ${FOCUS}`}>
        <img src={url} alt={alt} width={800} height={450} className="h-auto max-h-[60dvh] w-full object-contain" />
        <span className="absolute right-2 bottom-2 flex min-h-9 items-center gap-1.5 rounded-xl bg-white px-3 font-display text-sm font-bold text-site-ink shadow">
          <ZoomIcon size={18} />
          {t('zoom')}
        </span>
      </button>
      <dialog
        ref={dialog}
        aria-label={alt || t('zoom')}
        onClick={(event) => {
          if (event.target === dialog.current) dialog.current?.close();
        }}
        className="m-auto max-h-[96dvh] w-[min(96vw,1200px)] rounded-2xl bg-white p-3 backdrop:bg-site-night/80"
      >
        <div className="flex justify-end">
          <button type="button" aria-label={t('close')} onClick={() => dialog.current?.close()} className={`grid size-11 place-items-center rounded-xl border-2 border-site-lift text-site-ink ${FOCUS}`}>
            <XIcon />
          </button>
        </div>
        <img src={url} alt={alt} width={1600} height={900} className="mt-2 h-auto max-h-[80dvh] w-full object-contain" />
      </dialog>
    </>
  );
}

/** Khối đề, ảnh bấm được. Khối chữ liền nhau đi chung một `BlockView` (một công tắc "Tự đọc"). */
function Blocks({ blocks }: { blocks: Block[] }) {
  const out: ReactNode[] = [];
  let run: Block[] = [];
  const flush = () => {
    if (run.length > 0) out.push(<BlockView key={out.length} blocks={run} />);
    run = [];
  };
  for (const block of blocks) {
    if (block.type === 'IMAGE' && block.url) {
      flush();
      out.push(<Picture key={out.length} url={block.url} alt={block.alt ?? ''} />);
    } else run.push(block);
  }
  flush();
  return <div className="flex flex-col gap-3">{out}</div>;
}

/** Đề của một câu nói tự do: câu dẫn và câu hỏi; có thẻ ý gợi (IELTS phần 2) thì đóng khung "Thẻ đề"; khối thông tin (TOEIC câu 8–10) ở dưới. */
export function TalkPrompt({ activity }: { activity: Talk }) {
  const t = useTranslations('student.speakingRoom');
  const card = activity.cues.length > 0;
  return (
    <div className="flex flex-col gap-4 text-site-ink">
      <div className={card ? 'rounded-[20px] border-2 border-site-line-2 bg-site-paper-2 px-4 py-4 lg:px-6 lg:py-5' : ''}>
        {card ? <p className="mb-2 inline-block rounded-lg bg-site-cyan-soft px-3 py-1 font-display text-[13px] font-bold text-site-cyan-ink">{t('cueCard')}</p> : null}
        <div lang="en" className="font-display font-bold">
          <Blocks blocks={activity.prompt} />
        </div>
        {card ? (
          <>
            <p lang="en" className="mt-2 text-base text-site-text-2">You should say:</p>
            <ul lang="en" className="mt-1.5 flex flex-col gap-1.5 text-base lg:text-lg">
              {activity.cues.map((cue, index) => (
                <li key={index} className="flex gap-3">
                  <span aria-hidden="true" className="mt-2.5 size-2 shrink-0 rounded-full bg-site-navy" />
                  <span>{cue}</span>
                </li>
              ))}
            </ul>
          </>
        ) : null}
      </div>
      {activity.info.length > 0 ? (
        <section aria-label={t('info')} className="rounded-2xl border-2 border-site-line-2 px-4 py-3">
          <p className="mb-2 font-display text-sm font-bold text-site-text-2">{t('info')}</p>
          <Blocks blocks={activity.info} />
        </section>
      ) : null}
    </div>
  );
}
