"""Máy chủ tĩnh thử có CORS: /jr/ thật PHẢI trả Access-Control-Allow-Origin (ảnh crossOrigin từ iframe origin mờ).
Dùng: python3 serve.py <thư mục dist/jr> <cổng>   (/jr/... lấy từ dist/jr; mọi đường khác lấy từ thư mục test/ này, ví dụ /parent.html)"""
import http.server, os, sys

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
        super().end_headers()

    def log_message(self, *args):
        pass


http.server.ThreadingHTTPServer(('127.0.0.1', int(sys.argv[2])), Handler).serve_forever()
