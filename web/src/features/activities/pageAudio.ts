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
