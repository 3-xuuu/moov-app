#!/usr/bin/env python3
"""Nghiệm thu nhập khoá AI (plan docs/MOOV_APP_NHAP_KHOA_AI_PLAN.md, lát I6): đếm một bản nháp T1 và so với khoá đang chạy.

  import-acceptance.py draft.json                      # đếm bản nháp
  import-acceptance.py draft.json --sql <courseId>     # in câu SQL đếm CÙNG các số trên khoá đã có (chạy trên DB, so bằng mắt hay --expect)
  import-acceptance.py draft.json --expect counts.json # so với số đếm lưu từ câu SQL (xuất json), in từng dòng lệch
  import-acceptance.py draft.json --dry-run https://<slug>.app.moovpark.com   # (MOOV_COOKIE='moov_at=...') gọi dryRun, in lỗi theo path

Chỉ dùng thư viện chuẩn. Cookie phiên giáo viên của trung tâm đọc từ biến môi trường MOOV_COOKIE (không đặt trên dòng lệnh: argv hiện ở `ps` và lịch sử shell).
"""
import argparse
import collections
import json
import os
import sys
import urllib.error
import urllib.request


def counts(draft):
    c = collections.Counter()
    for m in draft.get("modules", []):
        c["modules"] += 1
        for l in m.get("lessons", []):
            exam = l.get("kind") == "EXAM"
            c["exams" if exam else "lessons"] += 1
            if exam and l.get("examRole"):
                c["exam_role_" + l["examRole"]] += 1
            if l.get("capstone"):
                c["capstone"] += 1
            if l.get("teacherNote"):
                c["teacher_notes"] += 1
            spec = l.get("exam") or {}
            if spec.get("sections"):
                c["exam_with_sections"] += 1
            if spec.get("rules"):
                c["exam_with_rules"] += 1
            if spec.get("drawRules") or spec.get("drawAll"):
                c["exam_with_draw"] += 1
            for a in l.get("activities", []):
                c["activities"] += 1
                c["type_" + a.get("type", "?")] += 1
                if a.get("tag"):
                    c["tagged"] += 1
                if a.get("meta"):
                    c["with_meta"] += 1
    for md in draft.get("media", []):
        c["media"] += 1
        c["media_" + md.get("kind", "?")] += 1
    return dict(sorted(c.items()))


SQL = """-- Cùng các số đếm trên khoá đã có (thay :course bằng id khoá). Chạy trên DB rồi lưu kết quả thành json {"khoá": số}.
SELECT 'modules' AS k, count(*) FROM course_modules WHERE course_id = :course
UNION ALL SELECT 'lessons', count(*) FROM lessons WHERE course_id = :course AND kind = 'STANDARD'
UNION ALL SELECT 'exams', count(*) FROM lessons WHERE course_id = :course AND kind = 'EXAM'
UNION ALL SELECT 'exam_role_' || exam_role, count(*) FROM lessons WHERE course_id = :course AND exam_role IS NOT NULL GROUP BY exam_role
UNION ALL SELECT 'capstone', count(*) FROM lessons WHERE course_id = :course AND capstone
UNION ALL SELECT 'exam_with_sections', count(*) FROM lessons WHERE course_id = :course AND section_minutes IS NOT NULL
UNION ALL SELECT 'exam_with_rules', count(*) FROM lessons WHERE course_id = :course AND exam_rules IS NOT NULL
UNION ALL SELECT 'exam_with_draw', count(*) FROM lessons WHERE course_id = :course AND exam_draw IS NOT NULL
UNION ALL SELECT 'activities', count(*) FROM activities WHERE course_id = :course
UNION ALL SELECT 'type_' || type, count(*) FROM activities WHERE course_id = :course GROUP BY type
UNION ALL SELECT 'media', count(DISTINCT am.media_id) FROM activity_media am JOIN activities a ON a.id = am.activity_id WHERE a.course_id = :course;
-- teacher_notes, tagged, with_meta chỉ có sau khi nhập (khoá cũ chưa có cột); media ở khoá cũ có thể thấp hơn vì ảnh cũ nằm trong nội dung bài.
"""


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("draft")
    ap.add_argument("--sql", metavar="COURSE_ID")
    ap.add_argument("--expect", metavar="COUNTS_JSON")
    ap.add_argument("--dry-run", metavar="BASE_URL")
    args = ap.parse_args()

    with open(args.draft, encoding="utf-8") as f:
        draft = json.load(f)
    got = counts(draft)
    print(f"{draft.get('draftId')}  {draft.get('title')}")
    for k, v in got.items():
        print(f"  {k:28} {v}")

    if args.sql:
        print()
        print(SQL.replace(":course", "'" + args.sql + "'"))

    bad = 0
    if args.expect:
        with open(args.expect, encoding="utf-8") as f:
            want = json.load(f)
        print("\nSo với khoá đang chạy:")
        for k in sorted(set(got) | set(want)):
            if k in ("teacher_notes", "tagged", "with_meta") or k.startswith("media_"):
                continue
            if got.get(k, 0) != want.get(k, 0):
                bad += 1
                print(f"  LỆCH {k}: bản nháp {got.get(k, 0)}, khoá đang chạy {want.get(k, 0)}")
        print("  Khớp hoàn toàn." if not bad else f"  {bad} dòng lệch.")

    if args.dry_run:
        req = urllib.request.Request(args.dry_run.rstrip("/") + "/api/admin/course-imports?dryRun=true", data=json.dumps(draft).encode("utf-8"),
                                     headers={"Content-Type": "application/json", "Origin": args.dry_run.rstrip("/"), "Cookie": os.environ.get("MOOV_COOKIE", "")}, method="POST")
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                res = json.load(r)
            print("\ndryRun: OK, 0 lỗi")
            print("  số đếm server:", json.dumps(res.get("counts")))
            if res.get("mediaMissing"):
                print(f"  media chưa có ở thư viện: {len(res['mediaMissing'])}")
                bad += 1
        except urllib.error.HTTPError as e:
            raw = e.read().decode("utf-8", "replace")
            try:
                res = json.loads(raw)
            except ValueError:
                # Caddy (413, 502) hay một proxy trả chữ thuần: in mã và đầu thân, không đổ traceback.
                print(f"\ndryRun: HTTP {e.code}, thân không phải JSON: {raw[:200]!r}")
                sys.exit(1)
            errors = res.get("details", {}).get("errors", [])
            print(f"\ndryRun: {e.code} {res.get('code')}, {len(errors)} lỗi" + (" (còn nữa)" if res.get("details", {}).get("truncated") else ""))
            for err in errors:
                print(f"  {err['path']}  {err['code']}  {err['message']}")
            bad += 1
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
