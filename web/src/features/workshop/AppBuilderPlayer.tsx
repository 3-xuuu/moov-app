'use client';

import { useStudentMe } from '@/features/student/ui/useStudentMe';
import dynamic from 'next/dynamic';
import Link from 'next/link';
import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useMemo, useRef, useState, type MutableRefObject } from 'react';
import { ProjectWorkspace } from '../activities/ProjectWorkspace';
import { BlockView } from '@/features/activities/BlockView';
import type { PlayerProps } from '@/features/activities/player';
import { ApiError, api } from '@/shared/api/http';
import type { BlockLabels } from './blocks';
import { Designer } from './Designer';
import { SCREEN, checkBlocks, countBlocks, screensOf, typeOf, type Project } from './model';
import { CodeViewDialog } from '@/shared/codeView/CodeViewDialog';
import { toJavaScript, toPython } from './codeView';
import { PublishDialog } from './publish/PublishDialog';
import { proxyTranslate } from './aiProxy';
import { RunnerView } from './RunnerView';
import { useSensorsAllowed } from './useSensorsAllowed';

const BlocksWorkspace = dynamic(() => import('./BlocksWorkspace'), { ssr: false, loading: () => <div className="h-[420px] animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none" /> });

const SAVE_DELAY_MS = 900;

type Tab = 'design' | 'blocks' | 'run';
type SaveState = 'idle' | 'saving' | 'saved' | 'conflict' | 'error';

/** Chữ trên các khối (i18n `student.learn.appBuilder.blk`), cho cả màn của học sinh và trình soạn Studio. */
export function useWorkshopLabels(): BlockLabels {
  const t = useTranslations('student.learn.appBuilder.blk');
  return useMemo(
    () =>
      Object.fromEntries(
        ['when', 'do', 'declare', 'declareTo', 'set', 'to', 'call', 'if', 'then', 'else', 'repeat', 'times', 'while', 'listAdd', 'listTo', 'true', 'false', 'remainder', 'and', 'or', 'not', 'textLength', 'listLength', 'join', 'random', 'randomTo', 'listCreate', 'listGet', 'dbGet', 'dbFallback', 'dbIn', 'listOf', 'openScreen', 'closeScreen', 'procDef', 'procParams', 'procCall', 'catProc', 'catControl', 'catLogic', 'catMath', 'catText', 'catList', 'catVar', 'catComponents'].map((key) => [key, t(key)]),
      ),
    [t],
  );
}

/** Em đã làm được những gì rubric đòi (tính ở máy, cùng luật với `AppProjects.rubric` ở api; điểm thật do api chấm lúc nộp). */
export function rubricProgress(project: Project, rubric: { requiredComponents: string[]; requiredEvents: string[]; minBlocks: number }) {
  const types = new Set(project.design.components.map((component) => component.type as string));
  const events = new Set(project.blocks.filter((b) => b.type === 'event').map((b) => `${typeOf(project.design, (b as { component: string }).component)}.${(b as { event: string }).event}`));
  const blocks = countBlocks(project.blocks);
  return [
    ...rubric.requiredComponents.map((name) => ({ kind: 'component', name, ok: types.has(name) })),
    ...rubric.requiredEvents.map((name) => ({ kind: 'event', name, ok: events.has(name) })),
    ...(rubric.minBlocks > 0 ? [{ kind: 'blocks', name: String(rubric.minBlocks), ok: blocks >= rubric.minBlocks }] : []),
  ];
}

/**
 * Xưởng App của học sinh (B28, U20, Figma V2-16, V2-17): ba tab Thiết kế, Khối, Chạy. Dự án mở từ dự án đang lưu của em (hoặc dự án mẫu của bài), TỰ LƯU sau khi em dừng sửa
 * (kiểm version: lưu ở nơi khác thì báo và cho tải lại), nộp bài gửi cả dự án và api chấm rubric. "Chạy trên điện thoại" cấp mã `MV-XXXX` để mở dự án ở máy thứ hai. Không có
 * `context` (xem trước ở Studio hay Kho Moov) thì chạy hoàn toàn ở máy, không lưu.
 */
