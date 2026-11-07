"""Đổi nhãn VIẾT HOA CẢ CÂU trong nút và tiêu đề thành chữ thường câu ("HỌC TIẾP" -> "Học tiếp").
Usage: python3 -I docs/design/tools/sentcase.py <file.html> [...]
Giữ nguyên từ viết tắt (AI, QR, OTP, VS...) và tên riêng trong danh sách NAMES."""
import re
import sys

KEEP = {'AI', 'QR', 'OTP', 'SĐT', 'PIN', 'XP', 'VS', 'MH', 'PDF', 'VNPAY', 'ZNS', 'iOS', 'KET', 'PET', 'A1', 'A2',
        'B1', 'B2', 'IELTS', 'TOEIC', '1v1', '1', '2', '3', 'SMS', 'PWA', 'GĐ1', 'GĐ2', 'GĐ3'}
NAMES = ['Moov', 'Cambridge', 'Starters', 'Movers', 'Flyers', 'Scratch', 'Robot', 'Vườn Trên Mây', 'Rừng Phiêu Lưu',
         'Đại Dương Xanh', 'Vương Quốc Băng', 'Lâu Đài Cổ Tích', 'Kim Tự Tháp Số', 'Trạm Vũ Trụ', 'Thành Phố Robot',
         'Zalo', 'Safari', 'Toán', 'Lập', 'Khoa', 'Tom', 'Lily']


def fix(text):
    letters = [c for c in text if c.isalpha()]
    if len(letters) < 3 or text != text.upper():
        return text
    out = []
    for i, w in enumerate(text.split(' ')):
        core = w.strip('.,:!?()')
        if core in KEEP:
            out.append(w)
        else:
            out.append(w.lower())
    s = ' '.join(out)
    for n in NAMES:
        s = re.sub(r'(?<![\w])' + re.escape(n.lower()) + r'(?![\w])', n, s)
    m = re.search(r'[^\W\d_]', s)
    if m:
        s = s[:m.start()] + s[m.start()].upper() + s[m.start() + 1:]
    return s


PATTERNS = [
    r'(<span class="mv-btn[^"]*"[^>]*>)([^<]+)',
    r'(<div class="mv-btn[^"]*"[^>]*>)([^<]+)',
    r'(<button class="mv-btn[^"]*"[^>]*>)([^<]+)',
    r'(<div class="face"><h3>)([^<]+)',
    r'(<h3>)([A-ZÀ-Ỹ0-9 ·:.\-]{4,})(?=</h3>)',
]

for path in sys.argv[1:]:
    s = open(path, encoding='utf-8').read()
    count = 0
    for pat in PATTERNS:
        def rep(m):
            global count
            new = fix(m.group(2))
            if new != m.group(2):
                count += 1
            return m.group(1) + new
        s = re.sub(pat, rep, s)
    open(path, 'w', encoding='utf-8').write(s)
    print(path, count, 'nhãn đã đổi')
