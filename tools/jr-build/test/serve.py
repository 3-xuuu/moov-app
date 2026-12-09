"""Máy chủ tĩnh thử có CORS: /jr/ thật PHẢI trả Access-Control-Allow-Origin (ảnh crossOrigin từ iframe origin mờ).
/jr/ trả CÙNG Content-Security-Policy với web/next.config.mjs (không unsafe-eval, không script inline), để run-check.cjs bắt lỗi CSP như bản thật.
Dùng: python3 serve.py <thư mục dist/jr> <cổng>   (/jr/... lấy từ dist/jr; mọi đường khác lấy từ thư mục test/ này, ví dụ /parent.html)"""
import http.server, os, sys

# Giữ khớp với giá trị của '/jr/:path*' trong web/next.config.mjs.
CSP = ("sandbox allow-scripts; default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; "
       "media-src 'self' data: blob:; font-src 'self' data:; connect-src 'self' data: blob:; frame-ancestors 'self'")

HERE = os.path.dirname(os.path.abspath(__file__))
JR = os.path.abspath(sys.argv[1])


class Handler(http.server.SimpleHTTPRequestHandler):
    def translate_path(self, path):
        path = path.split('?', 1)[0].split('#', 1)[0]
        if path.startswith('/jr/'):
            self.directory = JR
            return super().translate_path(path[3:])
        self.directory = HERE
        return super().translate_path(path)

    def end_headers(self):
        self.send_header('Access-Control-Allow-Origin', '*')
        self.send_header('Cache-Control', 'no-store')
        if self.path.startswith('/jr/'):
            self.send_header('Content-Security-Policy', CSP)
        super().end_headers()

    def log_message(self, *args):
        pass


http.server.ThreadingHTTPServer(('127.0.0.1', int(sys.argv[2])), Handler).serve_forever()
