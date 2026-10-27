import type { ReactNode } from 'react';

/** Một hàng cài đặt: cột nhãn (tiêu đề và giải thích) bên cạnh panel; điện thoại thì xếp chồng. */
export function SettingsRow({ title, hint, children }: { title: string; hint: ReactNode; children: ReactNode }) {
  return (
    <section className="grid gap-4 lg:grid-cols-[280px_minmax(0,1fr)] lg:gap-10">
      <div>
        <h2 className="text-base font-semibold">{title}</h2>
        <p className="mt-1 text-sm text-muted">{hint}</p>
      </div>
      <div className="rounded-[var(--radius-card)] border border-border bg-surface p-5">{children}</div>
    </section>
  );
}
