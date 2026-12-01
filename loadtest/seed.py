#!/usr/bin/env python3
"""Dựng dữ liệu cho load test (plan mục 7.4): trung tâm, khoá học, mã, học sinh đã kích hoạt, rồi ghi `students.json` cho k6.

Chỉ dùng thư viện chuẩn của Python 3. Chạy trên VM load test (hoặc máy dev) khi api chạy với `moovapp.email.sender=log`:
OTP (học sinh chỉ đăng nhập bằng email) và link đặt mật khẩu được đọc từ LOG của api, không đọc DB. Không bao giờ chạy với prod.

Api phải khởi động với hạn mức theo IP đã nâng (một máy dựng hàng trăm học sinh), xem loadtest/README.md:
  MOOVAPP_STUDENT_AUTH_OTP_PER_IP_PER_DAY, MOOVAPP_STUDENT_AUTH_OTP_VERIFY_PER_IP_PER_QUARTER_HOUR
Đăng ký trung tâm tối đa 5 lần mỗi giờ mỗi IP (qua Caddy): --centers không quá 5.

Ví dụ trên VM (qua Caddy, TLS thật):
  python3 loadtest/seed.py --domain loadtest.example.com --log-cmd 'docker compose logs --no-color --since 10m api'
Ví dụ ở máy dev (api chạy trực tiếp, log ra file):
  python3 loadtest/seed.py --domain app.localhost --scheme http --port 3000 --direct-url http://localhost:8081 \
      --log-file /tmp/api.log --students 5 --centers 2
"""
import argparse
import json
import random
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

PASSWORD = "load-test-password-123"


def say(message):
    print(time.strftime("%H:%M:%S"), message, flush=True)


