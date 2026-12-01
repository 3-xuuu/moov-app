'use client';

import { useSyncExternalStore } from 'react';
import { guessCountry } from './countries';

const noopSubscribe = () => () => {};

function browserGuess(): string {
  return guessCountry(Intl.DateTimeFormat().resolvedOptions().timeZone, navigator.languages ?? []);
}

/**
 * Nước đoán theo múi giờ và ngôn ngữ trình duyệt (C1); chuỗi rỗng khi render ở server và khi không đoán được. Dùng `useSyncExternalStore`
 * thay vì effect + state: server và lần render hydrate đầu cùng là chuỗi rỗng (không lệch HTML), rồi React render lại với giá trị của trình duyệt.
 */
export function useGuessedCountry(): string {
  return useSyncExternalStore(noopSubscribe, browserGuess, () => '');
}
