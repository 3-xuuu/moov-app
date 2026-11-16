// Load test của Moov App (plan mục 7.4). Chạy bằng k6 trên một máy RIÊNG với VM đang đo (xem loadtest/README.md).
//
//   k6 run -e SEED_FILE=students.json loadtest/learn.js
//   k6 run -e VUS=50 -e DURATION=5m loadtest/learn.js              # thử nhỏ
//
// Ba kịch bản chạy song song:
//   students  300 học sinh ảo: mỗi em mở bài rồi nộp từng bài tập, MỘT request mỗi 15 đến 20 giây (giả định ở plan mục 4.12).
//   exports   mỗi trung tâm xuất PDF thẻ và Excel của lô mã (5 trung tâm cùng lúc; lô lớn chỉ Excel): đo thời gian, tỉ lệ 503
//             EXPORT_BUSY và 429. Api chỉ cho 30 lượt tải mỗi giờ mỗi trung tâm, nên các trung tâm cùng tải thành ĐỢT mỗi
//             EXPORT_PERIOD_MIN phút (mặc định 8: tối đa 3 lượt mỗi đợt, khoảng 23 lượt mỗi giờ) thay vì tải liên tục.
//   issue     một trung tâm tạo lô 1.000 mã rồi xuất PDF thẻ ngay khi 300 học sinh đang học.
// Đạt khi (thresholds): p95 của học sinh dưới 500ms, lỗi dưới 1%. Container api không khởi động lại và RAM không chạm mem_limit
// là phần theo dõi trên VM (docker stats, docker compose ps), không đo được từ k6.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const seed = JSON.parse(open(__ENV.SEED_FILE || './students.json'));
const main = seed.centers[0];
const students = main.students;
const VUS = Number(__ENV.VUS || students.length);
const DURATION = __ENV.DURATION || '30m';
const THINK_MIN = Number(__ENV.THINK_MIN || 15);
const THINK_MAX = Number(__ENV.THINK_MAX || 20);
// Chạy thẳng vào api (không qua Caddy), ví dụ thử ở máy dev: -e BASE_URL=http://localhost:8080 -e DIRECT=1.
const DIRECT = Boolean(__ENV.DIRECT);
const EXPORT_PERIOD_MS = Number(__ENV.EXPORT_PERIOD_MIN || 8) * 60 * 1000;

if (VUS > students.length) {
  // Mỗi học sinh ảo là một phiên có refresh token xoay vòng: hai luồng dùng chung một học sinh sẽ bị coi là dùng lại token và
  // bị thu hồi cả phiên.
  throw new Error(`VUS=${VUS} nhiều hơn số học sinh đã seed (${students.length}). Seed thêm: loadtest/seed.py --students ${VUS}`);
}

const exportMs = new Trend('export_ms', true);
const exportPdfMs = new Trend('export_pdf_ms', true);
const issueBatchMs = new Trend('issue_batch_ms', true);
const exportBusy = new Counter('export_busy_503');
const exportLimited = new Counter('export_limited_429');
const refreshes = new Counter('session_refreshes');

export const options = {
  scenarios: {
    students: { executor: 'constant-vus', vus: VUS, duration: DURATION, exec: 'student', tags: { kind: 'student' } },
    exports: { executor: 'constant-vus', vus: seed.centers.length, duration: DURATION, startTime: '2m', exec: 'exporter', tags: { kind: 'export' } },
    issue: { executor: 'per-vu-iterations', vus: 1, iterations: 1, startTime: '3m', maxDuration: '10m', exec: 'issueBatch', tags: { kind: 'issue' } },
  },
  thresholds: {
    'http_req_duration{kind:student}': ['p(95)<500'],
    'http_req_failed{kind:student}': ['rate<0.01'],
    'checks{kind:student}': ['rate>0.99'],
  },
};

const uuid = () =>
  'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
  });
const between = (min, max) => min + Math.random() * (max - min);

