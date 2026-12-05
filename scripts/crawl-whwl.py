#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""抓取武汉文理学院（whwl.edu.cn）校园公开资料，生成可直接入库的 TXT 知识库文档。

用途：为毕设 RAG 校园问答系统补充“本校真实公开资料”样本。
特点：同域广度优先、限速、页面数上限、正文抽取、按主题归类、保留来源 URL。

用法：
    python scripts/crawl-whwl.py --max-pages 140 --delay 0.5
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import time
import urllib.parse
import urllib.request
from dataclasses import dataclass, field, asdict
from datetime import datetime
from pathlib import Path

from lxml import html as lxml_html

ROOT = Path(__file__).resolve().parents[1]
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/126.0 Safari/537.36 CampusQA-Research/1.0")
SEEDS = [
    "https://www.whwl.edu.cn/",
    "https://www.whwl.edu.cn/index/tzgg.htm",
    "https://www.whwl.edu.cn/xxgk/xxjj.htm",
    "https://www.whwl.edu.cn/xxgk/xydt.htm",
    "https://www.whwl.edu.cn/xxgk/zz.htm",
    "https://jwc.whwl.edu.cn/",
    "https://xgbxb.whwl.edu.cn/",
    "https://xxgk.whwl.edu.cn/",
    "https://zsjy.whwl.edu.cn/",
]
ALLOW_HOSTS = {"www.whwl.edu.cn", "jwc.whwl.edu.cn", "xgbxb.whwl.edu.cn",
               "xxgk.whwl.edu.cn", "zsjy.whwl.edu.cn",
               "lib.whwl.edu.cn", "zwc.whwl.edu.cn", "cwc.whwl.edu.cn",
               "sxy.whwl.edu.cn", "wyxb.whwl.edu.cn", "xxjsb.whwl.edu.cn",
               "jdjzxb.whwl.edu.cn", "yxswxb.whwl.edu.cn", "rwysb.whwl.edu.cn",
               "zfxb.whwl.edu.cn", "jyxb.whwl.edu.cn", "mkszyxy.whwl.edu.cn"}
SKIP_PAT = re.compile(r"(\.(jpg|jpeg|png|gif|pdf|doc|docx|xls|xlsx|zip|rar|mp4|avi|css|js)$"
                      r"|javascript:|mailto:|^#)", re.I)

from crawl_whwl_topics import TOPICS  # noqa: E402  主题关键词表与 build-whwl-docs.py 共用

DATE_PATTERNS = [
    re.compile(r"(20\d{2})[-/年\.](\d{1,2})[-/月\.](\d{1,2})"),
]


@dataclass
class Page:
    url: str
    title: str
    date: str = ""
    text: str = ""
    topic: str = ""
    score: int = 0


def fetch(url: str, timeout: int = 25) -> tuple[str, str]:
    req = urllib.request.Request(url, headers={
        "User-Agent": UA,
        "Accept": "text/html,application/xhtml+xml",
        "Accept-Language": "zh-CN,zh;q=0.9",
    })
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        raw = resp.read()
        charset = resp.headers.get_content_charset()
    for enc in [charset, "utf-8", "gb18030"]:
        if not enc:
            continue
        try:
            return raw.decode(enc), enc
        except UnicodeDecodeError:
            continue
    return raw.decode("utf-8", "ignore"), "utf-8"


def clean(text: str) -> str:
    text = text.replace("\u200b", "").replace("\ufeff", "").replace("\u3000", " ")
    text = text.replace("&nbsp;", " ")
    text = re.sub(r"[ \t\r\f\v]+", " ", text)
    text = re.sub(r"\n\s*\n+", "\n", text)
    return text.strip()


def collect_blocks(body_nodes) -> list[str]:
    """按块级元素取正文：整段合并行内片段，避免把一句话拆成多行。"""
    BLOCK = {"p", "div", "li", "td", "h1", "h2", "h3", "h4", "pre", "blockquote"}
    blocks: list[str] = []
    for node in body_nodes[:2]:
        for el in node.iter():
            if el.tag not in BLOCK:
                continue
            # 跳过包含其它块级子元素的容器，防止整页重复
            if any(child.tag in BLOCK for child in el.iterdescendants()):
                continue
            piece = "".join(el.itertext())
            piece = re.sub(r"[\s\u3000]+", " ", piece).strip()
            piece = piece.replace("&nbsp;", " ")
            if piece:
                blocks.append(piece)
    # 去重且保持顺序
    out, seen = [], set()
    for b in blocks:
        if b not in seen:
            seen.add(b)
            out.append(b)
    return out


def extract(url: str, raw_html: str) -> Page | None:
    doc = lxml_html.fromstring(raw_html)
    for bad in doc.xpath("//script|//style|//noscript"):
        bad.drop_tree()
    title = ""
    for xp in ("//div[contains(@class,'v_news_content')]/preceding::h1[1]//text()",
               "//h1//text()", "//title//text()"):
        got = [t.strip() for t in doc.xpath(xp) if t.strip()]
        if got:
            title = got[0]
            break
    if not title:
        return None
    title = re.sub(r"\s+", " ", title)[:120]

    body_nodes = doc.xpath("//div[contains(@class,'v_news_content')]")
    if not body_nodes:
        body_nodes = doc.xpath("//div[@id='vsb_content']|//div[contains(@class,'content')]")
    if not body_nodes:
        body_nodes = doc.xpath("//body")
    blocks = collect_blocks(body_nodes)
    if len("".join(blocks)) < 120:      # 选中的容器是空壳（导航 div 等），退回整页
        blocks = collect_blocks(doc.xpath("//body"))
    text = clean("\n".join(blocks))
    if len(text) < 80:
        return None
    # 列表页/栏目页噪声过滤：正文段落过少、出现“共X条 / 上页下页”分页器、日期堆叠
    prose = sum(len(b) for b in blocks if len(b) >= 15)
    date_only = sum(1 for b in blocks if re.fullmatch(r"(20\d{2}[-/年.]?)?\d{1,2}[-/月.]\d{1,2}日?", b))
    signal = re.search(r"(报修|维修|负责人|联系电话|收费标准|价格|开放时间|借阅|预约|充值)", text)
    if prose < 200 and not (len(text) >= 60 and signal):
        return None
    if date_only >= 4 and date_only >= len(blocks) * 0.3 and prose < 600:
        return None
    if re.search(r"共\s*\d+\s*条", text) and prose < 800:
        return None
    date = ""
    for pat in DATE_PATTERNS:
        m = pat.search(raw_html[:20000]) or pat.search(text[:2000])
        if m:
            date = f"{m.group(1)}-{int(m.group(2)):02d}-{int(m.group(3)):02d}"
            break
    return Page(url=url, title=title, date=date, text=text)


