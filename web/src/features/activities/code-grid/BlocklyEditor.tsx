'use client';

import * as Blockly from 'blockly/core';
import { useLocale } from 'next-intl';
import { useEffect, useRef } from 'react';
import { loadBlocklyMessages } from '../blocks/blocklyMessages';
import { loadProgram, registerRobotBlocks, robotTheme, toolboxFor, toProgram, type BlockLabels, type ProgramExport } from '../blocks/robotBlocks';
import type { BlockType, ProgramNode } from './gridRunner';

export type EditorApi = { workspace: Blockly.WorkspaceSvg };

/**
 * Vùng kéo thả khối Blockly cho bài lập trình Robot (U15) và trình soạn lời giải mẫu (A11). Nạp bằng `next/dynamic` (Blockly nặng, chỉ bài này cần).
 * Không cần `unsafe-eval`: Blockly chỉ chèn style (CSP đã cho phép `style-src 'unsafe-inline'`), âm thanh tắt vì không có file media. Điện thoại: khay khối nằm
 * ở dưới, vùng chạm của khối to (kiểu Zelos); `maxBlocks` là số khối của chương trình (khối bắt đầu không tính).
 *
 * `onProgram` được gọi mỗi khi chương trình đổi (bỏ qua sự kiện giao diện như cuộn); `onReady` đưa workspace cho nơi gọi để tô đỏ khối lỗi.
 */
export default function BlocklyEditor({ allowed, maxBlocks, labels, initialProgram, readOnly, onProgram, onReady, ariaLabel }: {
  allowed: readonly BlockType[];
  maxBlocks: number;
  labels: BlockLabels;
  initialProgram?: readonly ProgramNode[];
  readOnly?: boolean;
  onProgram: (exported: ProgramExport) => void;
  onReady?: (api: EditorApi) => void;
  ariaLabel: string;
}) {
  const locale = useLocale();
  const host = useRef<HTMLDivElement>(null);
  // Giữ hàm gọi lại mới nhất mà không dựng lại workspace mỗi lần cha render.
  const latest = useRef({ onProgram, onReady });
  useEffect(() => {
    latest.current = { onProgram, onReady };
  });
  // Khối cho phép, nhãn và chương trình đầu chỉ đọc lúc dựng: đổi chúng giữa chừng không dựng lại (bài mới thì cha đổi `key`).
  const setup = useRef({ allowed, maxBlocks, labels, initialProgram, readOnly, locale });

  useEffect(() => {
    const element = host.current;
    if (!element) return;
    // Gói chữ tải không đồng bộ: rời màn trước khi tải xong thì không dựng nữa.
    let left = false;
    let dispose: (() => void) | undefined;
    void loadBlocklyMessages(setup.current.locale).then((applyMessages) => {
      if (left) return;
      const { allowed: blocks, maxBlocks: limit, labels: text, initialProgram: initial, readOnly: locked } = setup.current;
      applyMessages();
      registerRobotBlocks(text);
      const phone = window.matchMedia('(max-width: 639px)').matches;
      const workspace = Blockly.inject(element, {
        toolbox: toolboxFor(blocks),
        theme: robotTheme,
        renderer: 'zelos',
        // Khối bắt đầu cũng là một khối của Blockly: +1 để giới hạn đúng bằng số khối của chương trình.
        maxBlocks: limit + 1,
        readOnly: locked === true,
        trashcan: !locked,
        sounds: false,
        // Hình (con trỏ, biểu tượng) tự lưu ở public/blockly (chép từ node_modules/blockly/media, không kèm âm thanh): mặc định Blockly tải từ blockly-demo.appspot.com, CSP chặn và cũng không nên phụ thuộc máy chủ ngoài.
        media: '/blockly/',
        scrollbars: true,
        zoom: { controls: false, wheel: false, startScale: phone ? 0.9 : 1, minScale: 0.6, maxScale: 1.4 },
        move: { scrollbars: true, drag: true, wheel: false },
        horizontalLayout: phone,
        toolboxPosition: phone ? 'end' : 'start',
      });
      loadProgram(workspace, initial ?? []);
      const emit = () => latest.current.onProgram(toProgram(workspace));
      workspace.addChangeListener((event: Blockly.Events.Abstract) => {
        if (event.isUiEvent) return;
        emit();
      });
      const resize = new ResizeObserver(() => Blockly.svgResize(workspace));
      resize.observe(element);
      emit();
      latest.current.onReady?.({ workspace });
      dispose = () => {
        resize.disconnect();
        workspace.dispose();
      };
    });
    return () => {
      left = true;
      dispose?.();
    };
  }, []);

  return <div ref={host} role="application" aria-label={ariaLabel} className="h-[360px] w-full overflow-hidden rounded-[var(--radius-card)] border-2 border-control bg-white sm:h-[420px]" />;
}
