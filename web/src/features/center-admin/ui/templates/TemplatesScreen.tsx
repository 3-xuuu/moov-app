'use client';

/* eslint-disable @next/next/no-img-element -- ảnh hành tinh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { useTemplates, type TemplateSummary } from './queries';

/**
 * Mẫu khoá học (C2, thay Kho Moov): lưới thẻ các mẫu Moov đã xuất bản, mỗi thẻ có thế giới, tên, số chương và bài học, cấp độ. Bấm thẻ để xem khung rồi "Dùng mẫu này" hay
 * "Nhờ AI soạn theo mẫu". Chưa có frame Figma (plan mục 4.7): dựng theo lưới thẻ của màn Khoá học.
 */
export function TemplatesScreen() {
  const t = useTranslations('centerAdmin.templates');
  const errorText = useErrorMessage();
  const templates = useTemplates();
  const items = templates.data ?? [];

  return (
    <div className="flex flex-col gap-5">
      <div>
        <h1 className="text-2xl leading-8 font-bold">{t('title')}</h1>
        <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
      </div>
      {templates.isError ? <Notice tone="error">{errorText(templates.error)}</Notice> : null}
      {templates.isPending ? <p className="text-sm text-muted">…</p> : null}
      {templates.isSuccess && items.length === 0 ? <p className="rounded-[var(--radius-card)] border border-border bg-surface p-5 text-sm text-muted">{t('empty')}</p> : null}
      {items.length > 0 ? (
        <ul className="grid grid-cols-1 gap-5 sm:grid-cols-2 xl:grid-cols-3">
          {items.map((template) => (template.id ? <TemplateCard key={template.id} template={template} /> : null))}
        </ul>
      ) : null}
    </div>
  );
}

function TemplateCard({ template }: { template: TemplateSummary }) {
  const t = useTranslations('centerAdmin.templates');
  const tWorld = useTranslations('student.worlds');
  const id = template.id ?? '';
  const world = worldOfCourse(id, template.world);
  const levels = template.levels ?? [];
  return (
    <li className="flex flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      <div className="grid h-40 place-items-center bg-raised">
        <img src={planetImage(world)} alt="" width={140} height={140} loading="lazy" className="size-[140px] object-contain" />
      </div>
      <div className="flex flex-1 flex-col gap-1 p-4">
        <p className="text-xs font-semibold text-muted">
          {tWorld(world.slug)}
          {levels.length > 0 ? ` · ${levels.join(', ')}` : ''}
        </p>
        <h2 className="text-base leading-snug font-semibold">{template.title}</h2>
        {template.description ? <p className="line-clamp-2 text-sm text-muted">{template.description}</p> : null}
        <p className="num mt-1 text-sm text-muted">{t('counts', { modules: template.modules ?? 0, lessons: template.lessons ?? 0 })}</p>
        <div className="mt-auto pt-4">
          <Link
            href={`/admin/templates/${id}`}
            aria-label={t('viewNamed', { title: template.title ?? '' })}
            className="inline-flex min-h-10 items-center text-sm font-semibold text-accent hover:underline"
          >
            {t('view')}
          </Link>
        </div>
      </div>
    </li>
  );
}
