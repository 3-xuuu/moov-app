'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import { trackRecording } from '../pageAudio';

export type RecorderStatus = 'idle' | 'recording' | 'unsupported' | 'denied';
export type Recording = { blob: Blob; durationMs: number };

/**
 * Trần thu âm tính từ `ai.audio_max_seconds` (setting của Moov, api từ chối file dài hơn; `GET /api/student/ai/status` trả `audioMaxSeconds`): tự
 * dừng sớm hơn một giây để độ trễ dừng của trình duyệt không làm file vượt trần.
 */
export const recordLimitMs = (maxSeconds: number) => Math.max(1000, maxSeconds * 1000 - 1000);

/**
 * Định dạng api nhận (webm hoặc mp4, nhận ra theo nội dung file; không nhận Ogg). Chọn rõ thay vì để trình duyệt tự chọn: Firefox mặc định Ogg và bị
 * api từ chối `AUDIO_INVALID`.
 */
const MIME_TYPES = ['audio/webm;codecs=opus', 'audio/webm', 'audio/mp4'];

type Session = { recorder: MediaRecorder; stream: MediaStream; chunks: Blob[]; startedAt: number; timer: number; tick: number; untrack: () => void };

/**
 * Thu âm bằng micro của trình duyệt (MediaRecorder: webm trên Chrome và Firefox, mp4 trên Safari; api nhận cả hai theo nội dung file).
 * Âm thanh chỉ nằm trong bộ nhớ tới khi gửi đi chấm; api không lưu. `start` trả true khi đã bắt đầu thu (false: micro bị từ chối hay trình duyệt không hỗ trợ) và nhận hàm gọi khi thu xong
 * (do bấm dừng hay hết giờ), kèm `null` khi không thu được gì. Rời màn hình giữa chừng thì tắt micro ngay và bỏ bản thu.
 */
export function useRecorder() {
  const [status, setStatus] = useState<RecorderStatus>('idle');
  const [elapsed, setElapsed] = useState(0);
  // Luồng micro đang thu (null khi không thu): để màn vẽ thanh mức tiếng. `missing` là máy không có micro (khác với bị chặn quyền).
  const [stream, setStream] = useState<MediaStream | null>(null);
  const [missing, setMissing] = useState(false);
  const session = useRef<Session | null>(null);
  // `getUserMedia` có thể chờ người dùng bấm cho phép: trong lúc đó chưa có phiên, nên cần cờ riêng để bấm đúp không mở hai micro và để biết màn đã đóng.
  const starting = useRef(false);
  const mounted = useRef(false);

  const release = useCallback(() => {
    const current = session.current;
    if (!current) return;
    session.current = null;
    window.clearTimeout(current.timer);
    window.clearInterval(current.tick);
    current.untrack();
    current.stream.getTracks().forEach((track) => track.stop());
    setStream(null);
  }, []);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      const current = session.current;
      if (current) {
        current.recorder.onstop = null;
        if (current.recorder.state !== 'inactive') current.recorder.stop();
      }
      release();
    };
  }, [release]);

  const start = useCallback(
    async (onFinish: (recording: Recording | null) => void, limitMs: number): Promise<boolean> => {
      if (session.current || starting.current) return false;
      if (typeof MediaRecorder === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
        setStatus('unsupported');
        return false;
      }
      let stream: MediaStream;
      starting.current = true;
      try {
        stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      } catch (error) {
        starting.current = false;
        setMissing(error instanceof DOMException && error.name === 'NotFoundError');
        setStatus('denied');
        return false;
      }
      starting.current = false;
      if (!mounted.current) {
        // Em rời màn hình trong lúc chờ quyền micro: tắt micro, không thu và không chấm (chấm trừ AI Credit).
        stream.getTracks().forEach((track) => track.stop());
        return false;
      }
      const mimeType = MIME_TYPES.find((type) => MediaRecorder.isTypeSupported(type));
      if (!mimeType) {
        stream.getTracks().forEach((track) => track.stop());
        setStatus('unsupported');
        return false;
      }
      let recorder: MediaRecorder;
      try {
        recorder = new MediaRecorder(stream, { mimeType });
      } catch {
        stream.getTracks().forEach((track) => track.stop());
        setStatus('unsupported');
        return false;
      }
      const chunks: Blob[] = [];
      const startedAt = performance.now();
      recorder.ondataavailable = (event) => {
        if (event.data.size > 0) chunks.push(event.data);
      };
      recorder.onstop = () => {
        const durationMs = Math.round(performance.now() - startedAt);
        const blob = new Blob(chunks, { type: recorder.mimeType || 'audio/webm' });
        release();
        setStatus('idle');
        setElapsed(0);
        onFinish(blob.size > 0 ? { blob, durationMs } : null);
      };
      const timer = window.setTimeout(() => {
        if (recorder.state !== 'inactive') recorder.stop();
      }, limitMs);
      const tick = window.setInterval(() => setElapsed(Math.round(performance.now() - startedAt)), 200);
      const untrack = trackRecording(() => {
        if (recorder.state !== 'inactive') recorder.stop();
      });
      session.current = { recorder, stream, chunks, startedAt, timer, tick, untrack };
      try {
        recorder.start();
      } catch {
        // Đã mở micro mà không thu được: tắt micro và nhả phiên, để màn không kẹt ở "đang thu" và câu khác vẫn đọc được.
        recorder.onstop = null;
        release();
        setStatus('unsupported');
        return false;
      }
      setStream(stream);
      setStatus('recording');
      return true;
    },
    [release],
  );

  const stop = useCallback(() => {
    const recorder = session.current?.recorder;
    if (recorder && recorder.state !== 'inactive') recorder.stop();
  }, []);

  return { status, elapsed, stream, missing, start, stop };
}
