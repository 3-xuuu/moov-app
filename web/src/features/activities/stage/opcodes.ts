/**
 * Khối hay gặp để giáo viên chọn làm tiêu chí (mã opcode của Scratch; tên hiển thị ở i18n `student.learn.stage.opcode.<mã>`, đổi một bên thì đổi cả hai).
 * Tiêu chí ngoài danh sách vẫn giữ nguyên khi mở lại bài (api nhận mọi opcode), chỉ là không có ô chọn sẵn.
 */
export const STAGE_EVENT_OPCODES = ['event_whenflagclicked', 'event_whenkeypressed', 'event_whenthisspriteclicked', 'event_whenbroadcastreceived'] as const;

/** Chỉ mũ sự kiện (api nhận `event_when…` cho requiredEvents); `event_broadcast` là khối thường nên nằm ở đây. */
export const STAGE_BLOCK_OPCODES = [
  'event_broadcast',
  'motion_movesteps',
  'motion_turnright',
  'motion_turnleft',
  'motion_goto',
  'motion_gotoxy',
  'motion_glidesecstoxy',
  'motion_changexby',
  'motion_changeyby',
  'motion_ifonedgebounce',
  'looks_say',
  'looks_sayforsecs',
  'looks_think',
  'looks_show',
  'looks_hide',
  'looks_nextcostume',
  'looks_switchcostumeto',
  'looks_changesizeby',
  'sound_play',
  'sound_playuntildone',
  'control_wait',
  'control_repeat',
  'control_forever',
  'control_if',
  'control_if_else',
  'control_repeat_until',
  'sensing_touchingobject',
  'sensing_keypressed',
  'sensing_askandwait',
  'operator_add',
  'operator_subtract',
  'operator_multiply',
  'operator_divide',
  'operator_random',
  'data_setvariableto',
  'data_changevariableby',
  'pen_penDown',
  'pen_penUp',
  'pen_stamp',
  'pen_clear',
] as const;
