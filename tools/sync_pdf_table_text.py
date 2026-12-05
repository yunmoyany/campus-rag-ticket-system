# -*- coding: utf-8 -*-
"""把「表格原样版」PDF 中的结构化表格抽取为 Markdown，回填到已入库文档的源文件与向量库。

解决的问题：
1. 原有语料从网页正文拍平而来，表格列与列之间只剩空格，RAG 检索片段割裂；
2. 2026-11-27 挂接的 backend/data/pdf-origin/ 仅解决了「人看」，未更新实际入库文本与切片；
3. 本脚本从已挂接的 PDF 原件抽取 Markdown 表格（保留原文档顶部元数据头），
   安全过滤纯图片 PDF 与非表格文档后更新源文件，并通过管理接口触发重建索引。

用法：
  python tools/sync_pdf_table_text.py --dry-run [--limit 10]
  python tools/sync_pdf_table_text.py --apply [--limit 10]
  python tools/sync_pdf_table_text.py --reindex [--api http://127.0.0.1:8080]
"""
from __future__ import annotations

import argparse
import csv
import datetime
import glob
import json
import os
import re
import shutil
import subprocess
import tempfile
import time

import fitz
import pymupdf4llm
import requests

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BACKEND_DIR = os.path.join(ROOT, "backend")
DB_BASE = os.path.join(BACKEND_DIR, "data", "campus-deepseek-test")
PDF_ORIGIN_DIR = os.path.join(BACKEND_DIR, "data", "pdf-origin")
CORPUS_DIR = os.path.join(ROOT, "data", "入库语料-逐篇")
MANIFEST_PATH = os.path.join(ROOT, "tmp", "pdf_sync_updated_ids.json")

API_DEFAULT = "http://127.0.0.1:8080"
SECRETS_PATH = os.path.join(BACKEND_DIR, "config", "local-secrets.properties")


def load_admin_password() -> str:
    env_pwd = os.environ.get("ADMIN_PASSWORD", "").strip()
    if env_pwd:
        return env_pwd
    if os.path.isfile(SECRETS_PATH):
        with open(SECRETS_PATH, encoding="utf-8", errors="ignore") as fh:
            for line in fh:
                s = line.strip()
                if s and not s.startswith("#") and "=" in s:
                    k, v = s.split("=", 1)
                    if k.strip() in ("app.auth.admin-password", "ADMIN_PASSWORD"):
                        return v.strip()
    return "Admin@123456"


ADMIN_CREDS = ("admin", load_admin_password())

FOOTER_RE = re.compile(
    r"武汉文理学院知识库\s*[·・]?\s*表格原样版\s*第\s*\d+\s*页\s*/\s*共\s*\d+\s*页"
)
TABLE_SEP_RE = re.compile(r"\|[\s:-]*---[\s:-]*\|")
META_LINE_RE = re.compile(r"^(?:#\s+|发布：|来源：|原栏目：|站点：)")


def find_h2_jar() -> str:
    m2 = os.path.join(os.path.expanduser("~"), ".m2", "repository", "com", "h2database", "h2")
    jars = [
        p for p in glob.glob(os.path.join(m2, "**", "h2-*.jar"), recursive=True)
        if not p.endswith(("sources.jar", "javadoc.jar"))
    ]
    if not jars:
        raise SystemExit("未在 ~/.m2/repository 找到 H2 jar，请先构建后端")
    return sorted(jars)[-1]


def query_documents_from_h2(h2_jar: str) -> list[dict]:
    with tempfile.TemporaryDirectory() as tmpdir:
        csv_path = os.path.join(tmpdir, "docs.csv").replace("\\", "/")
        sql = (
            f"CALL CSVWRITE('{csv_path}', "
            "'SELECT id, file_name, file_path, status, visibility, source_site "
            "FROM kb_document ORDER BY id')"
        )
        url = f"jdbc:h2:file:{DB_BASE};MODE=MySQL;DATABASE_TO_LOWER=TRUE;ACCESS_MODE_DATA=r"
        cmd = ["java", "-cp", h2_jar, "org.h2.tools.Shell", "-url", url, "-user", "sa", "-sql", sql]
        res = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
        if res.returncode != 0:
            raise RuntimeError(f"H2 查询失败:\n{res.stdout}\n{res.stderr}")
        with open(csv_path, encoding="utf-8") as fh:
            return list(csv.DictReader(fh))


def resolve_pdf_path(site: str | None, file_name: str | None) -> str | None:
    base = file_name or ""
    dot = base.rfind(".")
    if dot > 0:
        base = base[:dot]
    base = base.replace("/", "_").replace("\\", "_").strip()
    if not base:
        return None
    site_dir = (site or "").replace("/", "_").replace("\\", "_").strip()
    candidates = []
    if site_dir:
        candidates.append(os.path.join(PDF_ORIGIN_DIR, site_dir, base + ".pdf"))
    candidates.append(os.path.join(PDF_ORIGIN_DIR, base + ".pdf"))
    for p in candidates:
        if os.path.isfile(p):
            return p
    return None


