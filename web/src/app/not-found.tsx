import { PageNotFound } from '@/shared/ui/PageNotFound';

/** Dự phòng chung: đường dẫn có đuôi file không có thật (proxy.ts không viết lại nên không thuộc khu nào). Không import font: xem ErrorScreen. */
export default function NotFound() {
  return <PageNotFound skin="site" home="/" />;
}
