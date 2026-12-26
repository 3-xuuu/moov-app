'use client';

import { useTranslations } from 'next-intl';
import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { AutoReadToggle } from '../readAloud/AutoReadToggle';
import { BlockView } from '../BlockView';
import type { Block } from '../types';
import { GuidedStep } from './GuidedSteps';
import { type Narration } from './NarratorBubble';
import { splitScenes } from './scenes';
import { StoryScene } from './StoryScene';
import { useCalm } from './useCalm';

/**
 * Bài CONTENT dẫn chuyện (có SAY hay STEP): chuỗi màn, mỗi màn một ý (xem `splitScenes`). SAY là lời robot và mở màn mới; khối chữ, ảnh, video, audio đứng sau nó nằm trong màn đó bằng `BlockView`
 * như cũ; STEP là một bước Thử tay, mỗi bước một màn với nút "Tớ làm xong rồi". Bấm nút ở màn cuối thì gọi `onDone` (đã đọc xong, cho phép tiếp bài); người gọi quyết "tiếp bài" là gì.
 */
export function StoryPlayer({ blocks, onDone, finished = false }: { blocks: Block[]; onDone: () => void; /** Đã nộp (có kết quả hay đang xếp hàng): nút "Xong" ở màn cuối ẩn đi, khỏi bấm lần nữa. */ finished?: boolean }) {
  const t = useTranslations('student.story');
  const baseId = useId();
  const scenes = useMemo(() => splitScenes(blocks), [blocks]);
  const [pos, setPos] = useState(0);
  const calm = useCalm();
  const top = useRef<HTMLDivElement>(null);
  const moved = useRef(false);
  const scene = scenes[Math.min(pos, scenes.length - 1)];
  const index = Math.min(pos, scenes.length - 1);

  // Sang màn khác thì kéo về đầu màn (điện thoại: em đã cuộn xuống nút "Tiếp" của màn trước). Lần mở đầu không cuộn.
  useEffect(() => {
    if (!moved.current) {
      moved.current = true;
      return;
    }
    top.current?.scrollIntoView({ block: 'start', behavior: calm ? 'auto' : 'smooth' });
  }, [pos, calm]);

  if (!scene) return null;
  const last = index >= scenes.length - 1;
  const next = () => (last ? onDone() : setPos(index + 1));
  const back = index > 0 ? () => setPos(index - 1) : undefined;
  const sceneId = `${baseId}-${index}`;
  const auto = blocks.some((block) => block.type === 'SAY' && block.speak && block.audioUrl && block.autoplay);

  return (
    <div ref={top} className="flex scroll-mt-24 flex-col gap-4">
      {auto ? (
        <div className="mx-auto w-full max-w-[860px]">
          <AutoReadToggle large />
        </div>
      ) : null}
      {scene.kind === 'step' ? (
        <StoryScene
          sceneId={sceneId}
          narration={null}
          imageUrl={scene.step.imageUrl}
          index={index}
          total={scenes.length}
          onNext={next}
          onBack={back}
          last={last}
          finished={finished}
          icon="check"
          nextLabel={t('stepDone')}
        >
          <GuidedStep id={sceneId} step={scene.step} n={scene.n} of={scene.of} />
        </StoryScene>
      ) : (
        <StoryScene sceneId={sceneId} narration={scene.kind === 'say' ? narrationOf(scene.say) : null} index={index} total={scenes.length} onNext={next} onBack={back} last={last} finished={finished}>
          {scene.blocks.length > 0 ? (
            <div className="rounded-3xl border-2 border-site-lift bg-white p-4 sm:p-5">
              <BlockView blocks={scene.blocks} noAutoplay />
            </div>
          ) : null}
        </StoryScene>
      )}
    </div>
  );
}

function narrationOf(say: Extract<Block, { type: 'SAY' }>): Narration {
  return { text: say.text, mood: say.mood, speak: say.speak, audioUrl: say.audioUrl, autoplay: say.autoplay };
}
