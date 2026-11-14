import { initials } from '@/shared/initials';
import { UserIcon } from '@/shared/ui/icons';

/**
 * Nội dung avatar của học sinh: chữ đầu của biệt danh; chưa có biệt danh thì hình người. Không lấy chữ từ liên hệ dạng che:
 * "+84•••" ra dấu "+", "h•••@" ra một chữ không nói gì (học sinh không có tên thật trong hệ thống).
 */
export function StudentAvatarMark({ nickname }: { nickname?: string }) {
  return nickname ? <>{initials(nickname, 'first')}</> : <UserIcon />;
}
