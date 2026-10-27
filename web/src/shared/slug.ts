/**
 * Slug của trung tâm = subdomain. Trùng ck_centers_slug (api V1__core_schema.sql), TenantResolver và SlugPolicy
 * trong api: đổi thì đổi cả bốn (AGENTS.md, mục Database). Slug cấm đăng ký do api kiểm tra lúc đăng ký.
 */
export const SLUG = /^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$/;

/** Gợi ý slug từ tên trung tâm: bỏ dấu tiếng Việt, chữ thường, khoảng trắng và ký tự lạ thành "-". */
export function suggestSlug(name: string): string {
  return name
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/[đĐ]/g, 'd')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 40)
    .replace(/-+$/g, '');
}
