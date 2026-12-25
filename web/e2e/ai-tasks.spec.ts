import { expect, test } from '@playwright/test';
import { aiShownTotal } from '../src/features/activities/writing/aiTasks';

test('điểm IELTS hiện theo nấc nửa band, dạng khác giữ nguyên', () => {
  expect(aiShownTotal('IELTS_ACADEMIC', 6.25)).toBe(6.5);
  expect(aiShownTotal('IELTS_GENERAL', 6.75)).toBe(7);
  expect(aiShownTotal('IELTS_GENERAL', 5.5)).toBe(5.5);
  expect(aiShownTotal('CAMBRIDGE_A2_KEY', 11)).toBe(11);
  expect(aiShownTotal('TOEIC_SW', 3)).toBe(3);
});
