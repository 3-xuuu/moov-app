/* eslint-disable @next/next/no-img-element -- ảnh phòng là ảnh tĩnh có URL cố định (mẫu trong public/site, ảnh trung tâm ở bucket công khai), không qua image optimizer (AGENTS.md, mục Giao diện) */
import type { CSSProperties, ReactNode } from 'react';
import { CheckIcon } from '../../hub/icons';
import { ROOM_H, ROOM_W, type RoomSpec, type SceneObject } from './scenes';

/** Lật gương theo chiều ngang trong khung phòng: đoạn nối thêm của cùng một phòng lật để khỏi giống hệt đoạn trước. */
export function mirrorX(flip: boolean) {
  return (x: number, width = 0) => (flip ? ROOM_W - x - width : x);
}

/**
 * Khung một phòng (W2): THUẦN, không gọi query, không đọc ngữ cảnh học sinh, nên dùng được cả cho bản xem trước trong trình soạn của trung tâm. Khung 360×540 co theo `scale`; lớp dưới cùng
 * là nền màu và ảnh phòng (chỉ nạp khi `near`), lớp tương tác (`children`) tắt hẳn khi phòng khoá (`inert`), `overlay` là chip và nhãn đặt trên cùng, `fog` là lớp sương của phòng chưa mở.
 */
export function RoomCanvas({
  spec,
  scale,
  flip = false,
  near = true,
  locked = false,
  overlay,
  children,
}: {
  spec: RoomSpec;
  scale: number;
  flip?: boolean;
  near?: boolean;
  locked?: boolean;
  overlay?: ReactNode;
  children?: ReactNode;
}) {
  return (
    <div className="relative w-full overflow-hidden" style={{ height: ROOM_H * scale }}>
      <div className="absolute top-0 left-0 origin-top-left" style={{ width: ROOM_W, height: ROOM_H, transform: `scale(${scale})` }}>
        <div className="absolute inset-0" style={{ background: spec.sky }} />
        {near && spec.art ? (
          <img
            src={spec.art.src}
            srcSet={`${spec.art.srcSm} 360w, ${spec.art.src} 720w`}
            sizes="360px"
            alt=""
            aria-hidden="true"
            width={ROOM_W}
            height={ROOM_H}
            className="absolute inset-0 size-full max-w-none object-cover"
            style={{ transform: flip ? 'scaleX(-1)' : undefined }}
          />
        ) : null}
        <div className="absolute inset-0" inert={locked}>
          {children}
        </div>
        {overlay}
        {/* Phòng chưa mở: chỉ một lớp màu phẳng rất nhạt (hạ độ rực của ảnh, không che), mờ dần khi mở chặng. Báo khoá đọc được qua chip tên chặng và ổ khoá trên từng bài. */}
        <div aria-hidden="true" className={`rooms-fog pointer-events-none absolute inset-0 bg-site-night/10 transition-opacity duration-[1400ms] ${locked ? 'opacity-100' : 'opacity-0'}`} />
      </div>
    </div>
  );
}

/** Đồ vật của phòng. Phòng có ảnh nền thì đồ vật trang trí đã nằm trong ảnh: chỉ hiện đồ giấu món sưu tầm, trừ thế giới riêng (`stickers`: đồ vật là hình dán trung tâm tự đặt). */
export function visibleObjects(spec: RoomSpec): readonly SceneObject[] {
  return spec.objects.filter((object) => spec.stickers || !spec.art || object.collectible);
}

export function RoomObjects({
  spec,
  mx,
  found,
  bouncing,
  onTouch,
  onBounceEnd,
  reachableLabel,
}: {
  spec: RoomSpec;
  mx: (x: number, width?: number) => number;
  found?: ReadonlySet<string>;
  bouncing?: string | null;
  onTouch?: (object: SceneObject) => void;
  onBounceEnd?: (object: SceneObject) => void;
  /** Tên đọc được của đồ vật giấu món sưu tầm; không có thì đồ vật nào cũng chỉ để chạm cho vui. */
  reachableLabel?: (object: SceneObject, found: boolean) => string;
}) {
  return (
    <>
      {visibleObjects(spec).map((object) => {
        const isFound = !!object.collectible && !!found?.has(object.collectible);
        const style: CSSProperties = { left: mx(object.x, object.w), top: object.y, width: object.w };
        // Chỉ đồ vật giấu món sưu tầm vào được bằng bàn phím và đọc được bằng trình đọc màn hình (kèm tên phòng); đồ vật trang trí khác chỉ để chạm cho vui.
        const reachable = !!object.collectible && !!reachableLabel;
        return (
          <button
            key={object.id}
            type="button"
            tabIndex={reachable ? 0 : -1}
            aria-hidden={reachable ? undefined : true}
            aria-label={reachable ? reachableLabel(object, isFound) : undefined}
            onClick={() => onTouch?.(object)}
            onAnimationEnd={() => onBounceEnd?.(object)}
            style={style}
            className={`absolute touch-manipulation rounded-full focus-visible:outline-4 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${object.collectible && !isFound ? 'rooms-sparkle' : ''} ${bouncing === object.id ? 'rooms-bounce' : `rooms-${object.motion}`}`}
          >
            <img src={object.src} alt="" width={object.w} height={object.w} loading="lazy" className={`pointer-events-none h-auto w-full object-contain ${isFound ? 'opacity-60 saturate-50' : ''}`} />
            {isFound ? <CheckIcon size={16} stroke={3} className="absolute -right-1 -bottom-1 rounded-full bg-site-green p-0.5 text-white" /> : null}
          </button>
        );
      })}
    </>
  );
}

/** Đường nối các điểm bài học rồi tới rương. `walked[i]` tô đoạn i đã đi; `flowTo` là chỉ số điểm đang học (vạch trắng chạy tới đó), -1 là không có. */
export function RoomTrail({ route, walked, flowTo }: { route: readonly (readonly [number, number])[]; walked: readonly boolean[]; flowTo: number }) {
  return (
    <svg aria-hidden="true" width={ROOM_W} height={ROOM_H} viewBox={`0 0 ${ROOM_W} ${ROOM_H}`} className="pointer-events-none absolute inset-0">
      {route.slice(1).map((to, i) => {
        const from = route[i];
        const mid = (from[1] + to[1]) / 2;
        const d = `M ${from[0]} ${from[1]} C ${from[0]} ${mid} ${to[0]} ${mid} ${to[0]} ${to[1]}`;
        return (
          <g key={i}>
            <path d={d} fill="none" strokeWidth="14" strokeLinecap="round" stroke={walked[i] ? 'var(--map-main)' : 'rgba(255,255,255,0.75)'} />
            {/* Đoạn đường tới bài đang học: vạch trắng chạy dọc đường (tiến về phía trước), chỉ hướng đi tiếp. */}
            {flowTo === i + 1 ? <path d={d} fill="none" strokeWidth="5" strokeLinecap="round" strokeDasharray="2 26" className="rooms-flow" stroke="#fff" /> : null}
          </g>
        );
      })}
    </svg>
  );
}
