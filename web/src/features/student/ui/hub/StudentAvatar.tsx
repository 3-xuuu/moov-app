'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { UserIcon } from './icons';
import { useStudentProgress } from './queries';
import { itemImage } from './shop';

/**
 * Hình đại diện của học sinh: chữ đầu của biệt danh trên nền navy, chưa có biệt danh thì hình người. Học sinh không có tên
 * thật hay ảnh trong hệ thống (dữ liệu trẻ em, plan mục 4.9), nên không dùng ảnh avatar mẫu của Figma.
 *
 * `items` (hồ sơ): hiện thêm trang phục và khung đang dùng từ Cửa hàng (`progress.outfit`, `progress.frame`). Ở thanh trên (nhỏ)
 * không hiện: khung và áo chỉ nhìn rõ từ khoảng 80px.
 */
export function StudentAvatar({ size, items = false }: { size: number; items?: boolean }) {
  const progress = useStudentProgress();
  const initial = progress.data?.nickname ? Array.from(progress.data.nickname.trim())[0]?.toLocaleUpperCase() : undefined;
  const outfit = items ? itemImage(progress.data?.outfit) : null;
  const frame = items ? itemImage(progress.data?.frame) : null;
  return (
    <span aria-hidden="true" style={{ width: size, height: size, fontSize: size * 0.42 }} className="relative grid shrink-0 place-items-center">
      <span className="grid size-full place-items-center overflow-hidden rounded-full border-[3px] border-site-cyan bg-site-navy font-display font-bold text-white">
        {outfit ? <img src={outfit} alt="" className="h-[96%] w-auto object-contain" /> : (initial ?? <UserIcon size={size * 0.48} />)}
      </span>
      {frame ? <img src={frame} alt="" className="pointer-events-none absolute -inset-[14%] size-[128%] max-w-none object-contain" /> : null}
    </span>
  );
}
