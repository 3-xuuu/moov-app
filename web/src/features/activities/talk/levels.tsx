'use client';

import { useEffect, useState } from 'react';

/**
 * Mức tiếng của micro đang thu, `count` mẫu gần nhất (0 đến 1, mới nhất ở cuối). Chỉ đọc biên độ ngay trên máy để vẽ, không giữ hay gửi âm thanh. Giảm chuyển động thì cập nhật thưa hơn
 * (vẫn cần cho em thấy micro đang nghe).
 */
export function useMicLevels(stream: MediaStream | null, count: number): number[] {
  const [levels, setLevels] = useState<number[]>([]);
  useEffect(() => {
    if (!stream || typeof AudioContext === 'undefined') return;
    const context = new AudioContext();
    const analyser = context.createAnalyser();
    analyser.fftSize = 512;
    context.createMediaStreamSource(stream).connect(analyser);
    const data = new Uint8Array(analyser.fftSize);
    const calm = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const timer = window.setInterval(
      () => {
        analyser.getByteTimeDomainData(data);
        const rms = Math.sqrt(data.reduce((sum, value) => sum + ((value - 128) / 128) ** 2, 0) / data.length);
        // Giọng nói thường có RMS 0,02 đến 0,2: nhân lên cho thấy rõ trên thanh.
        setLevels((old) => [...old.slice(-(count - 1)), Math.min(1, rms * 6)]);
      },
      calm ? 400 : 90,
    );
    return () => {
      window.clearInterval(timer);
      setLevels([]);
      void context.close();
    };
  }, [stream, count]);
  return levels;
}

/** Sóng âm lúc đang ghi (khung 02, 07): vạch cao thấp theo mức tiếng vừa nghe được. Chỉ để nhìn. */
export function Wave({ levels, count, className = '' }: { levels: number[]; count: number; className?: string }) {
  const padded = [...Array<number>(Math.max(0, count - levels.length)).fill(0), ...levels];
  return (
    <div aria-hidden="true" className={`flex w-full items-center justify-center gap-[3px] ${className}`}>
      {padded.map((level, index) => (
        <span key={index} className="w-1 shrink rounded-full bg-site-navy" style={{ height: `${Math.round(8 + level * 92)}%` }} />
      ))}
    </div>
  );
}
