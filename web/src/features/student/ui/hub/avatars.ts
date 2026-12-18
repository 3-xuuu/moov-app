/**
 * Avatar miễn phí em chọn lúc mới vào (không cần cấp độ hay mua, khác trang phục ở Cửa hàng). Khoá khớp `Gamification.AVATARS` của api và ảnh `public/site/avatars/<khoá>.webp`:
 * thêm avatar thì thêm cả hai chỗ.
 */
export const AVATAR_KEYS = ['kid-girl-pigtails', 'kid-boy-glasses', 'kid-girl-hijab', 'kid-boy-cap', 'kid-girl-bob', 'kid-boy-freckles'] as const;

/** Diện mạo của một bạn chơi (api `Look`: avatar, trang phục, khung) thành các prop của `AvatarFace`. */
export function lookProps(look: { avatar?: string; outfit?: string; frame?: string } | undefined) {
  return { avatar: look?.avatar, outfit: look?.outfit, frame: look?.frame };
}

export function avatarImage(key: string | undefined | null): string | null {
  return key && (AVATAR_KEYS as readonly string[]).includes(key) ? `/site/avatars/${key}.webp` : null;
}