class Api:
    """Một "trình duyệt": giữ cookie tay (không theo cờ Secure, để chạy được cả qua http ở dev)."""

    def __init__(self, args):
        self.args = args
        self.cookies = {}

    def origin(self, host):
        port = f":{self.args.port}" if self.args.port else ""
        return f"{self.args.scheme}://{host}{port}"

    def call(self, method, path, host, body=None, ok=(200, 201, 202, 204), ip=None, raw=False):
        status, payload, set_cookies = self._once(method, path, host, body, ip)
        if status == 401 and "moov_rt" in self.cookies and path != "/api/auth/refresh":
            # Access token của nhân sự sống 15 phút mà seed 300 học sinh có thể lâu hơn: làm mới phiên rồi gửi lại một lần.
            self._once("POST", "/api/auth/refresh", self.args.domain, None, None)
            status, payload, set_cookies = self._once(method, path, host, body, ip)
        if status not in ok:
            raise RuntimeError(f"{method} {path} -> {status}: {payload[:300].decode(errors='replace')}")
        if raw:
            return status, payload
        return status, (json.loads(payload) if payload else None)

    def _once(self, method, path, host, body, ip):
        base = self.args.direct_url or self.origin(host)
        headers = {"Origin": self.origin(host), "Accept": "application/json"}
        if self.args.direct_url:
            headers["X-Forwarded-Host"] = host
            # Chỉ có tác dụng khi gọi thẳng api (Caddy ghi đè X-Client-IP): mỗi lần một IP riêng để tránh hạn mức theo IP.
            headers["X-Client-IP"] = ip or "10.%d.%d.%d" % (random.randint(1, 250), random.randint(1, 250), random.randint(1, 250))
        if self.cookies:
            headers["Cookie"] = "; ".join(f"{name}={value}" for name, (value, _path) in self.cookies.items())
        data = None
        if body is not None:
            data = json.dumps(body).encode()
            headers["Content-Type"] = "application/json"
        request = urllib.request.Request(base + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                status, payload, set_cookies = response.status, response.read(), response.headers.get_all("Set-Cookie") or []
        except urllib.error.HTTPError as error:
            status, payload, set_cookies = error.code, error.read(), error.headers.get_all("Set-Cookie") or []
        for header in set_cookies:
            self._remember(header)
        return status, payload, set_cookies

    def _remember(self, header):
        parts = [part.strip() for part in header.split(";")]
        name, _, value = parts[0].partition("=")
        path = next((p.split("=", 1)[1] for p in parts[1:] if p.lower().startswith("path=")), "/")
        if value == "":
            self.cookies.pop(name, None)
        else:
            self.cookies[name] = (value, path)

    def cookie(self, name):
        value, path = self.cookies[name]
        return {"name": name, "value": value, "path": path}


class Log:
    """Đọc log api (file hoặc lệnh) để lấy OTP và link đặt mật khẩu."""

    def __init__(self, args):
        self.file = args.log_file
        self.cmd = args.log_cmd
        self.offset = 0
        if self.file:
            with open(self.file, "rb") as handle:
                handle.seek(0, 2)
                self.offset = handle.tell()

    def text(self):
        if self.file:
            with open(self.file, "rb") as handle:
                handle.seek(self.offset)
                return handle.read().decode(errors="replace")
        return subprocess.run(self.cmd, shell=True, check=True, capture_output=True, text=True).stdout

    def wait(self, finder, what, seconds=60):
        deadline = time.time() + seconds
        while True:
            found = finder(self.text())
            if found:
                return found
            if time.time() > deadline:
                raise RuntimeError(f"Không thấy {what} trong log api sau {seconds} giây (api có chạy với sender=log không?)")
            time.sleep(0.5)

    def email_token(self, email, template, key):
        pattern = re.compile(rf"to={re.escape(email)} template={re.escape(template)} .*?{key}=(\S+?)[,}}\s]")

        def find(text):
            matches = pattern.findall(text)
            if not matches:
                return None
            return urllib.parse.parse_qs(urllib.parse.urlparse(matches[-1]).query).get("token", [None])[0]

        return self.wait(find, f"email {template} cho {email}")

    def otps(self, emails):
        # Email OTP đi qua hàng đợi: worker gửi sau vài giây, bản gửi log in "[DEV EMAIL] to=... template=student-otp ... code=...".
        patterns = {email: re.compile(rf"to={re.escape(email)} template=student-otp .*?code=(\d{{6}})") for email in emails}
        found = {}

        def find(text):
            for email, pattern in patterns.items():
                matches = pattern.findall(text)
                if matches:
                    found[email] = matches[-1]
            return found if len(found) == len(emails) else None

        return self.wait(find, f"OTP của {len(emails)} email", seconds=120)


def staff_login(api, log, platform_host, email, how, template):
    """Đặt mật khẩu qua link trong log (quên mật khẩu hoặc thư chào) rồi đăng nhập. `how` là tham số của link trong thư."""
    token = log.email_token(email, template, how)
    api.call("POST", "/api/auth/set-password", platform_host, {"token": token, "password": PASSWORD})
    api.cookies.clear()
    api.call("POST", "/api/auth/login", platform_host, {"email": email, "password": PASSWORD})


def moov_admin(args, log):
    api = Api(args)
    platform = args.domain
    api.call("POST", "/api/auth/forgot-password", platform, {"email": args.moov_admin_email})
    staff_login(api, log, platform, args.moov_admin_email, "resetUrl", "password-reset")
    return api


def create_center(args, log, admin, index):
    suffix = uuid.uuid4().hex[:6]
    label = f"{args.prefix}-{index}-{suffix}"
    email = f"owner-{label}@example.com"
    api = Api(args)
    # Địa chỉ (slug) do api sinh từ tên trung tâm (C1) và ngôn ngữ theo nước: đọc slug từ phản hồi, không tự đặt.
    # Tên có hậu tố ngẫu nhiên nên slug không trùng giữa các lần chạy.
    _, registered = api.call("POST", "/api/public/centers/register", args.domain,
                             {"centerName": f"Load test {label}", "ownerFullName": "Load Test Owner", "ownerEmail": email,
                              "billingCountry": "VN", "acceptTerms": True})
    slug = registered["slug"]
    host = f"{slug}.{args.domain}"
    staff_login(api, log, args.domain, email, "setPasswordUrl", "owner-welcome")
    _, found = admin.call("GET", f"/api/moov-admin/centers?q={slug}&size=5", args.domain)
    center_id = next(item["id"] for item in found["items"] if item["slug"] == slug)
    return {"api": api, "slug": slug, "host": host, "email": email, "id": center_id}


def second_owner_session(args, center):
    """Phiên đăng nhập thứ hai của chủ trung tâm. Refresh token xoay vòng và dùng lại là bị thu hồi cả phiên, nên mỗi luồng của
    k6 (xuất báo cáo, tạo lô) cần phiên RIÊNG, không dùng chung một token."""
    api = Api(args)
    api.call("POST", "/api/auth/login", args.domain, {"email": center["email"], "password": PASSWORD})
    return api.cookie("moov_rt")


def grant_credits(args, admin, center, credits):
    admin.call("POST", f"/api/moov-admin/centers/{center['id']}/credit-adjustments", args.domain,
               {"delta": credits, "note": "load test", "requestId": str(uuid.uuid4())})


def build_course(center):
    """Một khoá, một bài học: 2 CONTENT, 2 MCQ, 1 NUMERIC (đủ đa dạng, đáp án đơn giản). Trả về id và câu trả lời hợp lệ."""
    api, host = center["api"], center["host"]
    _, course = api.call("POST", "/api/admin/courses", host, {"title": "Load test course"})
    course_id = course["id"]
    _, tree = api.call("POST", f"/api/admin/courses/{course_id}/modules", host, {"title": "Unit 1"})
    module_id = tree["modules"][0]["id"]
    _, tree = api.call("POST", f"/api/admin/courses/{course_id}/modules/{module_id}/lessons", host, {"title": "Lesson 1", "kind": "STANDARD"})
    lesson_id = tree["modules"][0]["lessons"][0]["id"]
    mcq = {"prompt": [{"type": "TEXT", "markdown": "2 + 2 = ?"}],
           "options": [{"id": "a", "text": "4", "correct": True}, {"id": "b", "text": "5", "correct": False}], "multiple": False}
    specs = [
        ("CONTENT", "Đọc 1", {"blocks": [{"type": "TEXT", "markdown": "Xin chào"}]}, {}),
        ("MCQ", "Trắc nghiệm 1", mcq, {"optionIds": ["a"]}),
        ("CONTENT", "Đọc 2", {"blocks": [{"type": "TEXT", "markdown": "Tiếp theo"}]}, {}),
        ("MCQ", "Trắc nghiệm 2", mcq, {"optionIds": ["b"]}),
        ("NUMERIC", "Tính", {"prompt": [{"type": "TEXT", "markdown": "2 + 3 = ?"}], "answer": 5, "tolerance": 0}, {"value": 5}),
    ]
    activities = []
    for kind, title, content, answer in specs:
        _, tree = api.call("POST", f"/api/admin/courses/{course_id}/lessons/{lesson_id}/activities", host,
                           {"type": kind, "title": title, "content": content})
    for activity in tree["modules"][0]["lessons"][0]["activities"]:
        answer = next(spec[3] for spec in specs if spec[1] == activity["title"])
        activities.append({"id": activity["id"], "type": activity["type"], "answer": answer})
    api.call("POST", f"/api/admin/courses/{course_id}/publish", host)
    return course_id, lesson_id, activities


def issue_batch(center, course_id, quantity, label):
    _, batch = center["api"].call("POST", "/api/admin/code-batches", center["host"],
                                  {"courseId": course_id, "quantity": quantity, "durationMonths": 3, "validityFrom": "ACTIVATION",
                                   "label": label, "requestId": str(uuid.uuid4())})
    return batch["id"]


def batch_codes(center, batch_id):
    codes, page = [], 0
    while True:
        _, result = center["api"].call("GET", f"/api/admin/code-batches/{batch_id}/codes?page={page}&size=100", center["host"])
        codes += [item["code"] for item in result["items"] if item["status"] == "AVAILABLE"]
        page += 1
        if page * result["size"] >= result["total"]:
            return codes


def seed_students(args, log, center, codes, count):
    emails = [f"hs{index:08d}@loadtest.example.com" for index in range(args.student_start, args.student_start + count)]
    students = []
    for start in range(0, count, args.chunk):
        chunk = emails[start:start + args.chunk]
        apis = {}
        for email in chunk:
            apis[email] = Api(args)
            apis[email].call("POST", "/api/student/auth/otp", center["host"], {"identifier": email, "locale": "vi"}, ok=(200, 202))
        say(f"Đã xin OTP cho {len(chunk)} học sinh, đọc log…")
        otps = log.otps(chunk)
        for position, email in enumerate(chunk):
            api = apis[email]
            _, session = api.call("POST", "/api/student/auth/otp/verify", center["host"], {"identifier": email, "code": otps[email], "locale": "vi"})
            if not session.get("deviceRegistered", True):
                # Tài khoản đã đủ máy (device.max_active): cookie thiết bị không đăng ký được, mọi request học bài sau đó trả 409.
                raise RuntimeError(f"{email} đã đủ thiết bị: dùng dải số khác (--student-start) hoặc DB mới")
            api.call("POST", "/api/student/activate", center["host"], {"code": codes[start + position], "acceptTerms": True})
            students.append({"email": email, "refresh": api.cookie("moov_sr"), "device": api.cookie("moov_dv")})
        say(f"Đã kích hoạt {len(students)}/{count} học sinh")
    return students


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--domain", required=True, help="tên miền gốc (APP_DOMAIN của api), ví dụ loadtest.example.com hoặc app.localhost")
    parser.add_argument("--scheme", default="https")
    parser.add_argument("--port", default="", help="cổng của origin công khai nếu khác 80/443 (dev: 3000)")
    parser.add_argument("--direct-url", default="", help="gọi thẳng api (http://localhost:8080) thay vì qua Caddy; thêm X-Forwarded-Host")
    parser.add_argument("--log-file", default="", help="file log của api (dev)")
    parser.add_argument("--log-cmd", default="", help="lệnh in log gần đây của api, ví dụ 'docker compose logs --no-color --since 10m api'")
    parser.add_argument("--students", type=int, default=300)
    parser.add_argument("--centers", type=int, default=5, help="tổng số trung tâm, gồm trung tâm của học sinh; tối đa 5 (hạn mức đăng ký theo IP)")
    parser.add_argument("--batch-size", type=int, default=1000, help="số mã của lô xuất PDF và Excel ở mỗi trung tâm xuất")
    parser.add_argument("--big-batch", type=int, default=10000, help="lô chỉ xuất Excel ở trung tâm cuối (0 là bỏ); nâng code.max_per_batch")
    parser.add_argument("--moov-admin-email", default="admin@moov.localhost")
    parser.add_argument("--prefix", default="lt")
    parser.add_argument("--student-start", type=int, default=None,
                        help="số đầu của dải email giả (hsNNNNNNNN@loadtest.example.com); mặc định NGẪU NHIÊN mỗi lần: dùng lại dải "
                             "cũ thì mỗi tài khoản tích thêm thiết bị và tới lần thứ ba không đăng ký được máy")
    parser.add_argument("--chunk", type=int, default=100, help="số học sinh mỗi đợt xin OTP (OTP hết hạn sau 5 phút)")
    parser.add_argument("--out", default="loadtest/students.json")
    args = parser.parse_args()
    if args.domain == "moovpark.com" or args.domain.endswith(".moovpark.com"):
        parser.error("không chạy seed với tên miền của prod (nó sửa setting nền tảng, cộng credit và tạo trung tâm giả)")
    if args.student_start is None:
        args.student_start = random.randint(10_000_000, 90_000_000 - args.students)
    if bool(args.log_file) == bool(args.log_cmd):
        parser.error("đặt đúng một trong --log-file và --log-cmd")
    if not 1 <= args.centers <= 5 and not args.direct_url:
        parser.error("--centers tối đa 5 khi đi qua Caddy (hạn mức đăng ký trung tâm theo IP)")

    log = Log(args)
    say("Đăng nhập Moov admin")
    admin = moov_admin(args, log)
    if args.big_batch > 1000:
        admin.call("PUT", "/api/moov-admin/settings/code.max_per_batch", args.domain, {"value": args.big_batch})

    result = {"domain": args.domain, "origin": None, "centers": []}
    for index in range(args.centers):
        center = create_center(args, log, admin, index)
        say(f"Trung tâm {center['slug']}")
        grant_credits(args, admin, center, 100_000)
        course_id, lesson_id, activities = build_course(center)
        entry = {"slug": center["slug"], "host": center["host"], "origin": api_origin(args, center["host"]),
                 "ownerRefresh": center["api"].cookie("moov_rt"), "courseId": course_id, "batches": []}
        if index == 0:
            entry["issuerRefresh"] = second_owner_session(args, center)
            codes_batch = issue_batch(center, course_id, args.students, "học sinh load test")
            entry.update(lessonId=lesson_id, activities=activities,
                         students=seed_students(args, log, center, batch_codes(center, codes_batch), args.students))
            result["origin"] = entry["origin"]
        # Mọi trung tâm đều có một lô để xuất PDF và Excel; trung tâm cuối thêm lô lớn chỉ xuất Excel (PDF trần 2.000 thẻ).
        entry["batches"].append({"id": issue_batch(center, course_id, args.batch_size, "xuất"), "kind": "pdf+xlsx"})
        if args.big_batch > 1000 and index == args.centers - 1:
            entry["batches"].append({"id": issue_batch(center, course_id, args.big_batch, "lô lớn"), "kind": "xlsx"})
        result["centers"].append(entry)

    with open(args.out, "w") as handle:
        json.dump(result, handle, ensure_ascii=False, indent=1)
    say(f"Xong: {args.out}. Refresh token của học sinh và trung tâm xoay vòng khi dùng: mỗi lần chạy k6 phải seed lại.")


def api_origin(args, host):
    port = f":{args.port}" if args.port else ""
    return f"{args.scheme}://{host}{port}"


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as error:
        print(f"LỖI: {error}", file=sys.stderr)
        sys.exit(1)
