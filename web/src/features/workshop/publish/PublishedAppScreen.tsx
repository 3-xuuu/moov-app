'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { ApiError, api } from '@/shared/api/http';
import type { Asset } from '../Designer';
import type { Project } from '../model';
import { RunnerView } from '../RunnerView';
import { appIcon, appIconUrl, APP_TOKEN } from './appIcons';
import { InstallPanel, type InstallPrompt } from './InstallPanel';

export type RunAsset = { id: string; kind: 'IMAGE' | 'AUDIO'; url: string };
export type RunView = { visibility: 'SELF' | 'LINK'; name: string; icon: string; version: number; design: Project['design']; blocks: Project['blocks']; assets: RunAsset[]; sensors?: boolean };

type State =
  | { phase: 'loading' }
  | { phase: 'ready'; view: RunView; assets: Asset[] }
  | { phase: 'error'; reason: 'notFound' | 'login' | 'expired' | 'offline' | 'limited' | 'failed' };

const subscribeStandalone = (onChange: () => void) => {
  const query = window.matchMedia('(display-mode: standalone)');
  query.addEventListener('change', onChange);
  return () => query.removeEventListener('change', onChange);
};
const isStandalone = () => window.matchMedia('(display-mode: standalone)').matches || (navigator as Navigator & { standalone?: boolean }).standalone === true;

/** Phản hồi chạy của app: LINK mở công khai (không đăng nhập); app SELF chỉ chính em mở được, nên 404 công khai thì thử đường của học sinh. */
async function loadView(token: string): Promise<RunView> {
  try {
    return await api.get<RunView>(`/api/public/apps/${token}`);
  } catch (error) {
    if (!(error instanceof ApiError) || error.status !== 404) throw error;
  }
  try {
    return await api.get<RunView>(`/api/student/apps/${token}`);
  } catch (error) {
    // Chưa đăng nhập: link SELF, link đã gỡ và link sai phải trông Y HỆT nhau (không lộ app có tồn tại hay không), nên 401 sau khi đường công khai 404 cũng là "không tìm thấy".
    if (error instanceof ApiError && error.status === 401) throw new ApiError(404, 'APP_NOT_FOUND', '');
    throw error;
  }
}

/**
 * Ảnh và âm thanh tải bằng fetch rồi dùng blob URL: một lần mở app tải đủ mọi file (service worker giữ chúng cho app LINK chạy offline), và `RunnerView`
 * chỉ cần `url`. File lỗi thì bỏ riêng file đó (url null: ảnh hiện khung trống, âm thanh im), không làm hỏng cả app.
 */
export async function loadAssets(view: { assets: RunAsset[] }): Promise<Asset[]> {
  return Promise.all(
    view.assets.map(async (asset): Promise<Asset> => {
      try {
        const res = await fetch(asset.url, { credentials: 'same-origin' });
        if (!res.ok) return { id: asset.id, kind: asset.kind, url: null };
        return { id: asset.id, kind: asset.kind, url: URL.createObjectURL(await res.blob()) };
      } catch {
        return { id: asset.id, kind: asset.kind, url: null };
      }
    }),
  );
}

/**
 * Đăng ký service worker riêng của app (scope `/my-apps/<token>`). Lần mở đầu, các request lấy app và ảnh đã đi TRƯỚC khi service worker kịp điều khiển trang nên
 * chưa được giữ lại: sau khi nó nhận trang (`controllerchange`, nó gọi `clients.claim()`) hỏi lại một lượt qua nó, để cài app xong là chạy offline được ngay, không phải
 * mở thêm lần nữa. Chỉ app LINK (đường công khai) được giữ offline; app SELF không bao giờ qua cache.
 */
