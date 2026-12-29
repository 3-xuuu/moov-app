'use client';

import { useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { useTranslations } from 'next-intl';
import { BlockView } from '../BlockView';
import { ChoiceAudio, ChoiceImage } from '../ChoiceMedia';
import { Choice, type Verdict } from '../Choice';
import { CorrectAnswer } from '../CorrectAnswer';
import type { PlayerProps } from '../player';
import { boolMap, isRecord } from '../types';

/** Một dây nối hai chấm cắm (Figma V1-08): toạ độ tính từ vị trí thật của hai chấm so với khung chứa. */
type Wire = { left: string; d: string; tone: 'pending' | 'right' | 'wrong' | 'answer' };

/**
 * MATCH: nối cặp bằng CHẠM, không cần kéo (AGENTS.md, mục PWA: kéo thả luôn có cách thay thế bằng chạm). Chạm một mục
 * bên trái, rồi chạm mục bên phải để nối; chạm lại mục đã nối để gỡ. Id là token mờ của api, không phải id giáo viên đặt.
 *
 * Mỗi cặp đã nối có một DÂY (Figma V1-08 "nối dây"): hai chấm cắm ở mép trong của hai thẻ, dây cong nối hai chấm, nên nhìn là biết từ nào nối với nghĩa nào mà không phải đọc
 * chữ nhỏ dưới thẻ. Sau khi nộp dây xanh là đúng, dây đỏ là sai, và với cặp sai có thêm dây xanh đứt nét tới đáp án đúng. Màu không phải tín hiệu duy nhất: thẻ vẫn có dấu đúng sai, và
 * cặp đã nối vẫn được đọc ra bằng chữ cho trình đọc màn hình. Dây chỉ là hình vẽ (`aria-hidden`, không bắt chạm).
 */
export function MatchPlayer({ activity, feedback, onChange, initial }: PlayerProps<'MATCH'>) {
  const t = useTranslations('student.learn.match');
  // Đề thi mở lại: token của api tính lại giống hệt cho cùng bản đề, nên cặp đã lưu khớp với mục đang hiện. Bỏ cặp lạ cho chắc.
  const [pairs, setPairs] = useState<Record<string, string>>(() =>
    initial && 'pairs' in initial
      ? Object.fromEntries(
          Object.entries(initial.pairs).filter(([left, right]) => activity.lefts.some((item) => item.id === left) && activity.rights.some((item) => item.id === right)),
        )
      : {},
  );
  const [selected, setSelected] = useState<string | null>(null);
  const done = feedback !== null;
  // Cố định theo `feedback`: nếu tạo đối tượng mới mỗi lần render thì `measure` đổi theo, và dây tính lại (setState) mãi.
  const results = useMemo(() => boolMap(feedback?.results), [feedback]);
  const correctPairs = useMemo(() => (isRecord(feedback?.correct?.pairs) ? feedback.correct.pairs : {}), [feedback]);

  const box = useRef<HTMLDivElement>(null);
  const plugs = useRef(new Map<string, HTMLElement>());
  const [wires, setWires] = useState<Wire[]>([]);
  const plugRef = (key: string) => (node: HTMLElement | null) => {
    if (node) plugs.current.set(key, node);
    else plugs.current.delete(key);
  };

  const rightText = (id: string | undefined) => activity.rights.find((right) => right.id === id)?.text ?? '';
  const usedRights = new Set(Object.values(pairs));

  const update = (next: Record<string, string>) => {
    setPairs(next);
    onChange(Object.keys(next).length === activity.lefts.length ? { pairs: next } : null);
  };
  const without = (leftId: string) => Object.fromEntries(Object.entries(pairs).filter(([key]) => key !== leftId));

  const tapLeft = (leftId: string) => {
    if (leftId in pairs) {
      update(without(leftId));
      setSelected(leftId);
    } else {
      setSelected(selected === leftId ? null : leftId);
    }
  };
  const tapRight = (rightId: string) => {
    if (usedRights.has(rightId)) {
      const owner = Object.keys(pairs).find((key) => pairs[key] === rightId);
      if (owner) update(without(owner));
      return;
    }
    if (selected === null) return;
    update({ ...pairs, [selected]: rightId });
    setSelected(null);
  };

  // Dây theo vị trí thật của chấm cắm: tính lại khi cặp đổi, khi nộp, và khi khung đổi cỡ (xoay máy, đổi cỡ chữ, ảnh tải xong làm thẻ cao hơn).
  const measure = useCallback(() => {
    const root = box.current;
    if (!root) return;
    const origin = root.getBoundingClientRect();
    const centre = (key: string) => {
      const node = plugs.current.get(key);
      if (!node) return null;
      const rect = node.getBoundingClientRect();
      return { x: rect.left + rect.width / 2 - origin.left, y: rect.top + rect.height / 2 - origin.top };
    };
    const curve = (from: { x: number; y: number }, to: { x: number; y: number }) => {
      const mid = (from.x + to.x) / 2;
      return `M ${from.x} ${from.y} C ${mid} ${from.y}, ${mid} ${to.y}, ${to.x} ${to.y}`;
    };
    const next: Wire[] = [];
    for (const [leftId, rightId] of Object.entries(pairs)) {
      const from = centre(`l:${leftId}`);
      const to = centre(`r:${rightId}`);
      if (!from || !to) continue;
      const tone = !done ? 'pending' : results[leftId] ? 'right' : 'wrong';
      next.push({ left: leftId, d: curve(from, to), tone });
      const correct = correctPairs[leftId];
      if (done && !results[leftId] && typeof correct === 'string') {
        const answer = centre(`r:${correct}`);
        if (answer) next.push({ left: `${leftId}:answer`, d: curve(from, answer), tone: 'answer' });
      }
    }
    setWires(next);
  }, [pairs, done, results, correctPairs]);

  useLayoutEffect(() => {
    measure();
    const root = box.current;
    if (!root || typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(() => measure());
    observer.observe(root);
    return () => observer.disconnect();
  }, [measure]);

  const plugTone = (active: boolean, verdict: Verdict) =>
    verdict === 'right' ? 'border-positive bg-positive' : verdict === 'wrong' ? 'border-negative bg-negative' : active ? 'border-accent bg-accent' : 'border-control bg-surface';
  const WIRE_TONE: Record<Wire['tone'], string> = { pending: 'text-accent', right: 'text-positive', wrong: 'text-negative', answer: 'text-positive' };

  return (
    <div className="flex flex-col gap-3">
      {activity.prompt && activity.prompt.length > 0 ? <BlockView blocks={activity.prompt} /> : null}
      <p className="text-sm text-muted">{t('hint')}</p>
      <div ref={box} className="relative grid grid-cols-[minmax(0,1fr)_3.5rem_minmax(0,1fr)] gap-y-3 lg:grid-cols-[minmax(0,1fr)_9rem_minmax(0,1fr)]">
        <svg aria-hidden="true" className="pointer-events-none absolute inset-0 z-0 size-full overflow-visible">
          {wires.map((wire) => (
            <path
              key={wire.left}
              d={wire.d}
              fill="none"
              stroke="currentColor"
              strokeWidth={wire.tone === 'answer' ? 4 : 6}
              strokeLinecap="round"
              strokeDasharray={wire.tone === 'answer' ? '2 9' : undefined}
              className={WIRE_TONE[wire.tone]}
            />
          ))}
        </svg>
        <div className="relative z-10 flex flex-col gap-2" role="group" aria-label={t('lefts')}>
          {activity.lefts.map((left) => {
            const verdict: Verdict = done ? (results[left.id] ? 'right' : 'wrong') : null;
            const paired = pairs[left.id];
            const correctRight = correctPairs[left.id];
            return (
              <div key={left.id} className="flex flex-col gap-1">
                <div className="relative">
                <Choice compact selected={selected === left.id || (paired !== undefined && !done)} verdict={verdict} verdictLabel={verdict === 'right' ? t('right') : t('wrong')} disabled={done} onClick={() => tapLeft(left.id)}>
                  {left.imageUrl ? (
                    // eslint-disable-next-line @next/next/no-img-element -- URL ký đổi mỗi giờ (AGENTS.md, mục Giao diện)
                    <img src={left.imageUrl} alt="" width={96} height={96} className="mb-1 h-auto max-h-16 w-auto rounded-[var(--radius-control)]" />
                  ) : null}
                  {left.text}
                  {paired ? <span className="sr-only">{t('matched', { text: rightText(paired) })}</span> : null}
                </Choice>
                <span ref={plugRef(`l:${left.id}`)} aria-hidden="true" className={`absolute top-1/2 -right-3 z-20 size-5 -translate-y-1/2 rounded-full border-4 ${plugTone(selected === left.id || paired !== undefined, verdict)}`} />
                </div>
                <ChoiceAudio url={left.audioUrl} />
                {done && verdict === 'wrong' ? <CorrectAnswer compact>{rightText(typeof correctRight === 'string' ? correctRight : undefined)}</CorrectAnswer> : null}
              </div>
            );
          })}
        </div>
        <div aria-hidden="true" />
        <div className="relative z-10 flex flex-col gap-2" role="group" aria-label={t('rights')}>
          {activity.rights.map((right) => {
            const owner = Object.keys(pairs).find((key) => pairs[key] === right.id);
            const verdict: Verdict = done && owner ? (results[owner] ? 'right' : 'wrong') : null;
            return (
              <div key={right.id} className="flex flex-col gap-1">
              <div className="relative">
                <Choice compact selected={usedRights.has(right.id)} verdict={verdict} verdictLabel={verdict === 'right' ? t('right') : t('wrong')} disabled={done} onClick={() => tapRight(right.id)}>
                  <ChoiceImage url={right.imageUrl} />
                  {right.text}
                </Choice>
                <span ref={plugRef(`r:${right.id}`)} aria-hidden="true" className={`absolute top-1/2 -left-3 z-20 size-5 -translate-y-1/2 rounded-full border-4 ${plugTone(usedRights.has(right.id), verdict)}`} />
              </div>
              <ChoiceAudio url={right.audioUrl} />
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}
