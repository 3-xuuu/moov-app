import { useId, type ReactNode } from 'react';
import { nodeTones, type NodeShape, type NodeTone } from '@/shared/brand';
import type { WorldSlug } from '@/shared/worlds';
import type { NodeState } from './layout';

/**
 * Hình nút bài trên bản đồ (Nhóm 14, mockup `docs/design/v8/70-giao-dien-hoc-sinh.html`). `SignNode`: đầu nhân vật của thế giới mang SỐ bài, hai tay ôm tấm bảng để nút viết TÊN bài đè lên. `RoundNode`: nút tròn
 * chỉ có số, dùng khi các chấm quá sát nhau. Tự vẽ bằng SVG, không dùng ảnh. Màu trạng thái giống nhau ở mọi thế giới để em luôn nhận ra bài đang học (cam) và bài khoá (xám); ý nghĩa đã có trong
 * tên truy cập của nút nên hình là trang trí. Trung tâm đổi được hình (`shape`: thay đầu nhân vật bằng nút tròn, lục giác hay phím) và màu của bài đã xong, bài chưa học (`color`, U5).
 */
// Chữ trắng trên `plate` đạt từ 4,5:1.
const TONE: Record<NodeState, NodeTone> = {
  done: { face: ['#5cb8ff', '#1668cf'], edge: '#0a3f8a', ink: '#0a3f8a', plate: ['#1b63bd', '#0f4a99'] },
  open: { face: ['#7fd6ff', '#1f9be6'], edge: '#0e62a3', ink: '#0e62a3', plate: ['#0f74b8', '#0b5a94'] },
  current: { face: ['#ffc26b', '#f8761f'], edge: '#b8460a', ink: '#a83c05', plate: ['#c9500a', '#a83f05'] },
  locked: { face: ['#b4bfcc', '#7f8c9e'], edge: '#475467', ink: '#475467', plate: ['#647184', '#505c6e'] },
};

function toneOf(state: NodeState, color: string | null): NodeTone {
  return color && (state === 'done' || state === 'open') ? nodeTones(color)[state] : TONE[state];
}

type Art = { state: NodeState; number: number; exam: boolean; /** Số sao của bài đã xong (1 đến 3). */ stars: number; selected: boolean; /** Hình trung tâm chọn; null là mặc định. */ shape: NodeShape | null; /** Màu trung tâm chọn (#rrggbb); null là xanh Moov. */ color: string | null };

