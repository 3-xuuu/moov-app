/** Phần thuần của việc giáo viên tự thu giọng mẫu (test: `scripts/wav.test.mjs`). */

/** Tần số của file giọng mẫu: đủ rõ cho tiếng nói, 30 giây chỉ khoảng 1,4 MB. */
export const WAV_RATE = 24_000;

const HEADER = 44;

/** Gói mẫu một kênh (-1 đến 1, ngoài khoảng thì cắt) thành file WAV PCM 16 bit: api nhận WAV, và iPhone đời cũ cũng phát được. */
export function encodeWav(samples: Float32Array, sampleRate: number): ArrayBuffer {
  const buffer = new ArrayBuffer(HEADER + samples.length * 2);
  const view = new DataView(buffer);
  const tag = (offset: number, text: string) => {
    for (let i = 0; i < text.length; i++) view.setUint8(offset + i, text.charCodeAt(i));
  };
  tag(0, 'RIFF');
  view.setUint32(4, buffer.byteLength - 8, true);
  tag(8, 'WAVE');
  tag(12, 'fmt ');
  view.setUint32(16, 16, true); // độ dài khối fmt
  view.setUint16(20, 1, true); // PCM
  view.setUint16(22, 1, true); // một kênh
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * 2, true); // byte mỗi giây
  view.setUint16(32, 2, true); // byte mỗi mẫu
  view.setUint16(34, 16, true); // bit mỗi mẫu
  tag(36, 'data');
  view.setUint32(40, samples.length * 2, true);
  for (let i = 0; i < samples.length; i++) {
    const sample = Math.max(-1, Math.min(1, samples[i] || 0));
    view.setInt16(HEADER + i * 2, Math.round(sample < 0 ? sample * 0x8000 : sample * 0x7fff), true);
  }
  return buffer;
}

/** Phần lấy từ câu cho tên file: tối đa `max` ký tự đầu, bỏ ký tự không dùng được trong tên file. */
export function fileNamePart(text: string, max = 40): string {
  const clean = text.replace(/[\\/:*?"<>|\p{Cc}]/gu, ' ').replace(/\s+/g, ' ').trim();
  return [...clean].slice(0, max).join('').replace(/[. ]+$/, '');
}
