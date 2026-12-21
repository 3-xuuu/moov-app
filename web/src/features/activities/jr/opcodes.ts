/**
 * Khối giáo viên chọn làm tiêu chí "khối bắt buộc" của bài Sân khấu Bé (J3), theo thứ tự các ngăn của trình soạn (sự kiện, di chuyển, trông, âm thanh, điều khiển, kết thúc).
 * Là tập con của `JrInspector.OPCODES` ở api (bỏ các dấu `caret*` nội bộ của khối lặp); api từ chối opcode ngoài danh sách đó. Tên thân thiện ở i18n `student.learn.jr.opcode.*`:
 * thêm opcode ở đây thì thêm tên ở đó (cả vi và en).
 */
export const JR_OPCODES = [
  'onflag',
  'onclick',
  'ontouch',
  'onmessage',
  'message',
  'forward',
  'back',
  'up',
  'down',
  'right',
  'left',
  'hop',
  'home',
  'say',
  'grow',
  'shrink',
  'same',
  'hide',
  'show',
  'playsnd',
  // Không có `playusersnd` (phát tiếng em thu): Sân khấu Bé của app tắt thu âm (`moov-jr-shim.js`), em không làm được bài đòi khối này (21/12).
  // `JrInspector` ở api vẫn nhận opcode này để dự án và rubric cũ không hỏng; rubric cũ đã có nó vẫn hiện ở `Editor` (nhóm `extra`).
  'wait',
  'stopmine',
  'setspeed',
  'repeat',
  'endstack',
  'forever',
  'gotopage',
] as const;
