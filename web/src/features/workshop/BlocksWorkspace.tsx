'use client';

import * as Blockly from 'blockly/core';
import { useLocale } from 'next-intl';
import { useEffect, useRef } from 'react';
import { loadBlocklyMessages } from '@/features/activities/blocks/blocklyMessages';
import { loadBlocks, registerWorkshopBlocks, setDesign, toBlocks, toolboxFor, workshopTheme, type BlockLabels } from './blocks';
import type { Design, TopBlock } from './model';

/**
 * Vùng kéo thả khối Blockly của Xưởng App (U20, Figma V2-17). Nạp bằng `next/dynamic` (Blockly nặng). Dựng một lần với `blocks` đầu vào (đổi thiết kế thì cha chuyển tab nên
 * workspace dựng lại từ dự án mới nhất); mỗi lần khối đổi gọi `onBlocks` với danh sách khối cấp cao và số khối rời, ô trống. Như `code-grid/BlocklyEditor`: không cần
 * `unsafe-eval`, hình lấy ở `/blockly/`, không âm thanh.
 */
export default function BlocksWorkspace({ design, blocks, labels, readOnly, fill = false, onBlocks, ariaLabel }: {
  design: Design;
  blocks: readonly TopBlock[];
  labels: BlockLabels;
  readOnly?: boolean;
  fill?: boolean;
  onBlocks: (blocks: TopBlock[], info: { loose: number; holes: number }) => void;
  ariaLabel: string;
}) {
  const locale = useLocale();
  const host = useRef<HTMLDivElement>(null);
  const latest = useRef(onBlocks);
  useEffect(() => {
    latest.current = onBlocks;
  });
  const setup = useRef({ design, blocks, labels, readOnly, locale });
  const workspaceRef = useRef<Blockly.WorkspaceSvg | null>(null);
  const labelsRef = useRef(labels);
  const designRef = useRef(design);
  useEffect(() => {
    labelsRef.current = labels;
  });

  useEffect(() => {
    const element = host.current;
    if (!element) return;
    // Gói chữ tải không đồng bộ: rời màn trước khi tải xong thì không dựng nữa.
    let left = false;
    let dispose: (() => void) | undefined;
    void loadBlocklyMessages(setup.current.locale).then((applyMessages) => {
      if (left) return;
      const { blocks: initial, labels: text, readOnly: locked } = setup.current;
      // Thiết kế có thể đã đổi trong lúc chờ gói chữ.
      const initialDesign = designRef.current;
      applyMessages();
      setDesign(initialDesign);
      registerWorkshopBlocks(text);
      const phone = window.matchMedia('(max-width: 639px)').matches;
      const workspace = Blockly.inject(element, {
        toolbox: toolboxFor(initialDesign, text) as unknown as Blockly.utils.toolbox.ToolboxDefinition,
        theme: workshopTheme,
        renderer: 'zelos',
        readOnly: locked === true,
        // Điện thoại: thùng rác nổi đè lên khối; kéo khối thả vào hộp công cụ ở đáy là xoá (hành vi sẵn của Blockly).
        trashcan: !locked && !phone,
        sounds: false,
        media: '/blockly/',
        scrollbars: true,
        zoom: { controls: false, wheel: false, startScale: phone ? 0.7 : 1, minScale: 0.5, maxScale: 1.4 },
        move: { scrollbars: true, drag: true, wheel: false },
        horizontalLayout: phone,
        toolboxPosition: phone ? 'end' : 'start',
      });
      workspaceRef.current = workspace;
      loadBlocks(workspace, initial);
      workspace.addChangeListener((event: Blockly.Events.Abstract) => {
        if (event.isUiEvent) return;
        const exported = toBlocks(workspace);
        latest.current(exported.blocks, { loose: exported.loose, holes: exported.holes });
      });
      const resize = new ResizeObserver(() => Blockly.svgResize(workspace));
      resize.observe(element);
      dispose = () => {
        workspaceRef.current = null;
        resize.disconnect();
        workspace.dispose();
      };
    });
    return () => {
      left = true;
      dispose?.();
    };
  }, []);

  // Thiết kế đổi (đổi tên, thuộc tính) khi vùng khối còn sống: ô chọn và thanh khối theo thiết kế mới.
  useEffect(() => {
    designRef.current = design;
    const workspace = workspaceRef.current;
    if (!workspace) return;
    setDesign(design);
    workspace.updateToolbox(toolboxFor(design, labelsRef.current) as unknown as Blockly.utils.toolbox.ToolboxDefinition);
  }, [design]);

  return <div ref={host} role="application" aria-label={ariaLabel} className={`${fill ? 'h-full min-h-0' : 'h-[clamp(320px,calc(100dvh-27rem),760px)] sm:h-[clamp(420px,calc(100dvh-16rem),760px)]'} w-full overflow-hidden rounded-[var(--radius-card)] border-2 border-control bg-white`} />;
}
