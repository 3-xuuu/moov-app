'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { BTN_ORANGE } from '../hub/styles';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { lobbyFromCache } from './arena';
import { ArenaPanel, ArenaShell } from './ArenaShell';
import { QuestionStage } from './QuestionStage';
import { ResultStage } from './ResultStage';
import { useArenaMatch } from './useArenaMatch';
import { VersusStage } from './VersusStage';

/**
 * Màn một trận (Figma V2-11, V2-12, V2-13): theo dõi trận qua SSE rồi vẽ theo giai đoạn của ảnh chụp: COUNTDOWN (đối đầu), QUESTION và REVEAL (trong trận),
 * DONE (kết quả). Mọi trạng thái đến từ api; màn này chỉ vẽ và gửi câu trả lời.
 */
export function ArenaMatch({ matchId }: { matchId: string }) {
  const t = useTranslations('student.arena');
  const me = useStudentMe();
  if (me.isPending) return null;
  if (!me.data) {
    return (
      <ArenaShell>
        <main className="mx-auto w-full max-w-md px-4 py-10 text-center">
          <ArenaPanel>
            <p className="text-base text-white">{t('signedOut')}</p>
            <a href="/" className={`${BTN_ORANGE} mt-4`}>
              {t('signIn')}
            </a>
          </ArenaPanel>
        </main>
      </ArenaShell>
    );
  }
  return <LiveMatch matchId={matchId} />;
}

function LiveMatch({ matchId }: { matchId: string }) {
  const t = useTranslations('student.arena');
  const queryClient = useQueryClient();
  // Bậc của em TRƯỚC trận (sảnh còn trong bộ nhớ đệm): màn kết quả so với bậc sau trận để báo lên bậc.
  const [previousTier] = useState(() => lobbyFromCache(queryClient)?.me?.tier);
  const { snapshot, receivedAt, connection, missing, error, reopen } = useArenaMatch(matchId);

  let body;
  if (error && !snapshot) {
    // Máy khác đang học, máy chưa đăng ký hay hết hạn: `StudentError` hỏi "Học trên máy này?" rồi tải lại luồng.
    body = (
      <main className="mx-auto w-full max-w-xl flex-1 px-4 py-8">
        <StudentError error={error} onResolved={reopen} onRetry={reopen} />
      </main>
    );
  } else if (missing && !snapshot) {
    body = (
      <Message title={t('missingTitle')} text={t('missingText')}>
        <Link href="/arena" className={BTN_ORANGE}>
          {t('toLobby')}
        </Link>
      </Message>
    );
  } else if (connection === 'replaced') {
    body = (
      <Message title={t('replacedTitle')} text={t('replacedText')}>
        <button type="button" onClick={reopen} className={BTN_ORANGE}>
          {t('playHere')}
        </button>
      </Message>
    );
  } else if (!snapshot) {
    body = (
      <main aria-busy="true" className="grid flex-1 place-items-center px-4">
        <p role="status" className="font-display text-xl font-bold text-white">
          {t('joining')}
        </p>
      </main>
    );
  } else if (snapshot.phase === 'COUNTDOWN') {
    body = <VersusStage snapshot={snapshot} receivedAt={receivedAt} />;
  } else if (snapshot.phase === 'DONE') {
    body = <ResultStage snapshot={snapshot} previousTier={previousTier} />;
  } else {
    body = <QuestionStage matchId={matchId} snapshot={snapshot} receivedAt={receivedAt} />;
  }

  return (
    <ArenaShell>
      {connection === 'reconnecting' && snapshot && snapshot.phase !== 'DONE' ? (
        <p role="status" className="bg-site-orange px-4 py-2 text-center font-display text-sm font-bold text-site-night">
          {t('reconnecting')}
        </p>
      ) : null}
      {body}
    </ArenaShell>
  );
}

function Message({ title, text, children }: { title: string; text: string; children: React.ReactNode }) {
  return (
    <main className="mx-auto grid w-full max-w-md flex-1 content-center px-4 py-10">
      <ArenaPanel className="flex flex-col items-center gap-3 text-center">
        <h1 className="font-display text-xl font-bold">{title}</h1>
        <p className="text-[15px] text-white/85">{text}</p>
        {children}
      </ArenaPanel>
    </main>
  );
}
