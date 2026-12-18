'use client';

import { useState, type FormEvent } from 'react';
import { ApiError, apiRequest } from '@/shared/api/http';
import { BTN_ORANGE, FOCUS } from '@/features/public-site/ui/styles';

type Option = { key: string; name: string };

const FIELD = `h-12 w-full rounded-xl bg-white px-4 text-base text-site-text outline-2 outline-transparent focus-visible:outline-site-navy`;

/**
 * Form đăng ký tư vấn cuối trang khoá học. Gửi `POST /api/public/shop/centers/<slug>/inquiries` (cùng origin, không đăng nhập).
 * Số điện thoại chuẩn hoá ở server; trang chỉ nhắc định dạng. Lỗi hiện đúng câu api trả (tiếng Việt), 429 là gửi quá nhiều.
 */
export function InquiryForm({ centerSlug, courses, initialCourse }: { centerSlug: string; courses: readonly Option[]; initialCourse: string }) {
  const [state, setState] = useState<'idle' | 'sending' | 'done'>('idle');
  const [error, setError] = useState<string | null>(null);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    setState('sending');
    setError(null);
    try {
      await apiRequest(`/api/public/shop/centers/${encodeURIComponent(centerSlug)}/inquiries`, {
        method: 'POST',
        json: {
          courseKey: String(data.get('course')),
          kind: 'CONSULT',
          parentName: String(data.get('parentName') ?? ''),
          phone: String(data.get('phone') ?? ''),
          childName: String(data.get('childName') ?? ''),
          childAge: Number(data.get('childAge')),
        },
      });
      setState('done');
    } catch (e) {
      setState('idle');
      setError(e instanceof ApiError && e.status === 429 ? 'Ba mẹ gửi hơi nhiều lần rồi. Vui lòng thử lại sau ít phút, hoặc nhắn Zalo cho chúng tôi.' : e instanceof ApiError && e.status < 500 ? e.message : 'Chưa gửi được. Ba mẹ thử lại giúp chúng tôi, hoặc nhắn Zalo nhé.');
    }
  }

  if (state === 'done') {
    return (
      <div role="status" className="rounded-3xl bg-white p-6 text-site-text md:p-8">
        <p className="font-display text-2xl font-extrabold">Cảm ơn ba mẹ!</p>
        <p className="mt-2 text-base leading-[1.6] text-site-text-2">Chúng tôi đã nhận thông tin và sẽ gọi lại cho ba mẹ sớm nhất có thể.</p>
      </div>
    );
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4 rounded-3xl bg-white p-5 text-site-text sm:p-7">
      <label className="flex flex-col gap-1.5 text-sm font-bold">
        Họ tên ba mẹ
        <input name="parentName" required minLength={2} maxLength={80} autoComplete="name" className={`${FIELD} bg-site-paper-2`} />
      </label>
      <label className="flex flex-col gap-1.5 text-sm font-bold">
        Số điện thoại (Zalo hoặc gọi được)
        <input name="phone" required type="tel" inputMode="tel" autoComplete="tel" placeholder="0912 345 678" maxLength={24} className={`${FIELD} bg-site-paper-2`} />
      </label>
      <div className="grid gap-4 sm:grid-cols-[minmax(0,1fr)_120px]">
        <label className="flex flex-col gap-1.5 text-sm font-bold">
          Tên của con
          <input name="childName" required maxLength={40} className={`${FIELD} bg-site-paper-2`} />
        </label>
        <label className="flex flex-col gap-1.5 text-sm font-bold">
          Tuổi của con
          <input name="childAge" required type="number" inputMode="numeric" min={3} max={18} className={`${FIELD} bg-site-paper-2`} />
        </label>
      </div>
      {courses.length === 1 ? <input type="hidden" name="course" value={courses[0]!.key} /> : null}
      <label hidden={courses.length === 1} className="flex flex-col gap-1.5 text-sm font-bold">
        Khoá ba mẹ quan tâm
        <select name="course" defaultValue={initialCourse} className={`${FIELD} bg-site-paper-2`}>
          {courses.map((course) => (
            <option key={course.key} value={course.key}>
              {course.name}
            </option>
          ))}
        </select>
      </label>
      {error ? (
        <p role="alert" className="text-sm font-bold text-[#b42318]">
          {error}
        </p>
      ) : null}
      <button type="submit" disabled={state === 'sending'} className={`${BTN_ORANGE} h-[52px] w-full px-[22px] text-[15px] disabled:opacity-60 ${FOCUS}`}>
        {state === 'sending' ? 'Đang gửi...' : 'Nhận tư vấn miễn phí'}
      </button>
      <p className="text-[13px] leading-[1.5] text-site-muted">Chúng tôi chỉ dùng thông tin này để gọi lại tư vấn cho ba mẹ và không chia sẻ cho ai khác.</p>
    </form>
  );
}
