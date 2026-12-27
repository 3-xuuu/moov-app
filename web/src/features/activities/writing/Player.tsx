'use client';

import { useTranslations } from 'next-intl';
import { useId, useState } from 'react';
import { BlockView } from '../BlockView';
import type { PlayerProps } from '../player';
import { PaneTabs, tabCount, type Pane } from './PaneTabs';
import { WordMeter } from './WordMeter';

/**
 * WRITING: đề và ô viết, đếm chữ so với `minWords` và `maxWords` (không chặn). Khung rộng thì hai cột, đề bên trái (cuộn riêng). `room` (bài học thường): khung hẹp thì hai tab "Đề bài" và "Bài viết",
 * cả hai luôn ở trong trang nên đổi tab không mất chữ; không có `room` (đề thi trộn nhiều loại câu, xem trước) thì đề nằm trên, ô viết nằm dưới. Api giữ tối đa 6.000 ký tự. Bài viết không chấm tự động:
 * ở đề thi kết quả ghi "chờ giáo viên chấm"; ở bài học là luyện tập, em bấm "AI chấm bài" để xem nhận xét tham khảo.
 */
export function WritingPlayer({ activity, feedback, onChange, initial, room = false }: PlayerProps<'WRITING'> & { room?: boolean }) {
  const t = useTranslations('student.writingRoom');
  const id = useId();
  const [text, setText] = useState(() => (initial && 'text' in initial ? initial.text : ''));
  const [pane, setPane] = useState<Pane>(() => (text ? 'write' : 'prompt'));
  return (
    <div data-writing-room={room ? '' : undefined} className="@container flex flex-col gap-3">
      {room ? (
        <div className="@3xl:hidden">
          <PaneTabs pane={pane} onPane={setPane} panelId={id} count={tabCount(text, activity.minWords)} />
        </div>
      ) : null}
      <div className="flex flex-col gap-4 @3xl:grid @3xl:grid-cols-2 @3xl:gap-6">
        <div id={`${id}-prompt`} className={`min-w-0 @3xl:max-h-[70dvh] @3xl:overflow-y-auto @3xl:pr-2 ${room && pane !== 'prompt' ? 'hidden @3xl:block' : ''}`}>
          <BlockView blocks={activity.prompt} />
          {room ? (
            <button
              type="button"
              onClick={() => setPane('write')}
              className="mt-4 h-12 w-full touch-manipulation rounded-2xl border-2 border-site-lift bg-white font-display font-bold text-site-navy focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy @3xl:hidden"
            >
              {t('writeNow')}
            </button>
          ) : null}
        </div>
        <div id={`${id}-write`} className={`min-w-0 flex-col gap-2 ${room && pane !== 'write' ? 'hidden @3xl:flex' : 'flex'}`}>
          <label htmlFor={`${id}-text`} className="sr-only">
            {t('answerLabel')}
          </label>
          <textarea
            id={`${id}-text`}
            value={text}
            disabled={feedback !== null}
            maxLength={6000}
            rows={8}
            placeholder={t('placeholder')}
            aria-describedby={`${id}-count`}
            onChange={(event) => {
              setText(event.target.value);
              onChange(event.target.value.trim() ? { text: event.target.value } : null);
            }}
            className={`w-full rounded-2xl border-2 border-control bg-surface px-4 py-3 text-lg leading-relaxed outline-none focus:border-site-navy disabled:cursor-default ${room ? 'field-sizing-content min-h-[45dvh] flex-1 @3xl:field-sizing-fixed' : ''}`}
          />
          <WordMeter id={`${id}-count`} text={text} minWords={activity.minWords} maxWords={activity.maxWords} />
        </div>
      </div>
    </div>
  );
}
