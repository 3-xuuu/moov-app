'use client';

import { useTranslations } from 'next-intl';
import { useId, useLayoutEffect, useRef, useState } from 'react';
import { BlockView } from '../BlockView';
import { PairTabs } from '../PairTabs';
import type { PlayerProps } from '../player';
import type { Answer, Block } from '../types';
import { BookIcon, TypeIcon } from '../writing/icons';
import { QuestionList } from './questions';

type Pane = 'text' | 'questions';

/** Đoạn ngắn thì ở khổ hẹp để nguyên một cột: em nhìn thấy cả đoạn lẫn câu hỏi, chia tab chỉ thêm một lần bấm. */
const LONG_PASSAGE = 500;
const isLong = (blocks: Block[]) => blocks.reduce((sum, block) => sum + (block.type === 'TEXT' ? block.markdown.length : 0), 0) > LONG_PASSAGE;
const answered = (answer: Answer | null | undefined) => (answer && 'answers' in answer && !Array.isArray(answer.answers) ? Object.keys(answer.answers).length : 0);

/**
 * PASSAGE (B25, IELTS và TOEIC): bài đọc và các câu con (`QuestionList`). Khung rộng: hai cột, đoạn văn đứng yên và cuộn riêng khi em trả lời. Khung hẹp mà đoạn dài: hai tab,
 * mỗi tab nhớ chỗ đang đọc, để không phải cuộn qua cả đoạn mỗi lần dò lại một câu.
 */
export function PassagePlayer({ activity, feedback, onChange, initial }: PlayerProps<'PASSAGE'>) {
  const t = useTranslations('student.learn.passage');
  const id = useId();
  const [pane, setPane] = useState<Pane>('text');
  const [count, setCount] = useState(() => answered(initial));
  const tabs = isLong(activity.blocks);
  const scrolls = useRef<Partial<Record<Pane, number>>>({});
  const root = useRef<HTMLDivElement>(null);
  const switched = useRef(false);

  const show = (next: Pane) => {
    if (next === pane) return;
    scrolls.current[pane] = window.scrollY;
    switched.current = true;
    setPane(next);
  };
  useLayoutEffect(() => {
    if (!switched.current) return;
    switched.current = false;
    // Khay xem lại bài làm cuộn riêng: đừng động tới trang nằm sau nó.
    if (root.current?.closest('dialog')) return;
    // Tab mở lần đầu: về đầu bài nếu em đã cuộn quá, không thì để yên.
    const top = (root.current?.getBoundingClientRect().top ?? 0) + window.scrollY - 160;
    window.scrollTo({ top: scrolls.current[pane] ?? Math.min(window.scrollY, Math.max(0, top)), behavior: 'instant' });
  }, [pane]);

  return (
    <div ref={root} className="@container">
      {tabs ? (
        <div className="sticky top-[calc(var(--lesson-header,0px)+0.5rem)] z-10 mb-4 @3xl:hidden">
          <PairTabs
            tabs={[
              { value: 'text', label: t('tabs.text'), icon: <BookIcon /> },
              { value: 'questions', label: t('tabs.questions'), icon: <TypeIcon />, count: `${count}/${activity.questions.length}` },
            ]}
            value={pane}
            onChange={show}
            panelId={id}
            label={t('tabs.label')}
          />
        </div>
      ) : null}
      <div className="flex flex-col gap-5 @3xl:grid @3xl:grid-cols-2 @3xl:items-start @3xl:gap-7">
        <div
          id={`${id}-text`}
          className={`min-w-0 @3xl:sticky @3xl:top-[calc(var(--lesson-header,0px)+1rem)] @3xl:max-h-[calc(100dvh-var(--lesson-header,0px)-var(--action-bar,6rem)-2rem)] @3xl:overflow-y-auto @3xl:pr-2 @3xl:[&_img]:max-h-[45dvh] @3xl:[&_img]:w-auto ${tabs && pane !== 'text' ? 'hidden @3xl:block' : ''}`}
        >
          <BlockView blocks={activity.blocks} />
          {tabs ? (
            <button
              type="button"
              onClick={() => show('questions')}
              className="mt-5 h-12 w-full touch-manipulation rounded-2xl border-2 border-site-lift bg-white font-display font-bold text-site-navy focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy @3xl:hidden"
            >
              {t('tabs.answer')}
            </button>
          ) : null}
        </div>
        <div id={`${id}-questions`} className={`min-w-0 ${tabs && pane !== 'questions' ? 'hidden @3xl:block' : ''}`}>
          <QuestionList
            questions={activity.questions}
            feedback={feedback}
            onChange={(answer) => {
              setCount(answered(answer));
              onChange(answer);
            }}
            initial={initial}
            tfngLabel={(value) => t(`tfng.${value}`)}
          />
        </div>
      </div>
    </div>
  );
}
