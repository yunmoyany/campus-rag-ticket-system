# -*- coding: utf-8 -*-
"""把「表格原样版」PDF 挂到已有语料上，供资料管理"查看"直接渲染 PDF 原件。

做四件事：
1. 遍历 data/pdf原样/<站点>/*.pdf，得到 PDF 清单；
2. 遍历 data/入库语料-逐篇/<站点>/*.md，用标题归一化 + 模糊匹配找同名 PDF；
3. 命中的 PDF 复制到 backend/data/pdf-origin/<站点>/<资料文件名去扩展名>.pdf，
   后端按「站点 + 资料文件名」直接落盘查找，无需改表结构；
4. 输出映射表 data/整理/6-PDF原件映射.csv 与缺口报告 docs/PDF原件挂接报告.md。

用法：
  python tools/attach_pdf_origin.py --dry-run   # 只出报告，不复制
  python tools/attach_pdf_origin.py
"""
from __future__ import annotations

import argparse
import collections
import csv
import difflib
import os
import re
import shutil

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PDF_SRC = os.path.join(ROOT, "data", "pdf原样")
CORPUS = os.path.join(ROOT, "data", "入库语料-逐篇")
DEST = os.path.join(ROOT, "backend", "data", "pdf-origin")
MAP_CSV = os.path.join(ROOT, "data", "整理", "6-PDF原件映射.csv")
REPORT = os.path.join(ROOT, "docs", "PDF原件挂接报告.md")
FUZZY_CUTOFF = 0.92


def norm(s: str) -> str:
    s = os.path.splitext(os.path.basename(s))[0]
    s = re.sub(r"[（(]\s*\d+\s*[)）]", "", s)
    s = re.sub(r"[-_—]\s*\d+$", "", s)
    s = re.sub(r"[\s\u3000\u200b]", "", s)
    s = re.sub(r"[·,，、。：:；;\"“”'’‘\-—_()（）\[\]【】|]", "", s)
    return s.lower()


def inventory() -> tuple[dict, list]:
    pdfs = collections.defaultdict(list)
    for site in sorted(os.listdir(PDF_SRC)):
        sdir = os.path.join(PDF_SRC, site)
        if not os.path.isdir(sdir):
            continue
        for dirpath, _, files in os.walk(sdir):
            for f in sorted(files):
                if f.lower().endswith(".pdf"):
                    pdfs[site].append(os.path.join(dirpath, f))
    return pdfs, sorted(pdfs)


def years(s: str) -> set[str]:
    """标题里的四位年份，用于阻止跨年份误匹配（如 2023 简章挂到 2025 简章）。"""
    return set(re.findall(r"(?:19|20)\d{2}", s))


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    pdfs, sites = inventory()
    matched, exact, fuzzy, unmatched = [], 0, 0, []
    used = set()

    for site in sorted(os.listdir(CORPUS)):
        cdir = os.path.join(CORPUS, site)
        if not os.path.isdir(cdir):
            continue
        pool = pdfs.get(site, [])
        keyed = {}
        for p in pool:
            keyed.setdefault(norm(p), []).append(p)
        keys = list(keyed)
        for f in sorted(os.listdir(cdir)):
            if not f.endswith(".md"):
                continue
            k = norm(f)
            hit, how = None, ""
            if k in keyed:
                hit, how = keyed[k][0], "exact"
            elif keys:
                close = difflib.get_close_matches(k, keys, n=1, cutoff=FUZZY_CUTOFF)
                if close and years(k) == years(close[0]):
                    hit, how = keyed[close[0]][0], "fuzzy"
            if hit:
                matched.append({"site": site, "doc": f, "pdf": hit, "how": how})
                used.add(hit)
                exact += how == "exact"
                fuzzy += how == "fuzzy"
            else:
                unmatched.append({"site": site, "doc": f})

    if not args.dry_run:
        os.makedirs(DEST, exist_ok=True)
        for m in matched:
            out_dir = os.path.join(DEST, m["site"])
            os.makedirs(out_dir, exist_ok=True)
            out = os.path.join(out_dir, os.path.splitext(m["doc"])[0] + ".pdf")
            shutil.copy2(m["pdf"], out)
            m["dest"] = os.path.relpath(out, ROOT).replace("\\", "/")

    os.makedirs(os.path.dirname(MAP_CSV), exist_ok=True)
    with open(MAP_CSV, "w", encoding="utf-8-sig", newline="") as fh:
        w = csv.DictWriter(fh, fieldnames=["站点", "资料文件名", "PDF原文件", "匹配方式", "落地文件"])
        w.writeheader()
        for m in matched:
            w.writerow({"站点": m["site"], "资料文件名": m["doc"], "PDF原文件":
                        os.path.relpath(m["pdf"], ROOT).replace("\\", "/"),
                        "匹配方式": m["how"], "落地文件": m.get("dest", "(dry-run)")})

    only_pdf = [p for site, lst in pdfs.items() for p in lst if p not in used]

    only_csv = os.path.join(ROOT, "docs", "PDF包内未入库清单.csv")
    with open(only_csv, "w", encoding="utf-8-sig", newline="") as fh:
        w = csv.writer(fh)
        w.writerow(["站点", "PDF文件", "相对路径"])
        for p in sorted(only_pdf):
            rel = os.path.relpath(p, PDF_SRC).replace("\\", "/")
            w.writerow([rel.split("/")[0], os.path.basename(p), "data/pdf原样/" + rel])

    os.makedirs(os.path.dirname(REPORT), exist_ok=True)
    lines = [
        "# PDF 原件挂接报告",
        "",
        f"- 语料篇数：{len(matched) + len(unmatched)}（逐篇目录）",
        f"- 命中 PDF：{len(matched)} 篇（精确 {exact} / 模糊 {fuzzy}）",
        f"- 未命中 PDF（保持文本查看）：{len(unmatched)} 篇",
        f"- PDF 包内未进入语料：{len(only_pdf)} 篇",
        f"- PDF 包总篇数：{sum(len(v) for v in pdfs.values())}",
        "",
        "## 按站点",
        "",
        "| 站点 | 命中 | 未命中 | 仅PDF |",
        "| --- | --- | --- | --- |",
    ]
    hit_by = collections.Counter(m["site"] for m in matched)
    miss_by = collections.Counter(m["site"] for m in unmatched)
    only_by = collections.Counter(os.path.relpath(p, PDF_SRC).split(os.sep)[0] for p in only_pdf)
    for site in sorted(set(hit_by) | set(miss_by) | set(only_by)):
        lines.append(f"| {site} | {hit_by[site]} | {miss_by[site]} | {only_by[site]} |")
    with open(REPORT, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")

    print(f"命中 {len(matched)}（exact {exact} / fuzzy {fuzzy}），未命中 {len(unmatched)}，"
          f"仅PDF {len(only_pdf)}，{'dry-run' if args.dry_run else '已复制到 backend/data/pdf-origin'}")
    print("报告:", os.path.relpath(REPORT, ROOT))


if __name__ == "__main__":
    main()
