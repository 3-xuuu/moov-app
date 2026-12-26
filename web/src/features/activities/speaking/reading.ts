/**
 * Câu đọc to có hai cỡ (máy chấm phát âm chấm khác nhau): câu ngắn, và đoạn dài khi trên 200 ký tự HOẶC trên 60 từ. Đoạn dài được ghi âm lâu hơn.
 * Cùng luật với `content/ReadingText.java` của api: api từ chối bản ghi quá trần, nên sửa một nơi thì sửa cả hai.
 */
export const READING_MAX_CHARS = 1000;
export const READING_MAX_WORDS = 150;
const SHORT_CHARS = 200;
const SHORT_WORDS = 60;

export const readingWords = (text: string) => (text.match(/\p{L}+(?:['\u2019]\p{L}+)*/gu) ?? []).length;

export const isLongReading = (text: string) => [...text].length > SHORT_CHARS || readingWords(text) > SHORT_WORDS;
