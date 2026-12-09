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
  'playusersnd',
  'wait',
  'stopmine',
  'setspeed',
  'repeat',
  'endstack',
  'forever',
  'gotopage',
] as const;
