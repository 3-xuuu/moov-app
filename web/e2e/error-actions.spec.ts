import { expect, test } from '@playwright/test';
import { ApiError } from '../src/shared/api/http';
import { errorAction, signInUrl, type CenterArea } from '../src/shared/ui/errorActions';

// Bảng nút theo mã lỗi, khu và vai trò (Nhóm 17, E2): hàm thuần, không cần trình duyệt hay api.
const error = (code: string, status = 409) => new ApiError(status, code, code);
const owner: CenterArea = { role: 'OWNER', isMoov: false };
const teacher: CenterArea = { role: 'TEACHER', isMoov: false };
const moov: CenterArea = { role: 'OWNER', isMoov: true };
/** Học sinh, phụ huynh và Moov admin đứng ngoài khu quản trị trung tâm. */
const outside: CenterArea = null;

test('lỗi mạng và lỗi máy chủ: thử lại, chỉ khi nơi gọi có việc để làm lại', () => {
  for (const code of ['NETWORK', 'HTTP_502', 'HTTP_503', 'HTTP_504', 'INTERNAL_ERROR']) {
    for (const area of [owner, teacher, moov, outside]) {
      expect(errorAction(error(code, 500), area, true), code).toBe('retry');
      expect(errorAction(error(code, 500), area, false), code).toBeNull();
    }
  }
});

test('hết code: chủ trung tâm được nạp, giáo viên nhờ chủ, người ngoài không thấy gì về ví', () => {
  for (const code of ['INSUFFICIENT_CREDIT', 'CODE_ISSUING_BLOCKED']) {
    expect(errorAction(error(code), owner, false)).toBe('topup');
    expect(errorAction(error(code), teacher, false)).toBe('askOwnerTopup');
    expect(errorAction(error(code), moov, false)).toBeNull();
    expect(errorAction(error(code), outside, true)).toBeNull();
  }
});

test('hết hạn mức AI: chỉ chủ trung tâm được mời mua thêm', () => {
  for (const code of ['QUOTA_EXCEEDED', 'AI_QUOTA_EXCEEDED', 'AI_COURSE_QUOTA_EXCEEDED']) {
    expect(errorAction(error(code), owner, false)).toBe('quota');
    expect(errorAction(error(code), teacher, false)).toBeNull();
    expect(errorAction(error(code), moov, false)).toBeNull();
    expect(errorAction(error(code), outside, false)).toBeNull();
  }
});

test('mất phiên: đăng nhập lại ở mọi khu; lỗi khác và lỗi không phải của api thì không có nút', () => {
  for (const area of [owner, teacher, outside]) expect(errorAction(error('UNAUTHENTICATED', 401), area, false)).toBe('signIn');
  expect(errorAction(error('VALIDATION_FAILED', 400), owner, true)).toBeNull();
  expect(errorAction(new Error('boom'), owner, true)).toBeNull();
  expect(errorAction(null, owner, true)).toBeNull();
});

test('đăng nhập lại về đúng khu và đúng trang đang đứng', () => {
  expect(signInUrl('http://abc.app.localhost:3000/lessons/1?x=2')).toBe('/?next=%2Flessons%2F1%3Fx%3D2');
  for (const current of ['http://abc.app.localhost:3000/admin/wallet', 'http://app.localhost:3000/moov-admin/centers']) {
    // Moov admin ở ngay host của Moov nên đường dẫn là tương đối.
    const target = new URL(signInUrl(current), current);
    expect(target.host).toBe('app.localhost:3000');
    expect(target.pathname).toBe('/login');
    expect(target.searchParams.get('next')).toBe(current);
  }
  // Trang của nhân sự ở host Moov không có `StudentHome` để đọc `/?next=`.
  expect(signInUrl('http://app.localhost:3000/centers')).toBe('/login?next=http%3A%2F%2Fapp.localhost%3A3000%2Fcenters');
  expect(signInUrl('http://app.localhost:3000/login?next=%2Fcenters')).toBe('/login?next=%2Fcenters');
});