export function SignNode({ state, number, exam, stars, selected, shape, color, world }: Art & { world: WorldSlug }) {
  const id = useId();
  const tone = toneOf(state, color);
  const locked = state === 'locked';
  const face = `url(#${id}f)`;
  const shell = `url(#${id}h)`;
  return (
    <svg viewBox="0 0 240 202" aria-hidden="true" className="absolute inset-0 size-full overflow-visible">
      <defs>
        <Fade id={`${id}f`} stops={tone.face} />
        <Fade id={`${id}p`} stops={tone.plate} />
        <Fade id={`${id}h`} stops={locked ? ['#f1f4f8', '#bcc6d3'] : ['#ffffff', '#c9def5']} />
        <clipPath id={`${id}c`}>
          <rect x="75" y="37" width="90" height="82" rx="32" />
        </clipPath>
      </defs>
      {state === 'current' || selected ? (
        <g fill={state === 'current' ? '#fff3c4' : '#ffffff'} className={state === 'current' ? 'trail-glow' : undefined}>
          <rect x="50" y="11" width="140" height="120" rx="62" />
          <rect x="-1" y="98" width="242" height="98" rx="36" />
        </g>
      ) : null}
      <ellipse cx="120" cy="192" rx="98" ry="11" fill="#0b2551" opacity="0.3" />
      {shape ? (
        <>
          <Badge shape={shape} x={120} y={70} r={58} fill={tone.edge} />
          <Badge shape={shape} x={120} y={64} r={60} fill={tone.edge} />
          <Badge shape={shape} x={120} y={64} r={56} fill={shell} />
          <Badge shape={shape} x={120} y={64} r={47} fill={tone.edge} />
          <Badge shape={shape} x={120} y={62} r={45} fill={face} />
          <ellipse cx="120" cy="36" rx="27" ry="9" fill="#ffffff" opacity="0.34" />
          <Mark exam={exam} number={number} x={120} y={83} size={56} ink={tone.ink} />
        </>
      ) : (
        <>
          <Head world={world} face={face} shell={shell} edge={tone.edge} lit={!locked} />
          <rect x="58" y="21" width="124" height="108" rx="52" fill={shell} stroke={tone.edge} strokeWidth="4" />
          <rect x="75" y="37" width="90" height="82" rx="32" fill={face} stroke={tone.edge} strokeWidth="4" />
          <g clipPath={`url(#${id}c)`}>
            <ellipse cx="112" cy="40" rx="58" ry="24" fill="#ffffff" opacity="0.28" />
          </g>
          <Mark exam={exam} number={number} x={120} y={96} size={62} ink={tone.ink} />
        </>
      )}
      <rect x="8" y="112" width="224" height="78" rx="26" fill={tone.edge} />
      <rect x="8" y="105" width="224" height="76" rx="26" fill={`url(#${id}p)`} stroke={exam && !locked ? '#ffd23f' : tone.edge} strokeWidth={exam ? 6 : 4} />
      <path d="M34 112H206" stroke="#ffffff" strokeWidth="5" strokeLinecap="round" opacity="0.45" />
      {[34, 206].map((x) => (
        <g key={x} stroke={tone.edge}>
          <rect x={x - 15} y="99" width="30" height="25" rx="12" fill={shell} strokeWidth="3.5" />
          <path d={`M${x - 5} 112v9M${x + 5} 112v9`} strokeWidth="2.6" strokeLinecap="round" opacity="0.55" />
        </g>
      ))}
      {state === 'done' ? (
        <>
          <Star x={90} y={197} scale={1.2} on={stars >= 1} />
          <Star x={150} y={197} scale={1.2} on={stars >= 3} />
          <Star x={120} y={200} scale={1.55} on={stars >= 2} />
        </>
      ) : null}
      {locked ? <Lock x={120} y={196} scale={1.1} /> : null}
    </svg>
  );
}

export function RoundNode({ state, number, exam, stars, selected, shape, color }: Art) {
  const id = useId();
  const tone = toneOf(state, color);
  const form = shape ?? 'ROUND';
  return (
    <svg viewBox="-15 -15 150 150" aria-hidden="true" className="absolute top-1/2 left-1/2 size-[150%] -translate-x-1/2 -translate-y-1/2 overflow-visible">
      <defs>
        <Fade id={`${id}f`} stops={tone.face} />
      </defs>
      {state === 'current' || selected ? <circle cx="60" cy="60" r="57" fill={state === 'current' ? '#ffe0a8' : '#ffffff'} className={state === 'current' ? 'trail-glow' : undefined} /> : null}
      <ellipse cx="60" cy="108" rx="46" ry="11" fill="#0b2551" opacity="0.28" />
      <Badge shape={form} x={60} y={68} r={46} fill={tone.edge} />
      {exam ? <Badge shape={form} x={60} y={58} r={49} fill="#ffd23f" /> : null}
      <Badge shape={form} x={60} y={58} r={46} fill="#ffffff" />
      <Badge shape={form} x={60} y={59} r={37} fill={tone.edge} />
      <Badge shape={form} x={60} y={56} r={36} fill={`url(#${id}f)`} />
      <ellipse cx="60" cy="35" rx="21" ry="8" fill="#ffffff" opacity="0.32" />
      <Mark exam={exam} number={number} x={60} y={72} size={44} ink={tone.ink} />
      {state === 'done' ? (
        <>
          <Star x={30} y={106} scale={1.05} on={stars >= 1} />
          <Star x={90} y={106} scale={1.05} on={stars >= 3} />
          <Star x={60} y={113} scale={1.4} on={stars >= 2} />
        </>
      ) : null}
      {state === 'locked' ? <Lock x={92} y={90} scale={1.1} /> : null}
    </svg>
  );
}

