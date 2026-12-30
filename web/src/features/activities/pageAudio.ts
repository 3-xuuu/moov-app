import { stop as stopReadAloud } from './readAloud/readAloud';

// Bản ghi phát bằng `new Audio()` (nghe lại giọng mình, câu mẫu của giáo viên) không nằm trong trang nên phải nhớ riêng.
let detached: HTMLAudioElement | null = null;

/** Dừng mọi âm thanh của trang trừ `keep`. Giọng đọc (`readAloud`) có bộ phát riêng: dừng bằng `stop()` của nó. */
export function pausePageAudio(keep?: HTMLAudioElement) {
  document.querySelectorAll('audio').forEach((audio) => {
    if (audio !== keep) audio.pause();
  });
  if (detached !== keep) detached?.pause();
  detached = keep && !keep.isConnected ? keep : null;
}

// Hàm dừng của các bản thu đang chạy (`useRecorder`).
const recorders = new Set<() => void>();

/** Ghi nhận một bản thu đang chạy; trả hàm bỏ ghi nhận. */
export function trackRecording(stop: () => void): () => void {
  recorders.add(stop);
  return () => void recorders.delete(stop);
}

/** Em sang câu khác mà màn không bị tháo (đề thi chỉ ẩn câu cũ): dừng tiếng và dừng thu như khi em bấm nút dừng. */
export function leaveQuestion() {
  stopReadAloud();
  pausePageAudio();
  recorders.forEach((stop) => stop());
}