/**
 * Một phiên (học sinh hay chủ trung tâm) với cookie tự quản. Không dùng jar của k6: cookie đăng nhập đặt `Domain` là tên miền
 * cha, jar sẽ giữ thêm một bản "host-only" cùng tên với bản cũ và gửi cả hai, api đọc bản đầu tiên (stale).
 */
class Session {
  constructor(center, refreshCookie, extra = {}, refreshPath, refreshEveryMs) {
    this.center = center;
    this.refreshEveryMs = refreshEveryMs;
    this.refreshName = refreshCookie.name;
    this.refreshPath = refreshPath;
    this.cookies = { [refreshCookie.name]: refreshCookie.value };
    for (const cookie of Object.values(extra)) this.cookies[cookie.name] = cookie.value;
    this.refreshedAt = 0;
  }

  url(path) {
    return (DIRECT ? __ENV.BASE_URL : this.center.origin) + path;
  }

  headers(names) {
    const headers = { 'Content-Type': 'application/json', Origin: this.center.origin, Accept: 'application/json' };
    if (DIRECT) headers['X-Forwarded-Host'] = this.center.host;
    headers.Cookie = names.filter((name) => this.cookies[name]).map((name) => `${name}=${this.cookies[name]}`).join('; ');
    return headers;
  }

  remember(res) {
    for (const [name, list] of Object.entries(res.cookies || {})) {
      if (list.length > 0) this.cookies[name] = list[0].value;
    }
  }

  /** moov_sr (và moov_rt của nhân sự) chỉ gửi tới endpoint làm mới, đúng phạm vi path của cookie. */
  refresh(tags) {
    const res = http.post(this.url(this.refreshPath), null, {
      headers: this.headers([this.refreshName, 'moov_dv']),
      jar: new http.CookieJar(),
      tags: Object.assign({ name: `POST ${this.refreshPath}` }, tags),
    });
    check(res, { 'refresh ok': (r) => r.status === 200 || r.status === 204 });
    this.remember(res);
    this.refreshedAt = Date.now();
    refreshes.add(1);
    return res;
  }

  /**
   * Làm mới trước khi access token hết hạn (học sinh 5 phút nên mỗi 4 phút, nhân sự 15 phút nên mỗi 12 phút), và một lần nữa nếu
   * api trả 401.
   */
  call(method, path, body, name, tags, cookieNames, discard = false) {
    if (Date.now() - this.refreshedAt > this.refreshEveryMs) this.refresh(tags);
    const send = () =>
      http.request(method, this.url(path), body === null ? null : JSON.stringify(body), {
        headers: this.headers(cookieNames),
        jar: new http.CookieJar(),
        tags: Object.assign({ name: `${method} ${name}` }, tags),
        // File PDF và Excel: bỏ thân phản hồi (đã đo thời gian, không cần giữ cả megabyte trong bộ nhớ của k6).
        responseType: discard ? 'none' : 'text',
      });
    let res = send();
    if (res.status === 401) {
      this.refresh(tags);
      res = send();
    }
    return res;
  }
}

const think = () => sleep(between(THINK_MIN, THINK_MAX));
let studentSession = null;

export function student() {
  const me = students[(__VU - 1) % students.length];
  const tags = { kind: 'student' };
  if (!studentSession) {
    studentSession = new Session(main, me.refresh, { device: me.device }, '/api/student/auth/refresh', 4 * 60 * 1000);
    studentSession.refresh(tags);
  }
  const names = ['moov_st', 'moov_dv'];
  const lesson = `/api/student/courses/${main.courseId}/lessons/${main.lessonId}`;

  // Mở bài.
  let res = studentSession.call('GET', lesson, null, '/api/student/courses/:course/lessons/:lesson', tags, names);
  check(res, { 'mở bài 200': (r) => r.status === 200 }, tags);
  think();

  // Làm lần lượt từng bài tập: mỗi lần nộp là một request, cách nhau 15 đến 20 giây.
  for (const activity of main.activities) {
    res = studentSession.call(
      'POST',
      `/api/student/courses/${main.courseId}/activities/${activity.id}/attempts`,
      { clientAttemptId: uuid(), answer: activity.answer },
      '/api/student/courses/:course/activities/:activity/attempts',
      tags,
      names,
    );
    check(res, { 'nộp bài 200': (r) => r.status === 200 || r.status === 201 }, tags);
    think();
  }

  // Xem tiến độ khoá học (như khi quay về bản đồ).
  res = studentSession.call('GET', `/api/student/courses/${main.courseId}`, null, '/api/student/courses/:course', tags, names);
  check(res, { 'tiến độ 200': (r) => r.status === 200 }, tags);
  think();
}

