'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useRef, useSyncExternalStore } from 'react';
import { WORLDS, type WorldSlug } from '@/shared/worlds';
import { useOfflineStudentId } from '../../offline/useOfflineStudent';
import { CheckIcon, PictureIcon, XIcon } from '../hub/icons';
import { FOCUS } from '../hub/styles';
import { readScene, sceneToShow, subscribeScene, writeScene, type SceneChoice } from './choice';

const thumb = (slug: WorldSlug) => `/site/scene/${slug}-sm.webp`;

function useScene(): SceneChoice | null {
  const studentId = useOfflineStudentId();
  return useSyncExternalStore(subscribeScene, () => readScene(studentId), () => null);
}

const saveDataNow = () => (navigator as Navigator & { connection?: { saveData?: boolean } }).connection?.saveData === true;
const never = () => () => undefined;

/** Cảnh đang hiện trên máy này (theo khoá hoặc theo em chọn), null là nền trơn. Thẻ theo màu cảnh dùng cùng giá trị này (`sceneVars`). */
export function useSceneSlug(world: WorldSlug | null): WorldSlug | null {
  const choice = useScene();
  const saveData = useSyncExternalStore(never, saveDataNow, () => false);
  return sceneToShow(choice, world, saveData);
}

/**
 * Tranh thế giới mờ phía sau thẻ câu hỏi (Nhóm 14, U4; ảnh dựng bằng `scripts/build-scene.py`). Chỉ để trang trí: chữ của bài luôn nằm trên thẻ trắng đục, đừng đặt chữ thẳng lên nền này.
 * Khung cha phải có `isolate`: lớp này nằm ở z âm, không có `isolate` thì nó chui xuống dưới nền trang. Cao `lvh` để không giật khi thanh địa chỉ của điện thoại co lại.
 */
export function SceneBackdrop({ world }: { world: WorldSlug | null }) {
  const slug = useSceneSlug(world);
  if (!slug) return null;
  return (
    <img
      key={slug}
      src={`/site/scene/${slug}.webp`}
      srcSet={`${thumb(slug)} 960w, /site/scene/${slug}.webp 1920w`}
      sizes="100vw"
      alt=""
      aria-hidden="true"
      width={1920}
      height={1080}
      decoding="async"
      draggable={false}
      data-scene={slug}
      className="pointer-events-none fixed inset-x-0 top-0 -z-10 h-lvh w-full max-w-none object-cover select-none"
    />
  );
}

/** Nút "Hình nền" ở thanh trên và bảng chọn: theo khoá, 8 cảnh, nền trơn. Bấm là đổi ngay phía sau, nhớ theo từng em trên máy này. `tone` theo màu thanh chứa nút. */
export function ScenePicker({ world, tone = 'light' }: { world: WorldSlug | null; tone?: 'light' | 'dark' }) {
  const t = useTranslations('student.scene');
  const tw = useTranslations('student.worlds');
  const studentId = useOfflineStudentId();
  const choice = useScene() ?? 'course';
  const dialog = useRef<HTMLDialogElement>(null);
  if (!studentId) return null;
  const options: { value: SceneChoice; label: string; image: WorldSlug | null }[] = [
    { value: 'course', label: t('course'), image: world },
    { value: 'plain', label: t('plain'), image: null },
    ...WORLDS.map((entry) => ({ value: entry.slug, label: tw(entry.slug), image: entry.slug })),
  ];
  return (
    <>
      <button
        type="button"
        aria-haspopup="dialog"
        aria-label={t('open')}
        title={t('open')}
        onClick={() => dialog.current?.showModal()}
        className={`grid size-12 shrink-0 touch-manipulation place-items-center rounded-2xl border-2 ${
          tone === 'dark' ? 'border-white/30 text-white focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-white' : `border-site-lift bg-white text-site-ink shadow-[0_3px_0_var(--site-lift)] ${FOCUS}`
        }`}
      >
        <PictureIcon size={22} />
      </button>
      <dialog
        ref={dialog}
        aria-label={t('title')}
        // Bấm ra nền tối cũng đóng: chỉ khi đích là chính `<dialog>`.
        onClick={(event) => {
          if (event.target === event.currentTarget) dialog.current?.close();
        }}
        className="m-auto max-h-[88dvh] w-[min(94vw,640px)] overflow-y-auto overscroll-contain rounded-3xl border-2 border-site-lift bg-white p-0 text-site-ink backdrop:bg-black/40 max-sm:mb-0 max-sm:w-full max-sm:max-w-none max-sm:rounded-b-none"
      >
        <div className="px-4 pt-3 pb-[max(env(safe-area-inset-bottom),1.25rem)] sm:px-6">
          <div className="flex items-center justify-between gap-3">
            <h2 className="font-display text-xl font-bold">{t('title')}</h2>
            <button type="button" aria-label={t('close')} onClick={() => dialog.current?.close()} className={`grid size-12 shrink-0 touch-manipulation place-items-center rounded-full text-site-text-2 ${FOCUS}`}>
              <XIcon size={22} />
            </button>
          </div>
          <ul className="mt-2 grid grid-cols-2 gap-3 sm:grid-cols-3">
            {options.map(({ value, label, image }) => {
              const on = value === choice;
              return (
                <li key={value}>
                  <button
                    type="button"
                    aria-pressed={on}
                    onClick={() => writeScene(studentId, value)}
                    className={`relative block w-full touch-manipulation overflow-hidden rounded-2xl border-[3px] bg-white text-left ${on ? 'border-site-orange' : 'border-site-lift'} ${FOCUS}`}
                  >
                    {image ? <img src={thumb(image)} alt="" width={960} height={540} loading="lazy" decoding="async" className="aspect-video w-full object-cover" /> : <span aria-hidden="true" className="block aspect-video w-full bg-site-paper" />}
                    <span className="block px-3 py-2 font-display text-[15px] leading-tight font-bold">{label}</span>
                    {on ? (
                      <span aria-hidden="true" className="absolute top-2 right-2 grid size-7 place-items-center rounded-full bg-site-orange text-site-night">
                        <CheckIcon size={16} />
                      </span>
                    ) : null}
                  </button>
                </li>
              );
            })}
          </ul>
        </div>
      </dialog>
    </>
  );
}