async function registerOffline(token: string, view: RunView, alreadyControlled: boolean) {
  try {
    await navigator.serviceWorker.register('/my-apps/sw.js', { scope: `/my-apps/${token}` });
    await navigator.serviceWorker.ready;
    // Trang đã do chính service worker của app điều khiển từ đầu (lần mở sau): mọi request vừa qua nó nên đã được giữ, không hỏi lại (đỡ hạn mức đọc công khai).
    if (view.visibility !== 'LINK' || alreadyControlled) return;
    const warm = () => {
      // Cả file tĩnh của trang (script, kiểu dáng, icon) đã tải trước khi service worker nhận trang: hỏi lại, thường trúng cache của trình duyệt nên gần như không tốn mạng.
      const files = performance
        .getEntriesByType('resource')
        .map((entry) => new URL(entry.name))
        .filter((url) => url.origin === window.location.origin && /^\/(_next\/static|app-icons)\//.test(url.pathname))
        .map((url) => url.pathname + url.search);
      const own = [`/api/public/apps/${token}`, ...view.assets.map((asset) => asset.url).filter((url) => url.startsWith('/api/public/'))];
      for (const url of [...own, ...files]) void fetch(url, { credentials: 'same-origin' }).catch(() => undefined);
    };
    // Chỉ làm nóng khi người điều khiển trang là service worker CỦA APP: học sinh đã có `/sw.js` gốc của app học sinh thì lúc này nó vẫn là controller cho tới khi `clients.claim()` của bản mới chạy.
    const mine = () => navigator.serviceWorker.controller?.scriptURL.endsWith('/my-apps/sw.js') === true;
    if (mine()) warm();
    else
      navigator.serviceWorker.addEventListener('controllerchange', function onChange() {
        if (!mine()) return;
        navigator.serviceWorker.removeEventListener('controllerchange', onChange);
        warm();
      });
  } catch {
    // trình duyệt cũ, chế độ riêng tư: app vẫn chạy khi có mạng
  }
}

/**
 * Trang app của em (`/my-apps/<token>`, E2): chạy dự án đã xuất bản bằng chính `RunnerView` của Xưởng App. Không có menu, không biệt danh,
 * không dữ liệu nào của em ngoài chính app. Đăng ký service worker riêng của app (scope `/my-apps/<token>`) để app LINK chạy offline.
 */
export function PublishedAppScreen({ token }: { token: string }) {
  const t = useTranslations('student.learn.appBuilder.published');
  const [state, setState] = useState<State>({ phase: 'loading' });
  const [attempt, setAttempt] = useState(0);
  const urls = useRef<string[]>([]);
  const standalone = useSyncExternalStore(subscribeStandalone, isStandalone, () => false);
  const [prompt, setPrompt] = useState<InstallPrompt | null>(null);

  const release = useCallback(() => {
    for (const url of urls.current) URL.revokeObjectURL(url);
    urls.current = [];
  }, []);

  useEffect(() => {
    if (!APP_TOKEN.test(token)) return;
    let cancelled = false;
    // Trước khi tải: trang đã do service worker của app điều khiển chưa (lần mở thứ hai trở đi)?
    const controlledAtStart = 'serviceWorker' in navigator && navigator.serviceWorker.controller?.scriptURL.endsWith('/my-apps/sw.js') === true;
    void (async () => {
      try {
        const view = await loadView(token);
        const assets = await loadAssets(view);
        const blobs = assets.flatMap((asset) => (asset.url ? [asset.url] : []));
        if (cancelled) {
          for (const url of blobs) URL.revokeObjectURL(url);
          return;
        }
        release();
        urls.current = blobs;
        setState({ phase: 'ready', view, assets });
        // Service worker chỉ cần khi đã có app để chạy; lỗi đăng ký (trình duyệt cũ, chế độ riêng tư) không ảnh hưởng việc chạy.
        if ('serviceWorker' in navigator) void registerOffline(token, view, controlledAtStart);
      } catch (error) {
        if (cancelled) return;
        const reason = !(error instanceof ApiError)
          ? 'offline'
          : error.status === 404
            ? 'notFound'
            : error.status === 401
              ? 'login'
              : error.status === 403
                ? 'expired'
                : error.status === 429
                  ? 'limited'
                  : 'failed';
        setState({ phase: 'error', reason });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [token, attempt, release]);

  useEffect(() => release, [release]);

  useEffect(() => {
    const onPrompt = (event: Event) => {
      event.preventDefault();
      setPrompt(event as InstallPrompt);
    };
    const onInstalled = () => setPrompt(null);
    window.addEventListener('beforeinstallprompt', onPrompt);
    window.addEventListener('appinstalled', onInstalled);
    return () => {
      window.removeEventListener('beforeinstallprompt', onPrompt);
      window.removeEventListener('appinstalled', onInstalled);
    };
  }, []);

  const install = useCallback(() => {
    if (!prompt) return;
    // Mỗi sự kiện chỉ gọi `prompt()` được một lần: xong (cài hay từ chối) thì bỏ, panel quay về hướng dẫn qua menu.
    void prompt.prompt().then(() => prompt.userChoice).finally(() => setPrompt(null));
  }, [prompt]);

  if (!APP_TOKEN.test(token) || (state.phase === 'error' && state.reason === 'notFound')) {
    // Cùng một màn (kèm lối đăng nhập) cho link sai, đã gỡ và app SELF của người khác: chủ app hết phiên vẫn tìm được đường vào.
    return (
      <Message title={t('notFoundTitle')} body={t('notFound')}>
        <Link href="/" className="font-semibold text-accent-ink underline">
          {t('signIn')}
        </Link>
      </Message>
    );
  }
  if (state.phase === 'loading') return <div className="mx-auto h-[70vh] max-w-sm animate-pulse rounded-[var(--radius-card)] bg-raised motion-reduce:animate-none" aria-busy="true" />;
  if (state.phase === 'error') {
    return (
      <Message title={t('errorTitle')} body={t(`error.${state.reason}`)}>
        {state.reason === 'login' ? (
          <Link href="/" className="font-semibold text-accent-ink underline">
            {t('signIn')}
          </Link>
        ) : (
          <button type="button" onClick={() => { setState({ phase: 'loading' }); setAttempt((n) => n + 1); }} className="min-h-11 rounded-lg border border-control px-4 font-semibold hover:bg-raised">
            {t('retry')}
          </button>
        )}
      </Message>
    );
  }

  const { view, assets } = state;
  const project: Project = { design: view.design, blocks: view.blocks };
  return (
    <main className={standalone ? 'flex min-h-dvh flex-col' : 'mx-auto flex min-h-dvh max-w-sm flex-col gap-3 px-3 py-4'}>
      {standalone ? null : (
        <header className="flex items-center gap-3">
          {/* eslint-disable-next-line @next/next/no-img-element -- icon PNG dựng sẵn cỡ cố định, không cần tối ưu */}
          <img src={appIconUrl(view.icon, 192)} alt="" width={40} height={40} className="size-10 rounded-xl" style={{ backgroundColor: appIcon(view.icon).color }} />
          <h1 className="min-w-0 flex-1 truncate font-display text-lg font-bold">{view.name}</h1>
        </header>
      )}
      <RunnerView project={project} assets={assets} storage={`app:${token}`} sensorsAllowed={view.sensors === true} fill={standalone} />
      <InstallPanel prompt={prompt} onInstall={install} selfApp={view.visibility === 'SELF'} />
    </main>
  );
}

function Message({ title, body, children }: { title: string; body: string; children?: React.ReactNode }) {
  return (
    <main className="mx-auto flex min-h-dvh max-w-sm flex-col items-center justify-center gap-3 px-6 text-center">
      <h1 className="font-display text-xl font-bold">{title}</h1>
      <p role="status" className="text-muted">{body}</p>
      {children}
    </main>
  );
}
