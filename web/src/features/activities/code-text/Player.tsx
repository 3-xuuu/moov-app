'use client';

import dynamic from 'next/dynamic';
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useRef, useState } from 'react';
import { BlockView } from '../BlockView';
import type { PlayerProps } from '../player';
import { CodeDebugPanel } from './CodeDebugPanel';
import { runCode, stopRunner, type TestRun } from './runnerHost';

// CodeMirror và bộ chạy mã chỉ bài này cần: nạp khi bài mở, không đưa vào gói chung của app học sinh.
const CodeEditor = dynamic(() => import('./CodeEditor'), { ssr: false, loading: () => <div className="h-[260px] animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none" /> });

/**
 * Cùng luật chuẩn hoá với api (`ActivityScorer.normalizeOutput`): kiểu xuống dòng và khoảng trắng thừa cuối dòng, cuối đầu ra không có nghĩa. Tập ký tự bỏ là CỐ ĐỊNH
 * (dấu cách, tab, VT, FF; thêm xuống dòng ở cuối đầu ra) vì `trimEnd` của JS bỏ cả NBSP còn `stripTrailing` của Java thì không: hai bên phải giống từng ký tự.
 */
export function normalizeOutput(text: string): string {
  return text
    .replace(/\r\n?/g, '\n')
    .split('\n')
    .map((line) => line.replace(/[ \t\v\f]+$/, ''))
    .join('\n')
    .replace(/[ \t\v\f\n]+$/, '');
}

type RunState = { status: 'idle' } | { status: 'running'; runs: (TestRun | undefined)[] } | { status: 'done'; runs: TestRun[] } | { status: 'unavailable' };

/**
 * Bài lập trình bằng chữ (B27, U19). Em viết mã, bấm Chạy: mã chạy trong iframe sandbox (`runnerHost`), từng test cho ra một đầu ra. Nộp bài gửi `{code, outputs[]}`;
 * server so đầu ra với đáp án nó giữ (không chạy mã). Sửa mã thì kết quả chạy cũ không còn đúng nên phải chạy lại mới nộp được. Test ẩn: em thấy đầu vào, không thấy
 * đầu ra mong đợi; qua hay trượt chỉ biết sau khi nộp. Có kết quả từ server (đã nộp) thì hiện đúng sai của server.
 */