def resolve_upload_path(file_path: str | None) -> str | None:
    if not file_path:
        return None
    if os.path.isabs(file_path) and os.path.isfile(file_path):
        return file_path
    for base in (BACKEND_DIR, ROOT):
        cand = os.path.normpath(os.path.join(base, file_path))
        if os.path.isfile(cand):
            return cand
    return None


def split_header_and_body(md_text: str) -> tuple[str, str]:
    lines = md_text.splitlines()
    header_lines: list[str] = []
    idx = 0
    while idx < len(lines):
        line = lines[idx].strip()
        if idx < 12 and (not line or META_LINE_RE.match(line)):
            header_lines.append(lines[idx])
            idx += 1
            continue
        break
    while header_lines and not header_lines[-1].strip():
        header_lines.pop()
    header = "\n".join(header_lines).strip()
    body = "\n".join(lines[idx:]).strip()
    return header, body


def extract_pdf_markdown(pdf_path: str) -> tuple[str, dict]:
    with fitz.open(pdf_path) as doc:
        total_pages = doc.page_count
        pages = list(range(total_pages))
        if total_pages > 1:
            p0_text = doc[0].get_text() or ""
            if "表格原样版" in p0_text and "原文" in p0_text:
                pages = list(range(1, total_pages))

    raw_md = pymupdf4llm.to_markdown(pdf_path, pages=pages, show_progress=False)
    cleaned = FOOTER_RE.sub("", raw_md)
    cleaned = re.sub(r"\n{3,}", "\n\n", cleaned).strip()
    has_table = bool(TABLE_SEP_RE.search(cleaned))
    stats = {
        "pages": len(pages),
        "chars": len(cleaned),
        "has_table": has_table,
    }
    return cleaned, stats


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true", help="只预览可更新文档与样例，不修改文件")
    ap.add_argument("--apply", action="store_true", help="备份并写入更新后的 Markdown 源文件")
    ap.add_argument("--reindex", action="store_true", help="调用后端接口重建已更新文档的向量索引")
    ap.add_argument("--limit", type=int, default=0, help="最多处理前 N 份（0 表示全部）")
    ap.add_argument("--api", default=API_DEFAULT, help="后端 API 地址")
    ap.add_argument("--username", default=ADMIN_CREDS[0], help="管理员账号（--reindex 时使用）")
    ap.add_argument("--password", default="", help="管理员密码（--reindex 时使用，默认读环境变量或配置）")
    args = ap.parse_args()

    if not (args.dry_run or args.apply or args.reindex):
        ap.error("请至少指定 --dry-run、--apply 或 --reindex 之一")

    if args.dry_run or args.apply:
        h2_jar = find_h2_jar()
        docs = query_documents_from_h2(h2_jar)
        matched = []
        for row in docs:
            pdf_path = resolve_pdf_path(row.get("SOURCE_SITE") or row.get("source_site"),
                                        row.get("FILE_NAME") or row.get("file_name"))
            if pdf_path:
                matched.append((row, pdf_path))

        print(f"数据库共 {len(docs)} 份文档，匹配到 PDF 原件 {len(matched)} 份", flush=True)
        if args.limit > 0:
            matched = matched[:args.limit]

        updated_items = []
        skipped_image = 0
        skipped_no_table = 0
        skipped_missing_src = 0
        samples = []

        backup_dir = None
        if args.apply:
            ts = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
            backup_dir = os.path.join(BACKEND_DIR, "data", f"backup-pdf-sync-{ts}")
            os.makedirs(backup_dir, exist_ok=True)
            mv_db = DB_BASE + ".mv.db"
            if os.path.isfile(mv_db):
                shutil.copy2(mv_db, os.path.join(backup_dir, os.path.basename(mv_db)))
            print(f"已备份数据库到 {os.path.relpath(backup_dir, ROOT)}", flush=True)

        for row, pdf_path in matched:
            doc_id = int(row.get("ID") or row.get("id"))
            file_name = row.get("FILE_NAME") or row.get("file_name") or ""
            file_path = row.get("FILE_PATH") or row.get("file_path") or ""
            status = (row.get("STATUS") or row.get("status") or "").upper()
            visibility = (row.get("VISIBILITY") or row.get("visibility") or "PUBLIC").upper()
            site = (row.get("SOURCE_SITE") or row.get("source_site") or "").strip()

            src_path = resolve_upload_path(file_path)
            if not src_path:
                skipped_missing_src += 1
                continue

            with open(src_path, encoding="utf-8", errors="replace") as fh:
                old_text = fh.read()
            header, old_body = split_header_and_body(old_text)

            extracted, stats = extract_pdf_markdown(pdf_path)
            if stats["chars"] < 50:
                skipped_image += 1
                continue
            if not stats["has_table"] and stats["chars"] < len(old_body) * 0.5:
                skipped_no_table += 1
                continue

            new_text = f"{header}\n\n{extracted}\n" if header else f"{extracted}\n"
            if len(samples) < 2 and stats["has_table"]:
                samples.append((doc_id, file_name, new_text[:900]))

            if args.apply:
                rel_backup = os.path.join(backup_dir, "uploads", f"{doc_id}_{os.path.basename(src_path)}")
                os.makedirs(os.path.dirname(rel_backup), exist_ok=True)
                shutil.copy2(src_path, rel_backup)
                with open(src_path, "w", encoding="utf-8") as fh:
                    fh.write(new_text)

                if site:
                    corpus_path = os.path.join(CORPUS_DIR, site, file_name)
                    if os.path.isfile(corpus_path):
                        with open(corpus_path, "w", encoding="utf-8") as fh:
                            fh.write(new_text)

            need_reindex = (status == "READY" and visibility != "CORE")
            updated_items.append({
                "id": doc_id,
                "fileName": file_name,
                "site": site,
                "status": status,
                "visibility": visibility,
                "hasTable": stats["has_table"],
                "chars": len(new_text),
                "needReindex": need_reindex,
            })

        print(
            f"结果汇总：可更新 {len(updated_items)} 份（其中需重建向量 {sum(1 for x in updated_items if x['needReindex'])} 份），"
            f"跳过纯图片 {skipped_image} 份，跳过无表格且过短 {skipped_no_table} 份，缺源文件 {skipped_missing_src} 份",
            flush=True,
        )
        for doc_id, fname, preview in samples:
            print(f"\n--- 样例 [{doc_id}] {fname} ---\n{preview}\n", flush=True)

        if args.apply:
            os.makedirs(os.path.dirname(MANIFEST_PATH), exist_ok=True)
            with open(MANIFEST_PATH, "w", encoding="utf-8") as fh:
                json.dump(updated_items, fh, ensure_ascii=False, indent=2)
            print(f"已写入更新清单：{os.path.relpath(MANIFEST_PATH, ROOT)}", flush=True)

    if args.reindex:
        if not os.path.isfile(MANIFEST_PATH):
            raise SystemExit(f"找不到更新清单 {MANIFEST_PATH}，请先执行 --apply")
        with open(MANIFEST_PATH, encoding="utf-8") as fh:
            items = json.load(fh)
        targets = [x for x in items if x.get("needReindex")]
        if args.limit > 0:
            targets = targets[:args.limit]
        print(f"准备重建向量：{len(targets)} 份文档", flush=True)
        if not targets:
            return

        sess = requests.Session()
        pwd = args.password or load_admin_password()
        r = sess.post(
            f"{args.api}/api/auth/login",
            json={"username": args.username, "password": pwd},
            headers={"X-Requested-With": "CampusQA"},
            timeout=20,
        )
        r.raise_for_status()
        if r.json().get("code") != 200:
            raise SystemExit(f"管理员登录失败：{r.text}")

        queued = 0
        for idx, item in enumerate(targets, 1):
            doc_id = item["id"]
            resp = sess.post(
                f"{args.api}/api/kb/documents/{doc_id}/reindex",
                headers={"X-Requested-With": "CampusQA"},
                timeout=30,
            )
            data = resp.json()
            if data.get("code") == 200:
                queued += 1
            else:
                print(f"[跳过] id={doc_id} {item['fileName']}: {data.get('msg')}", flush=True)
            if idx % 30 == 0:
                print(f"  已提交 {idx}/{len(targets)}", flush=True)
            time.sleep(0.25)

        print(f"已提交 {queued} 份重建，等待后台处理完成…", flush=True)
        target_ids = {x["id"] for x in targets}
        deadline = time.time() + 600
        while time.time() < deadline:
            docs_resp = sess.get(f"{args.api}/api/kb/documents", timeout=60).json()
            all_docs = docs_resp.get("data") or []
            tracked = [d for d in all_docs if d["id"] in target_ids]
            busy = [d for d in tracked if d["status"] in ("PENDING", "PARSING", "EMBEDDING")]
            if not busy:
                ready_cnt = sum(1 for d in tracked if d["status"] == "READY")
                failed = [d for d in tracked if d["status"] == "FAILED"]
                print(f"重建完成：READY={ready_cnt}，FAILED={len(failed)}", flush=True)
                for fd in failed[:10]:
                    print(f"  [失败] id={fd['id']} {fd['fileName']}: {fd.get('errorMsg')}", flush=True)
                break
            time.sleep(3)
        else:
            print("等待超时，仍有部分文档在后台处理中", flush=True)


if __name__ == "__main__":
    main()