/** Một lớp của nút: tròn, lục giác nằm ngang (góc bo bằng nét dày cùng màu) hay phím vuông bo góc. `r` là nửa bề cao. */
function Badge({ shape, x, y, r, fill }: { shape: NodeShape; x: number; y: number; r: number; fill: string }) {
  if (shape === 'KEY') return <rect x={x - r} y={y - r} width={r * 2} height={r * 2} rx={r * 0.5} fill={fill} />;
  if (shape === 'ROUND') return <circle cx={x} cy={y} r={r} fill={fill} />;
  // Mặt màu là dải chuyển theo khung của hình: nét dày phải cùng `fill` thì góc bo mới liền màu.
  const line = r * 0.32;
  const h = r - line / 2;
  const w = h * 1.12;
  return <path d={`M${x - w} ${y}L${x - w / 2} ${y - h}H${x + w / 2}L${x + w} ${y}L${x + w / 2} ${y + h}H${x - w / 2}Z`} fill={fill} stroke={fill} strokeWidth={line} strokeLinejoin="round" />;
}

/** Số bài; đề thi thì lá cờ. */
function Mark({ exam, number, x, y, size, ink }: { exam: boolean; number: number; x: number; y: number; size: number; ink: string }) {
  if (exam) {
    const k = size / 62;
    return (
      <g transform={`translate(${x} ${y - 20 * k}) scale(${k})`} strokeLinejoin="round" strokeLinecap="round">
        <path d="M-17 26V-24M-17-22C-4-31 5-15 20-23V3C5 11-4-5-17 4Z" fill="#ffffff" stroke={ink} strokeWidth="15" />
        <path d="M-17 26V-24M-17-22C-4-31 5-15 20-23V3C5 11-4-5-17 4Z" fill="#ffffff" stroke="#ffffff" strokeWidth="6" />
      </g>
    );
  }
  return (
    <text x={x} y={y} textAnchor="middle" fill="#ffffff" stroke={ink} strokeWidth={size * 0.15} strokeLinejoin="round" paintOrder="stroke" fontWeight="800" fontSize={number > 99 ? size * 0.72 : size} className="num font-display">
      {number}
    </text>
  );
}

function Fade({ id, stops }: { id: string; stops: readonly [string, string] }) {
  return (
    <linearGradient id={id} x1="0" y1="0" x2="0" y2="1">
      <stop stopColor={stops[0]} />
      <stop offset="1" stopColor={stops[1]} />
    </linearGradient>
  );
}

function Star({ x, y, scale, on }: { x: number; y: number; scale: number; on: boolean }) {
  return (
    <path
      transform={`translate(${x} ${y}) scale(${scale})`}
      d="M0-11 3.2-3.8 11-3 5.2 2.2 6.8 10 0 6-6.8 10-5.2 2.2-11-3-3.2-3.8Z"
      fill={on ? '#ffce2e' : '#d5deea'}
      stroke={on ? '#a85f00' : '#6b7a90'}
      strokeWidth="4.5"
      strokeLinejoin="round"
      paintOrder="stroke"
    />
  );
}

function Lock({ x, y, scale }: { x: number; y: number; scale: number }) {
  return (
    <g transform={`translate(${x} ${y}) scale(${scale})`}>
      <circle r="15" fill="#ffffff" stroke="#76849a" strokeWidth="3" />
      <path d="M-5-1v-4a5 5 0 0 1 10 0v4" fill="none" stroke="#5a6b80" strokeWidth="3.2" />
      <rect x="-7.5" y="-2" width="15" height="10" rx="3" fill="#5a6b80" />
    </g>
  );
}