def classify(page: Page) -> None:
    hay = page.title + "\n" + page.text[:3000]
    best, best_score = "综合校园信息", 0
    for topic, kws in TOPICS.items():
        score = sum(hay.count(kw) * (3 if kw in page.title else 1) for kw in kws)
        if score > best_score:
            best, best_score = topic, score
    page.topic, page.score = best, best_score


def crawl(max_pages: int, delay: float, max_depth: int = 2) -> list[Page]:
    seen: set[str] = set()
    queue: list[tuple[str, int]] = [(u, 0) for u in SEEDS]
    pages: list[Page] = []
    while queue and len(pages) < max_pages:
        url, depth = queue.pop(0)
        if url in seen:
            continue
        seen.add(url)
        try:
            raw, _ = fetch(url)
        except Exception as exc:  # noqa: BLE001
            print(f"[skip] {url} :: {exc}")
            continue
        page = extract(url, raw)
        if page:
            classify(page)
            pages.append(page)
            print(f"[{len(pages):3d}] {page.topic:8s} {page.title[:44]}  {url}")
        if depth >= max_depth:
            time.sleep(delay)
            continue
        doc = lxml_html.fromstring(raw)
        for href in doc.xpath("//a/@href"):
            if SKIP_PAT.search(href):
                continue
            nxt = urllib.parse.urljoin(url, href)
            parts = urllib.parse.urlparse(nxt)
            if parts.scheme not in ("http", "https") or parts.netloc not in ALLOW_HOSTS:
                continue
            nxt = urllib.parse.urlunparse(parts._replace(fragment=""))
            if nxt in seen:
                continue
            # 控制噪声：栏目列表页与详情页都收，但避免过深
            if depth == 0 or re.search(r"(info/\d+/\d+|\.htm|/$)", parts.path):
                queue.append((nxt, depth + 1))
        time.sleep(delay)
    return pages


def to_docs(pages: list[Page], out_dir: Path, crawl_date: str) -> list[Path]:
    out_dir.mkdir(parents=True, exist_ok=True)
    by_topic: dict[str, list[Page]] = {}
    for p in pages:
        by_topic.setdefault(p.topic, []).append(p)
    written = []
    for topic, items in by_topic.items():
        items.sort(key=lambda x: x.date, reverse=True)
        lines = [
            f"【武汉文理学院校园真实公开资料整理】核对日期：{crawl_date}。来源为学校官网及二级网站公开发布内容，"
            f"仅作校园问答检索素材；具体以学校最新通知与主管部门答复为准。",
        ]
        sources = []
        for idx, p in enumerate(items, 1):
            head = f"{idx}. {p.title}" + (f"（{p.date}）" if p.date else "")
            lines.append(head)
            lines.append(p.text[:4000])
            lines.append("")
            sources.append(f"[{idx}] {p.title} {p.url}")
        lines.append("来源：")
        lines.extend(sources)
        path = out_dir / f"【武汉文理学院·公开资料】{topic}.txt"
        path.write_text("\n".join(lines), encoding="utf-8")
        written.append(path)
        print(f"[doc] {path.name}  pages={len(items)}  chars={path.stat().st_size}")
    return written


def main() -> None:
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:  # noqa: BLE001
        pass
    ap = argparse.ArgumentParser()
    ap.add_argument("--max-pages", type=int, default=140)
    ap.add_argument("--delay", type=float, default=0.5)
    ap.add_argument("--out", default=str(ROOT / "data" / "crawl" / "whwl"))
    ap.add_argument("--stage", default="stage1", help="输出子目录标记，便于分阶段合并")
    ap.add_argument("--seeds", default="", help="逗号分隔的初始栏目页，覆盖内置 SEEDS")
    ap.add_argument("--depth", type=int, default=2)
    args = ap.parse_args()

    if args.seeds:
        global SEEDS
        SEEDS = [s.strip() for s in args.seeds.split(",") if s.strip()]

    crawl_date = datetime.now().strftime("%Y-%m-%d")
    out_root = Path(args.out) / crawl_date.replace("-", "") / args.stage
    out_root.mkdir(parents=True, exist_ok=True)

    pages = crawl(args.max_pages, args.delay, args.depth)
    with (out_root / "raw.jsonl").open("w", encoding="utf-8") as fh:
        for p in pages:
            fh.write(json.dumps(asdict(p), ensure_ascii=False) + "\n")
    docs = to_docs(pages, out_root / "docs", crawl_date)
    print(f"\nTOTAL pages={len(pages)} docs={len(docs)} -> {out_root}")


if __name__ == "__main__":
    main()
