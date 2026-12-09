'use client';

import { AppViewer } from './AppViewer';
import { JrViewer } from './JrViewer';
import type { ShowcaseKind } from './kinds';
import { StageViewer } from './StageViewer';

/**
 * Phát một mục của phòng trưng bày theo loại. `base` là đường dẫn api của mục (học sinh: `/api/student/showcase/items/<id>`; giáo viên: `/api/admin/showcase/<id>`),
 * trả `/run` cho APP và `/file` cho STAGE và JR (Sân khấu Bé chơi xem bằng `JrViewer`, J2).
 */
export function ShowcasePreview({ kind, base, storage }: { kind: ShowcaseKind; base: string; storage: string }) {
  if (kind === 'APP') return <AppViewer runUrl={`${base}/run`} storage={storage} />;
  if (kind === 'STAGE') return <StageViewer fileUrl={`${base}/file`} />;
  return <JrViewer fileUrl={`${base}/file`} />;
}
