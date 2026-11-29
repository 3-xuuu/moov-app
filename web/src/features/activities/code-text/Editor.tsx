'use client';

import dynamic from 'next/dynamic';
import { useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { BlocksEditor, Checkbox, ExplanationField, ItemCard, RowControls, TextArea, TextInput, moved } from '../editor/fields';
import { CODE_IO_MAX, CODE_MAX, CODE_TESTS_MAX, newCodeTest, type EditorProps } from '../editor/model';
import { normalizeOutput } from './Player';
import { runCode, stopRunner, type TestRun } from './runnerHost';

const CodeEditor = dynamic(() => import('./CodeEditor'), { ssr: false, loading: () => <div className="h-[260px] animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none" /> });

type Content = EditorProps<'CODE_TEXT'>['content'];

/**
 * CODE_TEXT (A13): giáo viên viết đề, mã khởi đầu, bộ test (đầu vào, đầu ra mong đợi, ẩn hay không) và lời giải mẫu. Server KHÔNG chạy mã nên không kiểm được bộ test:
 * "Chạy lời giải mẫu" chạy nó trên trình duyệt (cùng bộ chạy sandbox với học sinh), và CHỈ KHI lời giải mẫu qua hết bộ test thì bài mới lưu được (`verified`). "Điền đầu ra
 * từ lời giải mẫu" điền đầu ra mong đợi bằng chính kết quả của lời giải. Lời giải mẫu là đáp án: chỉ Studio thấy, học sinh không bao giờ nhận.
 */
export function CodeTextEditor({ content, onChange }: EditorProps<'CODE_TEXT'>) {
  const t = useTranslations('centerAdmin.activityEditor.codeText');
  const [runs, setRuns] = useState<(TestRun | undefined)[] | null>(null);
  const [running, setRunning] = useState(false);
  const [unavailable, setUnavailable] = useState(false);
  const abort = useRef<AbortController | null>(null);
  // Bản nội dung mới nhất: lúc chạy xong (có thể sau cả chục giây tải bộ chạy) giáo viên có thể đã sửa đề hay mã khởi đầu, không được ghi đè bằng bản cũ.
  const latest = useRef(content);
  useEffect(() => {
    latest.current = content;
  });
  useEffect(
    () => () => {
      abort.current?.abort();
      stopRunner();
    },
    [],
  );

  /** Sửa phần liên quan tới kết quả chạy (ngôn ngữ, bộ test, lời giải mẫu, giờ): kết quả cũ và dấu "đã kiểm" không còn đúng. */
  function change(next: Content) {
    abort.current?.abort();
    setRuns(null);
    onChange({ ...next, verified: false });
  }

  function setTest(index: number, patch: Partial<Content['tests'][number]>) {
    change({ ...content, tests: content.tests.map((test, i) => (i === index ? { ...test, ...patch } : test)) });
  }

  async function runSample(fill: boolean) {
    const controller = new AbortController();
    abort.current = controller;
    const seconds = /^\d+$/.test(content.timeLimitSeconds.trim()) ? Math.min(10, Math.max(1, Number(content.timeLimitSeconds.trim()))) : 3;
    setUnavailable(false);
    setRunning(true);
    setRuns(new Array(content.tests.length).fill(undefined));
    try {
      const result = await runCode({
        language: content.language,
        code: content.sampleSolution,
        inputs: content.tests.map((test) => test.input),
        limitSeconds: seconds,
        signal: controller.signal,
        onTest: (index, run) => setRuns((old) => (old ? old.map((entry, i) => (i === index ? run : entry)) : old)),
      });
      setRuns(result);
      const clean = result.every((run) => !run.timedOut && run.error === null);
      if (fill && clean) {
        // Điền đầu ra mong đợi bằng kết quả của lời giải: lời giải qua bộ test theo định nghĩa.
        const current = latest.current;
        onChange({ ...current, tests: current.tests.map((test, i) => ({ ...test, expected: normalizeOutput(result[i]?.output ?? '') })), verified: true });
      } else {
        const current = latest.current;
        onChange({ ...current, verified: result.every((run, i) => !run.timedOut && run.error === null && normalizeOutput(run.output ?? '') === normalizeOutput(current.tests[i]?.expected ?? '\u0000')) });
      }
    } catch (error) {
      if (!(error instanceof DOMException && error.name === 'AbortError')) setUnavailable(true);
    } finally {
      setRunning(false);
    }
  }

  const canRun = !running && content.sampleSolution.trim() !== '' && content.tests.length > 0;
  const passedAll = runs !== null && !running && content.verified;

  return (
    <div className="flex flex-col gap-5">
      <BlocksEditor label={t('prompt')} blocks={content.prompt} onChange={(prompt) => onChange({ ...content, prompt })} />

      <section className="flex flex-col gap-3">
        <div role="radiogroup" aria-label={t('language')} className="flex flex-wrap gap-2">
          {(['PYTHON', 'JAVASCRIPT'] as const).map((language) => (
            <button
              key={language}
              type="button"
              role="radio"
              aria-checked={content.language === language}
              onClick={() => change({ ...content, language })}
              className={`h-10 rounded-[var(--radius-control)] border px-4 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                content.language === language ? 'border-primary bg-primary text-white' : 'border-control bg-surface hover:bg-raised'
              }`}
            >
              {language === 'PYTHON' ? 'Python' : 'JavaScript'}
            </button>
          ))}
        </div>
        <p className="text-xs text-muted">{content.language === 'PYTHON' ? t('ioPython') : t('ioJavascript')}</p>
        <div className="sm:max-w-xs">
          <TextInput label={t('timeLimit')} hint={t('timeLimitHint')} inputMode="numeric" maxLength={2} value={content.timeLimitSeconds} onChange={(timeLimitSeconds) => change({ ...content, timeLimitSeconds })} />
        </div>
      </section>

      <section className="flex flex-col gap-2">
        <h3 className="text-sm font-semibold">{t('starter')}</h3>
        <p className="text-xs text-muted">{t('starterHint')}</p>
        <CodeEditor value={content.starterCode} onChange={(starterCode) => onChange({ ...content, starterCode })} language={content.language} ariaLabel={t('starterEditor')} />
      </section>

      <section className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold">{t('testsTitle', { max: CODE_TESTS_MAX })}</h3>
        <p className="text-xs text-muted">{t('testsHint')}</p>
        <ul className="flex flex-col gap-3">
          {content.tests.map((test, index) => {
            const run = runs?.[index];
            const ok = run && !run.timedOut && run.error === null && normalizeOutput(run.output ?? '') === normalizeOutput(test.expected);
            return (
              <ItemCard
                key={test._k}
                title={t('testN', { n: index + 1 })}
                controls={<RowControls index={index} length={content.tests.length} label={t('testN', { n: index + 1 })} onMove={(from, to) => change({ ...content, tests: moved(content.tests, from, to) })} onRemove={() => change({ ...content, tests: content.tests.filter((_, i) => i !== index) })} />}
              >
                <TextArea label={t('input')} rows={2} maxLength={CODE_IO_MAX} value={test.input} onChange={(input) => setTest(index, { input })} />
                <TextArea label={t('expected')} rows={2} maxLength={CODE_IO_MAX} value={test.expected} onChange={(expected) => setTest(index, { expected })} />
                <Checkbox label={t('hidden')} checked={test.hidden} onChange={(hidden) => setTest(index, { hidden })} />
                {run ? (
                  <div role="status" className="text-sm">
                    <p className={ok ? 'font-medium text-positive' : 'font-medium text-negative'}>{ok ? t('sampleOk') : t('sampleBad')}</p>
                    <pre className="mt-1 max-h-32 overflow-auto whitespace-pre-wrap break-words rounded-lg bg-raised p-2 font-mono text-xs">
                      {run.timedOut ? t('timedOut') : (run.error ?? (run.output === '' ? t('noOutput') : run.output))}
                    </pre>
                  </div>
                ) : null}
              </ItemCard>
            );
          })}
        </ul>
        <button
          type="button"
          disabled={content.tests.length >= CODE_TESTS_MAX}
          onClick={() => change({ ...content, tests: [...content.tests, newCodeTest()] })}
          className="inline-flex h-10 w-fit items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium transition-colors hover:bg-raised disabled:cursor-not-allowed disabled:opacity-50"
        >
          {t('addTest')}
        </button>
      </section>

      <section className="flex flex-col gap-2">
        <h3 className="text-sm font-semibold">{t('solutionTitle')}</h3>
        <p className="text-xs text-muted">{t('solutionHint')}</p>
        <CodeEditor value={content.sampleSolution} onChange={(sampleSolution) => change({ ...content, sampleSolution })} language={content.language} ariaLabel={t('solutionEditor')} />
        <p className="num text-xs text-muted">{t('size', { used: content.sampleSolution.length, max: CODE_MAX })}</p>
        <div className="flex flex-wrap items-center gap-3">
          <button type="button" disabled={!canRun} onClick={() => void runSample(false)} className="inline-flex h-10 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium transition-colors hover:bg-raised disabled:cursor-not-allowed disabled:opacity-50">
            {running ? t('running') : t('runSample')}
          </button>
          <button type="button" disabled={!canRun} onClick={() => void runSample(true)} className="inline-flex h-10 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium transition-colors hover:bg-raised disabled:cursor-not-allowed disabled:opacity-50">
            {t('fillExpected')}
          </button>
          <div role="status" aria-live="polite" className="text-sm">
            {unavailable ? <span className="font-medium text-negative">{t('unavailable')}</span> : null}
            {passedAll ? <span className="font-medium text-positive">{t('verified')}</span> : null}
            {!passedAll && !running && !unavailable ? <span className="text-muted">{content.verified ? t('verified') : t('unverified')}</span> : null}
          </div>
        </div>
      </section>

      <ExplanationField value={content.explanation} onChange={(explanation) => onChange({ ...content, explanation })} />
    </div>
  );
}
