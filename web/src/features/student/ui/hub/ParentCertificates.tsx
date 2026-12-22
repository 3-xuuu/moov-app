'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useId, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BTN_NAVY, BTN_ORANGE, CARD, FOCUS, H2, KID_INPUT } from './styles';

type CourseView = components['schemas']['CertificateCourseView'];
type Certificate = components['schemas']['CertificateView'];
const KEY = ['student', 'parent', 'certificates'] as const;

/**
 * Chứng chỉ trong chế độ phụ huynh (Nhóm 11, K6): với mỗi khoá có đề chứng chỉ, cho phụ huynh thấy em còn thiếu gì (điểm thi, dự án tốt nghiệp), nhập TÊN người nhận khi đủ điều kiện và nhận chứng
 * chỉ, tải PDF, chia sẻ link xác thực, sửa tên một lần và chọn có hiện dự án ở trang xác thực. Server kiểm điều kiện lúc cấp. Không có khoá nào có đề chứng chỉ thì không hiện gì.
 */
export function ParentCertificates() {
  const t = useTranslations('student.parent.certificates');
  const list = useQuery({ queryKey: KEY, queryFn: () => api.get<CourseView[]>('/api/student/parent/certificates'), retry: false });
  const courses = list.data ?? [];
  if (courses.length === 0) return null;
  return (
    <section aria-labelledby="certs-title" className={`flex flex-col gap-4 p-5 ${CARD}`}>
      <div>
        <h2 id="certs-title" className={H2}>{t('title')}</h2>
        <p className="mt-1 text-[15px] text-site-text-2">{t('lead')}</p>
      </div>
      {courses.map((course) => (
        <CourseRow key={course.courseId} course={course} />
      ))}
    </section>
  );
}

function CourseRow({ course }: { course: CourseView }) {
  const t = useTranslations('student.parent.certificates');
  const cert = course.certificate;
  return (
    <div className="flex flex-col gap-3 rounded-2xl bg-site-paper-2 p-4">
      <p className="font-display text-lg font-bold text-site-ink">{course.courseTitle}</p>
      {cert ? <Issued cert={cert} /> : course.eligible ? <Claim course={course} /> : (
        <ul className="flex flex-col gap-1 text-[15px] text-site-text-2">
          <li>{course.bestPercent == null ? t('examNone') : t(course.bestPercent >= (course.passScore ?? 0) ? 'examPassed' : 'examNotYet', { best: Math.round(course.bestPercent), pass: course.passScore ?? 0 })}</li>
          {course.capstoneStatus !== 'NOT_REQUIRED' ? <li>{t(`capstone.${course.capstoneStatus as 'NONE' | 'SUBMITTED' | 'REVISION' | 'APPROVED'}`)}</li> : null}
        </ul>
      )}
    </div>
  );
}

function Claim({ course }: { course: CourseView }) {
  const t = useTranslations('student.parent.certificates');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const id = useId();
  // Điền sẵn tên hồ sơ của bé; phụ huynh sửa cho đúng tên thật rồi tự xác nhận.
  const [name, setName] = useState(course.suggestedName ?? '');
  const [confirmed, setConfirmed] = useState(false);
  const clean = name.trim();
  const ready = clean.length >= 2 && confirmed;
  // Hiện dự án của trẻ ở trang công khai cần phụ huynh đồng ý: mặc định TẮT (V103 cũng mặc định false), không tick sẵn.
  const [show, setShow] = useState(false);
  const issue = useMutation({
    mutationFn: () => api.post<Certificate>(`/api/student/parent/certificates/${course.courseId}`, { holderName: clean, showProject: show, nameConfirmed: confirmed }),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: KEY }),
  });
  return (
    <form
      className="flex flex-col gap-3"
      onSubmit={(event) => {
        event.preventDefault();
        if (ready) issue.mutate();
      }}
    >
      <p className="text-[15px] font-semibold text-site-ink">{t('ready', { grade: t(`grades.${(course.grade ?? 'PASS') as 'PASS' | 'GOOD' | 'EXCELLENT'}`) })}</p>
      <label htmlFor={`${id}-name`} className="text-sm font-semibold text-site-ink">{t('nameLabel')}</label>
      <input id={`${id}-name`} value={name} onChange={(e) => { setName(e.target.value); setConfirmed(false); }} maxLength={80} autoComplete="off" className={KID_INPUT} />
      <p className="text-xs text-site-muted">{t('nameHint')}</p>
      {clean.length >= 2 && !/\s/.test(clean) ? <p className="text-sm font-semibold text-site-ink">{t('oneWord')}</p> : null}
      <label className="flex cursor-pointer items-start gap-3 text-[15px]">
        <input type="checkbox" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} className="mt-1 size-6 flex-none accent-site-navy" />
        <span>{t('confirm')}</span>
      </label>
      <label className="flex cursor-pointer items-start gap-3 text-[15px]">
        <input type="checkbox" checked={show} onChange={(e) => setShow(e.target.checked)} className="mt-1 size-6 flex-none accent-site-navy" />
        <span>{t('showProject')}</span>
      </label>
      {issue.isError ? <Notice tone="error">{errorText(issue.error)}</Notice> : null}
      <button type="submit" disabled={!ready || issue.isPending} aria-busy={issue.isPending || undefined} className={`${BTN_ORANGE} h-12 text-base disabled:opacity-60`}>{t('claim')}</button>
    </form>
  );
}