/** Phần đổi theo thế giới, vẽ sau khung đầu: tai khỉ, vây, râu người ngoài hành tinh, khăn pharaoh, tai gấu, vương miện, cánh; mặc định là ăng-ten robot. */
function Head({ world, face, shell, edge, lit }: { world: WorldSlug; face: string; shell: string; edge: string; lit: boolean }): ReactNode {
  const line = { stroke: edge, strokeWidth: 4, strokeLinejoin: 'round' as const };
  const gold = lit ? '#ffce2e' : '#d5deea';
  switch (world) {
    case 'jungle':
      return (
        <>
          {[56, 184].map((x) => (
            <g key={x} {...line}>
              <ellipse cx={x} cy="62" rx="25" ry="27" fill={shell} />
              <ellipse cx={x} cy="63" rx="13" ry="15" fill={face} />
            </g>
          ))}
          <path d="M120 26c-4-12 4-22 14-20-4 4-2 10 0 14" fill="none" stroke={edge} strokeWidth="7" strokeLinecap="round" />
        </>
      );
    case 'ocean':
      return (
        <g fill={face} {...line}>
          <path d="M96 30C98 2 122-6 142 4c-12 4-14 14-12 26Z" />
          <path d="M62 62C40 48 26 56 22 74c14-2 24 6 38 20ZM178 62c22-14 36-6 40 12-14-2-24 6-38 20Z" />
        </g>
      );
    case 'space':
      return (
        <g {...line}>
          <path d="M96 30C92 14 84 8 74 4M144 30c4-16 12-22 22-26" fill="none" strokeWidth="7" strokeLinecap="round" />
          {[72, 168].map((x) => (
            <circle key={x} cx={x} cy="4" r="11" fill={lit ? '#9df05a' : '#d5deea'} />
          ))}
          {[56, 184].map((x) => (
            <ellipse key={x} cx={x} cy="76" rx="14" ry="18" fill={shell} />
          ))}
        </g>
      );
    case 'pyramid':
      return (
        <>
          <path d="M62 40C40 60 36 92 30 122H210C204 92 200 60 178 40Z" fill={gold} {...line} />
          <path d="M50 62h26M43 82h28M38 102h32M164 62h26M169 82h28M170 102h32" stroke={edge} strokeWidth="7" opacity="0.75" />
          <path d="M120 24c-12-8-10-26 2-28 10 0 12 12 4 14" fill="none" stroke={edge} strokeWidth="8" strokeLinecap="round" />
        </>
      );
    case 'ice':
      return [76, 164].map((x) => (
        <g key={x} {...line}>
          <circle cx={x} cy="28" r="20" fill={shell} />
          <circle cx={x} cy="30" r="9" fill={face} />
        </g>
      ));
    case 'castle':
      return (
        <>
          <path d="M80 34 72-2l26 16L120-12l22 26 26-16-8 36Z" fill={gold} stroke={lit ? '#a85f00' : edge} strokeWidth="4.5" strokeLinejoin="round" />
          <circle cx="120" cy="12" r="6" fill={lit ? '#ff6f91' : '#ffffff'} />
          <g fill={shell} {...line}>
            <ellipse cx="58" cy="66" rx="12" ry="20" transform="rotate(-14 58 66)" />
            <ellipse cx="182" cy="66" rx="12" ry="20" transform="rotate(14 182 66)" />
          </g>
        </>
      );
    case 'sky':
      return (
        <g {...line}>
          <path d="M104 28C92 6 104-6 112-8c-2 10 2 14 6 18 0-12 8-20 18-20-6 8-2 16 0 36Z" fill={face} />
          <path
            d="M64 60C34 40 14 52 8 66c10 0 14 4 16 8-6 0-10 2-12 6 18 0 34 10 50 18ZM176 60c30-20 50-8 56 6-10 0-14 4-16 8 6 0 10 2 12 6-18 0-34 10-50 18Z"
            fill={shell}
          />
        </g>
      );
    default:
      return (
        <>
          <path d="M120 26V8" stroke={edge} strokeWidth="7" />
          {/* Bóng đèn, không phải ngôi sao: sao chỉ dành cho điểm của bài. */}
          <circle cx="120" cy="2" r="11" fill={lit ? '#7df3ff' : '#d5deea'} stroke={edge} strokeWidth="4" />
          <g fill={face} stroke={edge} strokeWidth="3.5">
            <rect x="43" y="58" width="26" height="42" rx="12" />
            <rect x="171" y="58" width="26" height="42" rx="12" />
          </g>
        </>
      );
  }
}
