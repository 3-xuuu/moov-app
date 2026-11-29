'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { QuestionsPanel } from './QuestionsPanel';
import { SeasonsPanel } from './SeasonsPanel';
import { TopicsPanel } from './TopicsPanel';

type Tab = 'seasons' | 'topics' | 'questions';
const TABS: Tab[] = ['seasons', 'topics', 'questions'];

/**
 * Quản lý Đấu trường (A10; api `/api/moov-admin/arena`): mùa, chủ đề và bộ câu hỏi, nhập CSV. Chưa có frame Figma cho màn này (plan GĐ3 mục 4.1),
 * nên dựng theo các màn Moov admin có sẵn (Thế giới học, Cài đặt): ba tab trong một trang, hộp thoại cho tạo và sửa.
 */
export function ArenaAdminScreen() {
  const t = useTranslations('moovAdmin.arena');
  const [tab, setTab] = useState<Tab>('seasons');
  const [topicId, setTopicId] = useState<string | null>(null);

  return (
    <>
      <div>
        <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
        <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>
      </div>
      <div role="tablist" aria-label={t('title')} className="mt-5 flex gap-1 border-b border-border">
        {TABS.map((item) => (
          <button
            key={item}
            id={`arena-tab-${item}`}
            type="button"
            role="tab"
            aria-selected={tab === item}
            aria-controls="arena-panel"
            tabIndex={tab === item ? 0 : -1}
            onClick={() => setTab(item)}
            onKeyDown={(event) => {
              const step = event.key === 'ArrowRight' ? 1 : event.key === 'ArrowLeft' ? -1 : 0;
              if (!step) return;
              event.preventDefault();
              const next = TABS[(TABS.indexOf(item) + step + TABS.length) % TABS.length];
              setTab(next);
              document.getElementById(`arena-tab-${next}`)?.focus();
            }}
            className={`-mb-px h-10 border-b-2 px-4 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-accent ${
              tab === item ? 'border-primary text-ink' : 'border-transparent text-muted hover:text-ink'
            }`}
          >
            {t(`tab.${item}`)}
          </button>
        ))}
      </div>
      <div id="arena-panel" role="tabpanel" aria-labelledby={`arena-tab-${tab}`} className="mt-5">
        {tab === 'seasons' ? <SeasonsPanel /> : null}
        {tab === 'topics' ? (
          <TopicsPanel
            onQuestions={(id) => {
              setTopicId(id);
              setTab('questions');
            }}
          />
        ) : null}
        {tab === 'questions' ? <QuestionsPanel topicId={topicId} onTopic={setTopicId} /> : null}
      </div>
    </>
  );
}