let exporterSession = null;

function ownerSession(center, refreshCookie) {
  const session = new Session(center, refreshCookie, {}, '/api/auth/refresh', 12 * 60 * 1000);
  session.refresh({ kind: 'export' });
  return session;
}

/**
 * Một ĐỢT của trung tâm: PDF thẻ (nếu có) rồi Excel của từng lô. Mọi trung tâm chờ tới cùng một mốc giờ (bội số của
 * EXPORT_PERIOD_MIN phút) rồi tải cùng lúc: đó mới là tình huống tranh nhau lượt dựng PDF của api (một bản mỗi instance), và giữ
 * số lượt tải mỗi giờ dưới hạn mức 30 của api. 503 EXPORT_BUSY và 429 là kết quả cần đếm, không phải lỗi.
 */
export function exporter() {
  const center = seed.centers[(__VU - 1) % seed.centers.length];
  const tags = { kind: 'export' };
  exporterSession = exporterSession || ownerSession(center, center.ownerRefresh);
  sleep((EXPORT_PERIOD_MS - (Date.now() % EXPORT_PERIOD_MS)) / 1000);
  for (const batch of center.batches) {
    const downloads = batch.kind === 'pdf+xlsx' ? [['cards.pdf', exportPdfMs], ['export.xlsx', exportMs]] : [['export.xlsx', exportMs]];
    for (const [file, trend] of downloads) {
      const res = exporterSession.call('GET', `/api/admin/code-batches/${batch.id}/${file}`, null, `/api/admin/code-batches/:batch/${file}`, tags, ['moov_at'], true);
      trend.add(res.timings.duration);
      if (res.status === 503) exportBusy.add(1);
      if (res.status === 429) exportLimited.add(1);
      check(res, { 'xuất 200, 429 hoặc 503 EXPORT_BUSY': (r) => r.status === 200 || r.status === 429 || r.status === 503 }, tags);
      sleep(between(1, 2));
    }
  }
}

/** Một lần: tạo lô 1.000 mã rồi xuất PDF thẻ của nó. */
export function issueBatch() {
  const center = main;
  const tags = { kind: 'issue' };
  const issuerSession = ownerSession(center, center.issuerRefresh);
  const started = Date.now();
  let res = issuerSession.call(
    'POST',
    '/api/admin/code-batches',
    { courseId: center.courseId, quantity: 1000, durationMonths: 3, validityFrom: 'ACTIVATION', label: 'k6 1000 mã', requestId: uuid() },
    '/api/admin/code-batches',
    tags,
    ['moov_at'],
  );
  issueBatchMs.add(Date.now() - started);
  check(res, { 'tạo lô 1.000 mã': (r) => r.status === 200 || r.status === 201 }, tags);
  if (res.status !== 200 && res.status !== 201) return;
  const batchId = res.json('id');
  res = issuerSession.call('GET', `/api/admin/code-batches/${batchId}/cards.pdf`, null, '/api/admin/code-batches/:batch/cards.pdf', tags, ['moov_at'], true);
  exportPdfMs.add(res.timings.duration);
  if (res.status === 503) exportBusy.add(1);
  check(res, { 'PDF thẻ của lô mới (200, 429 hoặc 503)': (r) => r.status === 200 || r.status === 429 || r.status === 503 }, tags);
}
