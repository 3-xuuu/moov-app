/** Hình đại diện chọn sẵn cho hồ sơ con (khớp `FamilyService.AVATARS` của api: đổi một nơi thì đổi cả hai). Emoji để khỏi phải có ảnh; con không đưa ảnh thật vào hồ sơ. */
export const AVATARS = [
  { id: 'fox', emoji: '🦊' },
  { id: 'owl', emoji: '🦉' },
  { id: 'cat', emoji: '🐱' },
  { id: 'dog', emoji: '🐶' },
  { id: 'panda', emoji: '🐼' },
  { id: 'lion', emoji: '🦁' },
  { id: 'koala', emoji: '🐨' },
  { id: 'frog', emoji: '🐸' },
  { id: 'bear', emoji: '🐻' },
  { id: 'robot', emoji: '🤖' },
  { id: 'bunny', emoji: '🐰' },
  { id: 'penguin', emoji: '🐧' },
] as const;

export type AvatarId = (typeof AVATARS)[number]['id'];

export const avatarEmoji = (id: string | null | undefined) => AVATARS.find((a) => a.id === id)?.emoji ?? '🙂';
