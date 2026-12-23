'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { CountryAvailability, availabilityIncomplete, availabilityText, type Availability } from '@/shared/ui/CountryAvailability';
import { FormDialog } from '@/shared/ui/FormDialog';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type CountriesView = components['schemas']['CourseCountriesView'];

const countriesKey = (courseId: string) => ['admin', 'course', courseId, 'countries'] as const;

function useCourseCountries(courseId: string) {
  return useQuery({ queryKey: countriesKey(courseId), queryFn: () => api.get<CountriesView>(`/api/admin/courses/${courseId}/countries`) });
}

const toAvailability = (view: CountriesView): Availability => ({ all: view.all ?? true, countries: view.countries ?? [] });

/**
 * Hộp chọn nước hiện và bán của một khoá, lưu ngay khi bấm nút. Lần xuất bản đầu dùng chính hộp này (`submitLabel` là "Xuất bản"): lưu nước
 * xong mới gọi `onSaved`.
 */
export function CourseCountriesDialog({ courseId, submitLabel, onSaved, onCancel }: { courseId: string; submitLabel: string; onSaved: () => void; onCancel: () => void }) {
  const t = useTranslations('centerAdmin.studio.countries');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const current = useCourseCountries(courseId);
  // null: chưa chạm vào, đang theo giá trị đã lưu.
  const [picked, setPicked] = useState<Availability | null>(null);
  const value = picked ?? (current.data ? toAvailability(current.data) : null);
  const save = useMutation({
    mutationFn: (next: Availability) => api.put<CountriesView>(`/api/admin/courses/${courseId}/countries`, next),
    onSuccess: (view) => {
      queryClient.setQueryData(countriesKey(courseId), view);
      // Màn Sản phẩm tính nước của gói từ nước của khoá.
      void queryClient.invalidateQueries({ queryKey: ['admin', 'shop'] });
      onSaved();
    },
  });
  const error = current.isError ? current.error : save.isError ? save.error : null;

  return (
    <FormDialog
      title={t('title')}
      submitLabel={submitLabel}
      cancelLabel={t('cancel')}
      pending={save.isPending}
      submitDisabled={!value || availabilityIncomplete(value)}
      error={error ? errorText(error) : null}
      onCancel={onCancel}
      onSubmit={() => {
        if (value) save.mutate(value);
      }}
    >
      {value ? <CountryAvailability value={value} onChange={setPicked} disabled={save.isPending} /> : <p role="status" className="text-sm text-muted">{tCommon('loading')}</p>}
    </FormDialog>
  );
}

/**
 * Nút xuất bản dùng chung của các màn soạn (Studio, soạn bài, soạn đề). Khoá chưa xuất bản lần nào thì hỏi nước hiện và bán trước; đã chọn ở
 * lượt trước mà xuất bản lỗi (khoá còn thiếu bài) thì không hỏi lại.
 */
export function PublishCourseButton({ courseId, published, label, pending, disabled, onPublish }: { courseId: string; published: boolean; label: string; pending: boolean; disabled: boolean; onPublish: () => void }) {
  const [asking, setAsking] = useState(false);
  const [chosen, setChosen] = useState(false);
  return (
    <>
      <Button variant="primary" pending={pending} disabled={disabled} onClick={() => (published || chosen ? onPublish() : setAsking(true))}>
        {label}
      </Button>
      {asking ? (
        <CourseCountriesDialog
          courseId={courseId}
          submitLabel={label}
          onSaved={() => {
            setAsking(false);
            setChosen(true);
            onPublish();
          }}
          onCancel={() => setAsking(false)}
        />
      ) : null}
    </>
  );
}

/** Dòng "Hiện và bán ở: …" ở Studio, kèm nút đổi. */
export function CourseCountriesLine({ courseId }: { courseId: string }) {
  const t = useTranslations('centerAdmin.studio.countries');
  const tAvailability = useTranslations('common.availability');
  const locale = useLocale();
  const current = useCourseCountries(courseId);
  const [open, setOpen] = useState(false);
  if (!current.data) return null;
  return (
    <div className="mt-1 flex flex-wrap items-center gap-x-3 text-sm text-muted">
      <span>{t('line', { countries: availabilityText(toAvailability(current.data), locale, tAvailability('all')) })}</span>
      <Button onClick={() => setOpen(true)}>{t('change')}</Button>
      {open ? <CourseCountriesDialog courseId={courseId} submitLabel={t('save')} onSaved={() => setOpen(false)} onCancel={() => setOpen(false)} /> : null}
    </div>
  );
}