export function CodeTextPlayer({ activity, feedback, onChange, context }: PlayerProps<'CODE_TEXT'>) {
  const t = useTranslations('student.learn.codeText');
  const done = feedback !== null;
  const [code, setCode] = useState(activity.starterCode);
  const [state, setState] = useState<RunState>({ status: 'idle' });
  // Mã và lỗi của lần chạy xong gần nhất: panel "Nhờ AI" ở lại (giữ lời giải thích đã trả tiền) khi em chạy lại đúng mã đó, chỉ mất khi mã đổi.
  const [ran, setRan] = useState<{ code: string; error: string; failedTests: { testId: string; output: string }[] } | null>(null);
  const abort = useRef<AbortController | null>(null);

  useEffect(
    () => () => {
      abort.current?.abort();
      stopRunner();
    },
    [],
  );

  const edit = useCallback(
    (next: string) => {
      setCode(next);
      // Kết quả chạy cũ là của mã cũ: bỏ, và chưa nộp được cho tới khi chạy lại.
      abort.current?.abort();
      setState({ status: 'idle' });
      onChange(null);
    },
    [onChange],
  );

  async function run() {
    if (code.trim() === '') return;
    const controller = new AbortController();
    abort.current = controller;
    setState({ status: 'running', runs: new Array(activity.tests.length).fill(undefined) });
    try {
      const runs = await runCode({
        language: activity.language,
        code,
        inputs: activity.tests.map((test) => test.input),
        limitSeconds: activity.timeLimitSeconds,
        signal: controller.signal,
        onTest: (index, result) => setState((old) => (old.status === 'running' ? { status: 'running', runs: old.runs.map((entry, i) => (i === index ? result : entry)) } : old)),
      });
      setState({ status: 'done', runs });
      // Test KHÔNG ẨN (có đầu ra mong đợi công khai) mà mã chạy xong và ra khác: gửi AI kèm mã test và đầu ra thật (tối đa 5; api tự tra đầu vào, đầu ra mong đợi).
      const failedTests = activity.tests
        .flatMap((test, index) => {
          const run = runs[index];
          const failed = test.expected !== null && !test.hidden && run && !run.timedOut && run.error === null && normalizeOutput(run.output ?? '') !== normalizeOutput(test.expected);
          return failed ? [{ testId: test.id, output: (run.output ?? '').slice(0, 2000) }] : [];
        })
        .slice(0, 5);
      setRan({ code, error: runs.find((entry) => entry.error !== null)?.error ?? (runs.some((entry) => entry.timedOut) ? 'timeout' : ''), failedTests });
      onChange({ code, outputs: runs.map((entry) => (entry.timedOut || entry.error !== null ? null : entry.output)) });
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') return;
      setState({ status: 'unavailable' });
    }
  }

  function stop() {
    abort.current?.abort();
    setState({ status: 'idle' });
    onChange(null);
  }

  const running = state.status === 'running';
  const runs: (TestRun | undefined)[] = state.status === 'running' || state.status === 'done' ? state.runs : [];
  const server = feedback?.codeText ?? null;
  const input = activity.language === 'PYTHON' ? t('ioPython') : t('ioJavascript');

  return (
    <div className="flex flex-col gap-4">
      <BlockView blocks={activity.prompt} />
      <p className="text-sm text-muted">
        <span className="font-semibold text-ink">{activity.language === 'PYTHON' ? 'Python' : 'JavaScript'}</span> · {t('limit', { seconds: activity.timeLimitSeconds })} · {input}
      </p>
      <CodeEditor value={code} onChange={edit} language={activity.language} readOnly={done} ariaLabel={t('editor')} />
      <div className="flex flex-wrap gap-2">
        <button type="button" disabled={done || running || code.trim() === ''} onClick={() => void run()} className={BTN_PRIMARY}>
          {running ? t('running') : t('run')}
        </button>
        {running ? (
          <button type="button" onClick={stop} className={BTN}>
            {t('stop')}
          </button>
        ) : null}
      </div>
      <div role="status" aria-live="polite" className="min-h-6 text-[15px]">
        {state.status === 'unavailable' ? <p className="font-medium text-negative">{t('unavailable')}</p> : null}
        {state.status === 'idle' && !done ? <p className="text-muted">{t('needRun')}</p> : null}
        {server ? (
          <p className={`font-medium ${server.every((entry) => entry.passed) ? 'text-positive' : 'text-negative'}`}>{t('serverSummary', { passed: server.filter((entry) => entry.passed).length, total: server.length })}</p>
        ) : null}
      </div>
      {context && ran && ran.code === code ? <CodeDebugPanel key={code} courseId={context.courseId} activityId={context.activityId} code={code} error={ran.error} failedTests={ran.failedTests} /> : null}
      <ol className="flex flex-col gap-3" aria-label={t('tests')}>
        {activity.tests.map((test, index) => {
          const result = runs[index];
          const serverResult = server?.find((entry) => entry.id === test.id) ?? null;
          const expected = test.expected ?? serverResult?.expected ?? null;
          // Đúng sai: của server khi đã nộp; còn không thì chỉ so ở máy được với test có đầu ra mong đợi công khai.
          const passed = serverResult ? serverResult.passed : result && !result.timedOut && result.error === null && test.expected !== null ? normalizeOutput(result.output ?? '') === normalizeOutput(test.expected) : null;
          return (
            <li key={test.id} className="rounded-[var(--radius-card)] border-2 border-control bg-surface p-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="font-semibold">{t('testN', { n: index + 1 })}</span>
                <span className={`text-sm font-semibold ${passed === true ? 'text-positive' : passed === false ? 'text-negative' : 'text-muted'}`}>
                  {passed === true ? t('passed') : passed === false ? t('failed') : test.hidden ? t('hidden') : running && !result ? t('waiting') : ''}
                </span>
              </div>
              <Labeled label={t('input')} text={test.input === '' ? t('noInput') : test.input} />
              {expected !== null ? <Labeled label={t('expected')} text={expected} /> : null}
              {result ? (
                <Labeled
                  label={t('yourOutput')}
                  text={result.timedOut ? t('timedOut', { seconds: activity.timeLimitSeconds }) : result.error !== null ? result.error : result.output === '' ? t('noOutput') : (result.output ?? '')}
                  tone={result.timedOut || result.error !== null ? 'error' : undefined}
                />
              ) : null}
            </li>
          );
        })}
      </ol>
    </div>
  );
}

function Labeled({ label, text, tone }: { label: string; text: string; tone?: 'error' }) {
  return (
    <div className="mt-2">
      <p className="text-xs font-semibold uppercase tracking-wide text-muted">{label}</p>
      <pre data-no-lookup className={`mt-0.5 max-h-40 overflow-auto whitespace-pre-wrap break-words rounded-lg bg-raised p-2 font-mono text-sm ${tone === 'error' ? 'text-negative' : ''}`}>{text}</pre>
    </div>
  );
}

const BTN = 'inline-flex h-12 min-w-24 items-center justify-center rounded-[var(--radius-control)] border-2 border-control bg-surface px-4 text-base font-semibold transition-colors hover:bg-raised disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent';
const BTN_PRIMARY = 'inline-flex h-12 min-w-24 items-center justify-center rounded-[var(--radius-control)] bg-primary px-5 text-base font-semibold text-white transition-colors hover:bg-black disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent';
