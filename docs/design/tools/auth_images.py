"""Cắt ảnh dọc cho cột trái của trang đăng nhập, đăng ký (Figma v3, khung V0-09 trở đi).

Chạy từ gốc repo: python3 docs/design/tools/auth_images.py
- auth-login.webp: nửa trái bản đồ Thành Phố Robot (băng chuyền ghép hình), như khung đăng nhập trên Figma.
- auth-register.webp: giữa ảnh hero (đảo cây, hành tinh đại dương), lấy từ ảnh đã thay sao bằng hành tinh (swap_sparkles.py).
"""
from PIL import Image

robot = Image.open('docs/design/assets/map-robot.jpg').convert('RGB')
robot.crop((0, 0, 540, 864)).save('web/public/site/auth-login.webp', quality=80, method=6)

hero = Image.open('web/public/site/hero-worlds.webp').convert('RGB')
hero.crop((520, 0, 1060, 864)).save('web/public/site/auth-register.webp', quality=80, method=6)
