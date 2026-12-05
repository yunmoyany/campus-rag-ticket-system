#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把学校站点上的 PDF 内容抽成与 crawler 一致的结构，供 build-whwl-docs.py 合并。

背景：图书馆《图书馆介绍》PPT 导出为 PDF，里面有开放时间、馆藏分布等正文，
HTML 页面里没有；直接把 PDF 文本抽出来当一页处理最省事。

用法：
    python scripts/extract-pdf.py --url URL --title "图书馆介绍" --date 2026-11-07 \
        --stage pdf --out data/crawl/whwl/20261107/pdf/raw.jsonl
"""
from __future__ import annotations

import argparse
import json
import re
import tempfile
import urllib.request
from pathlib import Path


def fetch(url: str) -> bytes:
    req = urllib.request.Request(url, headers={
        "User-Agent": "Mozilla/5.0 (compatible; CampusQA-Research/1.0)",
    })
    with urllib.request.urlopen(req, timeout=60) as resp:
        return resp.read()


def pdf_text(data: bytes) -> str:
    import pymupdf  # 依赖已随运行环境提供

    with tempfile.NamedTemporaryFile(suffix=".pdf", delete=False) as fh:
        fh.write(data)
        path = fh.name
    doc = pymupdf.open(path)
    chunks: list[str] = []
    for page in doc:
        text = page.get_text().strip()
        if text:
            chunks.append(text)
    doc.close()
    Path(path).unlink(missing_ok=True)
    return "\n".join(chunks)


def clean(text: str) -> str:
    text = text.replace("\u200b", "").replace("\ufeff", "")
    text = re.sub(r"[ \t]+", " ", text)
    lines = [ln.strip() for ln in text.split("\n")]
    keep = []
    for ln in lines:
        if not ln:
            continue
        # 目录页/页码这类噪声
        if re.fullmatch(r"\d{1,3}", ln):
            continue
        keep.append(ln)
    out, seen = [], set()
    for ln in keep:
        if ln in seen:
            continue
        seen.add(ln)
        out.append(ln)
    return "\n".join(out)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", required=True)
    ap.add_argument("--title", required=True)
    ap.add_argument("--date", default="")
    ap.add_argument("--out", required=True)
    args = ap.parse_args()

    raw = fetch(args.url)
    text = clean(pdf_text(raw))
    record = {"url": args.url, "title": args.title, "date": args.date,
              "text": text, "topic": "", "score": 0}
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    with out.open("a", encoding="utf-8") as fh:
        fh.write(json.dumps(record, ensure_ascii=False) + "\n")
    print(f"PDF pages text={len(text)} chars -> {out}")


if __name__ == "__main__":
    main()
