"""Máy chủ tĩnh thử có CORS: /jr/ thật PHẢI trả Access-Control-Allow-Origin (ảnh crossOrigin từ iframe origin mờ).
Dùng: python3 serve.py <thư mục> <cổng>"""
import http.server, os, sys

os.chdir(sys.argv[1])


class Handler(http.server.SimpleHTTPRequestHandler):
    def end_headers(self):
        self.send_header('Access-Control-Allow-Origin', '*')
        super().end_headers()

    def log_message(self, *args):
        pass


http.server.ThreadingHTTPServer(('127.0.0.1', int(sys.argv[2])), Handler).serve_forever()
