"""Đổi mã màu viết cứng trong mockup về bảng màu logo Moov App (navy #074694, cyan #50cddf, cam).
Usage: python3 -I docs/design/tools/brandmap.py <file.html> [...]
Chỉ đổi màu "lạc thương hiệu" (tím, xanh hoàng gia, xanh tím nhạt, cam đỏ). Màu ngữ nghĩa (xanh lá đúng,
đỏ sai) và vàng huy chương giữ nguyên."""
import re
import sys

MAP = {
    # cam đỏ cũ -> cam logo
    '#ff6a13': '#f58440', '#ff7a1a': '#f58440', '#ef5f12': '#f58440', '#e2540a': '#e06d2c',
    '#ff9a3c': '#ff924e', '#ff9a4d': '#ff924e', '#ffab3d': '#ff924e',
    '#c94a05': '#c8571a', '#a63d06': '#c8571a', '#b44c00': '#c8571a', '#c2560c': '#c8571a',
    # tím -> navy logo
    '#6a45e8': '#074694', '#7c5cff': '#074694', '#6440e6': '#074694', '#4b2bb8': '#074694',
    '#9a7bff': '#2f7fd0', '#9b7bff': '#2f7fd0', '#a68bff': '#2f7fd0', '#7c3aed': '#0e7490',
    '#4425b0': '#052c5f', '#5434d6': '#052c5f', '#3b2a8c': '#052c5f', '#4f2fc6': '#052c5f',
    '#efe9ff': '#e7f0f9',
    # xanh hoàng gia / trời sao -> navy logo
    '#1d4ed8': '#074694', '#2d66d8': '#074694', '#3f63e0': '#074694', '#2f6fe0': '#074694',
    '#1d6fe0': '#074694', '#2945b8': '#074694', '#3a5bd8': '#074694', '#1d4aa6': '#063a7a',
    '#2b3a9b': '#063a7a', '#1e2c78': '#063a7a', '#2a3c9e': '#063a7a', '#3b4fc4': '#0d55ad',
    '#172566': '#052c5f', '#0b1546': '#052c5f', '#0b1640': '#052c5f', '#13215a': '#052c5f',
    '#101a5a': '#052c5f', '#0a1342': '#052c5f', '#18256c': '#052c5f', '#24348f': '#063a7a',
    # chữ và nền xanh tím nhạt -> xanh nhạt của navy/cyan
    '#bcd0ff': '#cfe3f5', '#c9d6ff': '#cfe3f5', '#cfdaff': '#cfe3f5', '#c3d0f5': '#cfe3f5',
    '#c9d4ff': '#cfe3f5', '#b8c6f0': '#cfe3f5', '#d6e0ff': '#dce9f6', '#dbe4ff': '#dce9f6',
    '#e3eaff': '#e7f0f9', '#dfe7ff': '#e7f0f9', '#dbe6ff': '#e7f0f9', '#e6efff': '#e7f0f9',
    '#eef3ff': '#eef5fb', '#d5defc': '#dce9f6', '#eef2ff': '#eef5fb', '#f3f6ff': '#f2f7fc',
    '#e3e9f5': '#e1ebf5', '#d5deee': '#d8e5f2', '#b9c3dd': '#c5d6ea',
    # cyan lệch -> cyan logo
    '#2bc4dc': '#50cddf', '#5fd3e6': '#50cddf', '#4fd0e2': '#50cddf', '#34c7d6': '#50cddf',
    '#1688a0': '#1b9fb4', '#128aa6': '#1b9fb4', '#1f8fb4': '#1b9fb4', '#0d5f7a': '#0e6f80',
}

for path in sys.argv[1:]:
    s = open(path, encoding='utf-8').read()
    n = 0

    def sub(m):
        global n
        v = MAP.get(m.group(0).lower())
        if v:
            n += 1
            return v
        return m.group(0)

    s = re.sub(r'#[0-9a-fA-F]{6}\b', sub, s)
    # Gradient tím cũ trên nút AI: rgba của tím -> rgba navy
    s = s.replace('rgba(154,123,255', 'rgba(80,205,223').replace('rgba(10,18,56', 'rgba(5,44,95').replace('rgba(11,22,64', 'rgba(5,44,95').replace('rgba(8,14,48', 'rgba(5,44,95').replace('rgba(11,22,52', 'rgba(5,44,95')
    open(path, 'w', encoding='utf-8').write(s)
    print(path, n, 'màu đã đổi')
