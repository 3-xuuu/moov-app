import type { ScriptLine } from '../types';

/** Lời băng dạng hội thoại (chỉ sau khi nộp): người nói thứ hai nằm bên phải. Độc thoại thì không có tên, mọi dòng bên trái. */
export function Script({ title, lines }: { title: string; lines: ScriptLine[] }) {
  const speakers = [...new Set(lines.map((line) => line.speaker))];
  return (
    <section className="flex flex-col gap-2">
      <h3 className="font-display text-base font-bold">{title}</h3>
      <ol className="flex flex-col gap-2">
        {lines.map((line, index) => {
          const right = speakers.indexOf(line.speaker) % 2 === 1;
          return (
            <li key={index} className={`flex max-w-[88%] flex-col gap-0.5 ${right ? 'items-end self-end' : 'items-start self-start'}`}>
              {line.speaker ? <span className="text-[13px] font-bold text-muted">{line.speaker}</span> : null}
              <p className={`rounded-2xl px-3.5 py-2 text-base leading-snug ${right ? 'rounded-tr-sm bg-accent-soft' : 'rounded-tl-sm bg-raised'}`}>{line.text}</p>
            </li>
          );
        })}
      </ol>
    </section>
  );
}