export function AppBuilderPlayer({ activity, feedback, onChange, context, flushRef: outFlushRef, fill }: PlayerProps<'APP_BUILDER'> & { flushRef?: MutableRefObject<(() => Promise<void>) | null> }) {
  const t = useTranslations('student.learn.appBuilder');
  const labels = useWorkshopLabels();
  // Ngăn TinyDB theo CẢ học sinh: máy dùng chung mà phiên hết hạn (không bấm Đăng xuất) thì em sau vẫn không đọc được dữ liệu của em trước.
  const me = useStudentMe();
  const studentId = me.data?.student?.id;
  const done = feedback !== null;
  // `context` là đối tượng mới mỗi lần cha render: chỉ phụ thuộc vào hai id, kẻo mỗi lần render lại tải lại dự án và ghi đè phần em vừa sửa.
  const courseId = context?.courseId;
  const activityId = context?.activityId;
  const online = courseId !== undefined && activityId !== undefined;
  // Cảm biến thật của máy chỉ chạy khi phụ huynh đã bật (K9a). Bản xem trước không có `context` (Studio của giáo viên: người soạn, không phải trẻ em) thì cho dùng.
  const sensorsAllowed = useSensorsAllowed(online) || !online;
  const [project, setProject] = useState<Project | null>(online ? null : activity.template);
  const [tab, setTab] = useState<Tab>('design');
  // Vùng khối đã mở một lần thì GIỮ SỐNG (ẩn bằng CSS khi sang tab khác): dựng lại từ dự án làm mất khối rời, ô trống và vị trí khối em đang ghép dở.
  const [blocksOpened, setBlocksOpened] = useState(false);
  const [reloads, setReloads] = useState(0);
  const [selected, setSelected] = useState<string | null>(null);
  const [screen, setScreen] = useState(SCREEN);
  const [save, setSave] = useState<SaveState>('idle');
  const [saveError, setSaveError] = useState<string | null>(null);
  const [loadError, setLoadError] = useState(false);
  const [info, setInfo] = useState({ loose: 0, holes: 0 });
  const [code, setCode] = useState<{ code: string; expiresAt: string } | null>(null);
  const [codeError, setCodeError] = useState<string | null>(null);
  const [publishOpen, setPublishOpen] = useState(false);
  const [codeOpen, setCodeOpen] = useState(false);
  const tCode = useTranslations('student.learn.codeView');
  const version = useRef(0);
  const latest = useRef<Project | null>(null);
  const timer = useRef<number | null>(null);
  const saving = useRef(false);
  const dirty = useRef(false);
  /** Lần lưu gần nhất thất bại (kể cả dự án sai luật, lúc đó `dirty` đã về false): không xuất bản được bản cũ hơn bản em đang thấy. */
  const lastSaveFailed = useRef(false);

  // Mở dự án đang lưu (hoặc mẫu).
  useEffect(() => {
    if (!online) return;
    let cancelled = false;
    void api
      .get<{ version: number; design: Project['design']; blocks: Project['blocks'] }>(`/api/student/courses/${courseId}/activities/${activityId}/project`)
      .then((loaded) => {
        if (cancelled) return;
        version.current = loaded.version;
        latest.current = { design: loaded.design, blocks: loaded.blocks };
        setProject(latest.current);
      })
      .catch(() => !cancelled && setLoadError(true));
    return () => {
      cancelled = true;
    };
  }, [online, courseId, activityId]);

  // Hàm lưu mới nhất, gọi qua ref để hẹn giờ và lúc rời màn hình luôn dùng bản hiện tại.
  const flushRef = useRef<() => Promise<void>>(async () => undefined);
  const conflict = useRef(false);
  // Lần lưu đang bay (nếu có): xuất bản và mã chạy thử phải CHỜ nó, không được đọc cờ `dirty` giữa chừng (lúc đó `dirty` đã tạm false dù chưa lưu xong).
  const inflight = useRef<Promise<void> | null>(null);
  useEffect(() => {
    const save = async () => {
      const snapshot = latest.current;
      if (!snapshot) return;
      saving.current = true;
      dirty.current = false;
      setSave('saving');
      try {
        const result = await api.put<{ version: number }>(`/api/student/courses/${courseId}/activities/${activityId}/project`, { version: version.current, design: snapshot.design, blocks: snapshot.blocks });
        version.current = result.version;
        lastSaveFailed.current = false;
        setSave(dirty.current ? 'saving' : 'saved');
        setSaveError(null);
      } catch (error) {
        lastSaveFailed.current = true;
        if (error instanceof ApiError && error.code === 'PROJECT_VERSION_CONFLICT') {
          conflict.current = true;
          setSave('conflict');
        } else if (error instanceof ApiError && error.code === 'PROJECT_INVALID') {
          // Dự án đang sửa dở sai luật (ví dụ hai trình xử lý cho cùng sự kiện): giữ ở máy, báo lý do, thử lại khi em sửa tiếp.
          setSave('error');
          setSaveError(error.message);
        } else {
          setSave('error');
          setSaveError(null);
          dirty.current = true;
        }
      } finally {
        saving.current = false;
        if (dirty.current && !conflict.current) timer.current = window.setTimeout(() => void flushRef.current(), SAVE_DELAY_MS);
      }
    };
    flushRef.current = () => {
      if (saving.current) return inflight.current ?? Promise.resolve();
      if (!online || !latest.current || !dirty.current || conflict.current) return Promise.resolve();
      const run = save().finally(() => {
        if (inflight.current === run) inflight.current = null;
      });
      inflight.current = run;
      return run;
    };
  }, [online, courseId, activityId]);

  /** Lưu cho tới khi không còn gì chờ: đợi lần lưu đang bay, rồi lưu tiếp phần em sửa trong lúc đó (tối đa vài vòng). */
  async function saveNow() {
    for (let round = 0; round < 5; round += 1) {
      if (timer.current !== null) window.clearTimeout(timer.current);
      if (inflight.current) await inflight.current;
      if (!dirty.current || conflict.current || !online) break;
      await flushRef.current();
    }
    if (timer.current !== null) window.clearTimeout(timer.current);
  }

  // Phòng thi (K5c phần B) gọi hàm này để lưu nốt dự án trước khi sang phần kế hay nộp đề.
  const saveNowRef = useRef(saveNow);
  useEffect(() => {
    saveNowRef.current = saveNow;
  });
  useEffect(() => {
    if (!outFlushRef) return;
    outFlushRef.current = () => saveNowRef.current();
    return () => {
      outFlushRef.current = null;
    };
  }, [outFlushRef]);

  useEffect(
    () => () => {
      if (timer.current !== null) window.clearTimeout(timer.current);
      // Rời màn hình: lưu nốt thay đổi chưa lưu (không chờ).
      void flushRef.current();
    },
    [],
  );

  const update = useCallback(
    (next: Project) => {
      latest.current = next;
      setProject(next);
      if (!online) return;
      dirty.current = true;
      if (timer.current !== null) window.clearTimeout(timer.current);
      timer.current = window.setTimeout(() => void flushRef.current(), SAVE_DELAY_MS);
    },
    [online],
  );

  const check = project ? checkBlocks(project) : { errors: 0, warnings: 0 };
  const blocked = !project || check.errors > 0;
  // `onChange` của cha có thể đổi định danh mỗi lần render: giữ bản mới nhất trong ref để báo câu trả lời CHỈ khi dự án đổi (nếu không sẽ lặp vô hạn).
  const report = useRef(onChange);
  useEffect(() => {
    report.current = onChange;
  });
  useEffect(() => {
    report.current(project && !blocked && !done ? { design: project.design, blocks: project.blocks } : null);
  }, [project, blocked, done]);

  async function reload() {
    if (!online) return;
    conflict.current = false;
    setSave('idle');
    const loaded = await api.get<{ version: number; design: Project['design']; blocks: Project['blocks'] }>(`/api/student/courses/${courseId}/activities/${activityId}/project`);
    version.current = loaded.version;
    latest.current = { design: loaded.design, blocks: loaded.blocks };
    setProject(latest.current);
    // Dựng lại vùng khối từ bản mới (nếu không nó vẫn giữ khối cũ và lần kéo kế tiếp ghi đè bản vừa tải).
    setReloads((n) => n + 1);
  }

  async function phoneCode() {
    if (!online) return;
    setCodeError(null);
    try {
      // Lưu ngay để máy kia thấy bản mới nhất khi mở.
      await saveNow();
      setCode(await api.post<{ code: string; expiresAt: string }>(`/api/student/courses/${courseId}/activities/${activityId}/preview-codes`));
    } catch (error) {
      setCodeError(error instanceof ApiError ? error.message : t('codeFailed'));
    }
  }

  /** Lưu dự án trước khi xuất bản (api chỉ xuất bản dự án đã lưu): không xuất bản được bản cũ khi lưu lỗi hay lệch version. */
  async function prepareToPublish() {
    await saveNow();
    if (conflict.current) throw new ApiError(409, 'PROJECT_VERSION_CONFLICT', '');
    if (dirty.current || saving.current || lastSaveFailed.current) throw new ApiError(0, 'SAVE_FAILED', '');
  }

  if (loadError) return <p role="alert" className="text-negative">{t('loadFailed')}</p>;
  if (!project) return <div className={fill ? 'h-full min-h-0 animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none' : 'h-64 animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none'} aria-busy="true" />;

  const progress = feedback?.appChecks ?? rubricProgress(project, activity.rubric);
  const total = check.warnings + info.loose + info.holes;
  const tabs: Tab[] = ['design', 'blocks', 'run'];
  const extras = (
    <>
      {online && !done ? (
        <section aria-label={t('phone')} className="rounded-lg border border-control bg-surface p-3 text-sm">
          <button type="button" onClick={() => void phoneCode()} className="min-h-11 rounded-lg border border-control px-3 font-medium hover:bg-raised">
            {t('phoneButton')}
          </button>
          {code ? (
            <p className="mt-2">
              {t('phoneCode')} <strong className="num font-display text-lg tracking-widest">{code.code}</strong>. {t('phoneHow')}{' '}
              <Link href="/app-preview" target="_blank" className="font-semibold text-accent-ink underline">
                {t('phoneOpen')}
              </Link>
            </p>
          ) : null}
          {codeError ? <p role="alert" className="mt-2 text-negative">{codeError}</p> : null}
        </section>
      ) : null}

      {online && courseId && activityId ? (
        <section aria-label={t('publish.section')} className="rounded-lg border border-control bg-surface p-3 text-sm">
          <p className="mb-2 text-muted">{t('publish.intro')}</p>
          <button type="button" onClick={() => setPublishOpen(true)} className="min-h-11 rounded-lg border border-control px-3 font-medium hover:bg-raised">
            {t('publish.open')}
          </button>
          {publishOpen ? <PublishDialog courseId={courseId} activityId={activityId} defaultName={t('publish.defaultName')} prepare={prepareToPublish} onClose={() => setPublishOpen(false)} /> : null}
        </section>
      ) : null}
    </>
  );

  return (
    <ProjectWorkspace
      live={Boolean(context)}
      fill={fill}
      aside={
        <>
          <BlockView blocks={activity.prompt} />
          {progress.length > 0 ? (
            <section aria-label={t('rubric')} className="rounded-lg border border-control bg-surface p-3">
              <h3 className="mb-1.5 text-sm font-semibold">{t('rubric')}</h3>
              <ul className="flex flex-col gap-1 text-sm">
                {progress.map((item) => (
                  <li key={`${item.kind}:${item.name}`} className="flex items-start gap-2">
                    <span aria-hidden="true" className={item.ok ? 'text-positive' : 'text-muted'}>{item.ok ? '✓' : '○'}</span>
                    <span>{t(`need.${item.kind}`, { name: item.kind === 'component' ? t(`type.${item.name}`) : item.name })}</span>
                    <span className="sr-only">{item.ok ? t('ok') : t('notYet')}</span>
                  </li>
                ))}
              </ul>
            </section>
          ) : null}
        </>
      }
    >
      <div className={fill ? 'flex h-full min-h-0 flex-col gap-2' : 'flex flex-col gap-4'}>
        <div className="flex shrink-0 flex-wrap items-center gap-2">
          <div role="tablist" aria-label={t('tabs')} className="flex flex-1 gap-1 sm:flex-none">
            {tabs.map((id) => (
              <button
                key={id}
                type="button"
                role="tab"
                aria-selected={tab === id}
                onClick={() => {
                  setTab(id);
                  if (id === 'blocks') setBlocksOpened(true);
                }}
                className={`min-h-11 flex-1 whitespace-nowrap rounded-lg border-b-4 px-3 text-sm font-semibold sm:flex-none sm:px-6 ${tab === id ? 'border-primary bg-accent-soft text-accent-ink' : 'border-transparent bg-surface hover:bg-raised'}`}
              >
                {t(`tab.${id}`)}
              </button>
            ))}
          </div>
          <button type="button" onClick={() => setCodeOpen(true)} className="min-h-11 rounded-lg border border-control bg-surface px-4 text-sm font-semibold hover:bg-raised sm:ml-auto">
            {tCode('open')}
          </button>
          {codeOpen ? <CodeViewDialog title={tCode('titleApp')} sources={{ javascript: toJavaScript(project), python: toPython(project) }} onClose={() => setCodeOpen(false)} /> : null}
        </div>

        <div role="status" aria-live="polite" className="flex shrink-0 flex-wrap items-center gap-x-3 gap-y-1 text-sm">
          {online ? <span className="text-muted">{t(`saveState.${save}`)}</span> : null}
          {saveError ? <span className="text-negative">{saveError}</span> : null}
          {save === 'conflict' ? (
            <button type="button" onClick={() => void reload()} className="font-semibold text-accent-ink underline">
              {t('reload')}
            </button>
          ) : null}
          {done ? null : <span className="num text-muted">{t('checkSummary', { errors: check.errors, warnings: total })}</span>}
          {check.errors > 0 && !done ? <span className="text-negative">{t('fixErrors')}</span> : null}
        </div>

        <div inert={done} className={fill ? 'min-h-0 flex-1 overflow-hidden' : undefined}>
          {tab === 'design' ? (
            <div className={fill ? 'h-full overflow-y-auto' : undefined}>
              <Designer project={project} onChange={update} assets={activity.assets} selected={selected} onSelect={setSelected} picked={screen} onPickScreen={setScreen} />
            </div>
          ) : null}
          {blocksOpened ? (
            <div hidden={tab !== 'blocks'} className={fill ? 'h-full' : undefined}>
              <BlocksWorkspace
                key={`blocks:${reloads}:${project.design.components.map((component) => `${component.id}/${component.type}`).join(',')}:${screensOf(project.design).join('+')}`}
                design={project.design}
                blocks={project.blocks}
                labels={labels}
                fill={fill}
                onBlocks={(blocks, extra) => {
                  setInfo(extra);
                  if (JSON.stringify(blocks) !== JSON.stringify(latest.current?.blocks)) update({ design: (latest.current ?? project).design, blocks });
                }}
                ariaLabel={t('blocksWorkspace')}
              />
            </div>
          ) : null}
          {/* Chờ biết id học sinh (ngăn TinyDB theo em) rồi mới chạy: chạy trước rồi đổi ngăn thì app khởi động lại và mất việc đã làm. */}
          {tab === 'run' && !(online && me.isPending) ? (
            <div className={fill ? 'h-full overflow-y-auto' : undefined}>
              <RunnerView project={project} assets={activity.assets} sensorsAllowed={sensorsAllowed} translate={online ? proxyTranslate : undefined} storage={online && studentId ? `project:${studentId}:${courseId}:${activityId}` : undefined} />
            </div>
          ) : null}
        </div>

        {fill ? (
          <details className="shrink-0 rounded-lg border border-control bg-surface px-3 text-sm">
            <summary className="cursor-pointer py-2 font-semibold">{t('extras')}</summary>
            <div className="flex flex-col gap-2 pb-2">{extras}</div>
          </details>
        ) : (
          extras
        )}
      </div>
    </ProjectWorkspace>
  );
}
