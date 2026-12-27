import type { SpeakingContext } from '@/features/student/ui/ai/ai';
import type { Activity, Answer, Feedback } from './types';

/**
 * Props chung của mọi player. Player giữ state nhập của riêng nó và báo câu trả lời qua `onChange` (null = chưa đủ để nộp).
 * `feedback` khác null nghĩa là đã nộp: player khoá nhập và hiện đúng sai kèm đáp án.
 */
export type PlayerProps<K extends Activity['type']> = {
  activity: Extract<Activity, { type: K }>;
  feedback: Feedback | null;
  onChange: (answer: Answer | null) => void;
  /** Câu trả lời đã lưu (đề thi mở lại sau khi tải trang): player bắt đầu từ đó. Player có câu trả lời dùng nó (CONTENT, FLASHCARD không có gì để khôi phục). */
  initial?: Answer | null;
  /** Chỉ SPEAKING dùng: số câu em chưa đọc lần nào, để màn làm bài hỏi lại trước khi nộp. 0 khi máy chấm đang tắt (em không đọc lấy điểm được). */
  onUnread?: (count: number) => void;
  /** Chỉ SPEAKING dùng: bài này thuộc khoá nào (và lần thi nào) để chấm phát âm. Không có thì player chỉ cho nghe, không thu âm (xem trước ở Studio và Kho Moov). */
  speaking?: SpeakingContext;
  /** Khoá và bài tập đang làm (chỉ khi làm bài thật, không phải xem trước): CODE_TEXT cần để nhờ AI tìm lỗi. */
  context?: { courseId: string; activityId: string };
  /** Bài lập trình thực hành chiếm toàn bộ màn hình (Sân khấu Bé/Khối, Xưởng App): trình soạn cao theo khung nhìn thay vì hộp nhỏ trong trang. */
  fill?: boolean;
};

/**
 * Câu trả lời khi học sinh chưa chạm gì: chỉ có với CONTENT, FLASHCARD một thẻ (không có gì để lật tiếp) và ORDER (thứ tự đang
 * hiện). FLASHCARD nhiều thẻ chỉ nộp được sau khi tới thẻ cuối: player gọi `onChange({})` lúc đó.
 */
export function defaultAnswer(activity: Activity): Answer | null {
  switch (activity.type) {
    case 'CONTENT':
      return {};
    case 'FLASHCARD':
      return activity.cards.length <= 1 ? {} : null;
    case 'ORDER':
      return { itemIds: activity.items.map((item) => item.id) };
    // Điểm của từng câu do api giữ (chấm lúc em đọc), nộp bài luôn là `{}`; em chưa đọc câu nào thì điểm 0.
    case 'SPEAKING':
      return {};
    // Bài lập trình Robot: chưa kéo khối nào thì chưa nộp được; Player báo `{ program }` khi đã có khối.
    default:
      return null;
  }
}