function Issued({ cert }: { cert: Certificate }) {
  const t = useTranslations('student.parent.certificates');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState(cert.holderName ?? '');
  const patch = useMutation({
    mutationFn: (body: { holderName?: string; showProject?: boolean }) => api.patch<Certificate>(`/api/student/parent/certificates/${cert.id}`, body),
    onSuccess: () => {
      setEditing(false);
      void queryClient.invalidateQueries({ queryKey: KEY });
    },
  });
  const revoked = cert.revokedAt != null;
  const link = cert.verifyUrl ?? '';
  return (
    <div className="flex flex-col gap-2 text-[15px] text-site-text-2">
      <p className="num font-display text-base font-bold text-site-ink">{cert.publicCode}</p>
      <p>
        {cert.holderName} · {t(`grades.${(cert.grade ?? 'PASS') as 'PASS' | 'GOOD' | 'EXCELLENT'}`)} · {format.dateTime(new Date(cert.issuedAt ?? 0), { dateStyle: 'medium' })}
      </p>
      {revoked ? <Notice tone="error">{t('revoked')}</Notice> : (
        <>
          <div className="flex flex-wrap gap-2">
            {(['vi', 'en'] as const).map((lang) => (
              <a key={lang} href={`/api/student/parent/certificates/${cert.id}/pdf?lang=${lang}`} className={`${BTN_NAVY} h-11 text-[15px] ${FOCUS}`} download>{t(`download.${lang}`)}</a>
            ))}
            {cert.nameEditable && !editing ? <button type="button" onClick={() => setEditing(true)} className={`h-11 rounded-xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink ${FOCUS}`}>{t('editName')}</button> : null}
          </div>
          {editing ? (
            <form className="flex flex-col gap-2" onSubmit={(e) => { e.preventDefault(); if (name.trim().length >= 2) patch.mutate({ holderName: name.trim() }); }}>
              <input aria-label={t('nameLabel')} value={name} onChange={(e) => setName(e.target.value)} maxLength={80} className={KID_INPUT} />
              <p className="text-xs text-site-muted">{t('editOnce')}</p>
              <button type="submit" disabled={patch.isPending} className={`${BTN_ORANGE} h-12 text-base`}>{t('saveName')}</button>
            </form>
          ) : null}
          <label className="flex cursor-pointer items-start gap-3">
            <input type="checkbox" checked={cert.showProject ?? false} disabled={patch.isPending} onChange={(e) => patch.mutate({ showProject: e.target.checked })} className="mt-1 size-6 flex-none accent-site-navy" />
            <span>{t('showProject')}</span>
          </label>
          <p className="break-all text-xs text-site-muted">{t('shareLink')}: {link}</p>
        </>
      )}
      {patch.isError ? <Notice tone="error">{errorText(patch.error)}</Notice> : null}
    </div>
  );
}
