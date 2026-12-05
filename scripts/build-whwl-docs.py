#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 crawl-whwl.py 的 raw.jsonl 汇总成知识库 TXT（去新闻噪声、按主题归类、保留来源）。

用法：
    python scripts/build-whwl-docs.py --date 20261106
输出：
    docs/samples/whwl-campus/【武汉文理学院·公开资料】<主题>.txt
    docs/samples/whwl-campus/_manifest.csv
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import re
from datetime import datetime
from pathlib import Path

from crawl_whwl_topics import TOPICS
from whwl_desensitize import desensitize

ROOT = Path(__file__).resolve().parents[1]
NOISE = re.compile(r"(荣获|斩获|喜报|获奖|大赛|竞赛|风采|培训|讲座|论坛|典礼|运动会|晚会|迎新|"
                   r"调研|走访|合影|开班|读书|活动周|文化节|表彰|座谈|宣讲|参观|沙龙|展览|"
                   r"好书推荐|试用通知|直播课|资源动态|讲座回顾|开课啦|考研|你好新同学)")
VALUE = re.compile(r"(规定|办法|通知|须知|流程|指南|细则|章程|方案|标准|要求|说明|问答|公示|"
                   r"服务|办理|申请|缴费|收费|课程|考试|学籍|宿舍|奖助|贷款|安全|纪律)")
# 纯资讯类标题：无条件剔除，把名额让给办事规定
NEWS_HARD = re.compile(r"(试用通知|直播课|好书推荐|资源动态|讲座回顾|开课啦|考研|活动预告|"
                       r"喜报|就业喜讯|招聘会|双选会邀请|个税|个人所得税|养老保险|会计人员|"
                       r"财政贴息|预算编制|决算|报账员|发票|税务总局|财政部|项目申报|评审会|"
                       r"演练|工作会|动员会|专题培训)")
# 标题里出现这些词说明是“办事知识”而非新闻，排序时优先
PRIORITY = re.compile(r"(开放时间|借阅|报修|维修|收费|价格|缴费|办理|流程|指南|规则|规定|办法|"
                      r"须知|FAQ|问答|预约|入馆|住宿|食堂|水电|电费|水费|安全|处分|请假|"
                      r"奖助|贷款|学籍|考试|选课|毕业|学位|专升本|招生章程|联系电话|负责人|"
                      r"专业介绍|学院概况|学院简介|师资|课程建设|实验室|人才培养|办学特色)")

# 页脚/导航等模板文字，逐行剔除
BOILER_LINE = re.compile(
    r"^(地址[:：]|联系电话[:：]\s*0|联系电话\s*0|招生热线[:：]|CopyRight|鄂公网安备|鄂\s*ICP|"
    r"版权所有|技术支持|上页$|下页$|尾页$|首页$|共\s*\d+\s*[条页]$|第\s*\d+\s*页$|"
    r"上一篇|下一篇|打印本页|关闭窗口|友情链接|返回顶部|分享到|扫一扫|点击量|阅读量|"
    r"\d{2}-\d{2}\s*[·»]|\d{4}-\d{2}-\d{2}\s*»)[\s：:]?", re.I)


def strip_boilerplate(text: str) -> str:
    lines = []
    for raw in text.split("\n"):
        line = raw.strip()
        if not line or BOILER_LINE.match(line):
            continue
        lines.append(line)
    return "\n".join(lines)


def load_pages(date_dirs: list[Path]) -> list[dict]:
    pages: list[dict] = []
    for date_dir in date_dirs:
        for f in sorted(date_dir.glob("*/raw.jsonl")):
            for line in f.read_text(encoding="utf-8").splitlines():
                if line.strip():
                    row = json.loads(line)
                    row["text"] = strip_boilerplate(row.get("text", ""))
                    pages.append(row)
    return pages


def classify(text: str, title: str) -> tuple[str, int]:
    hay = title + "\n" + text[:3000]
    best, best_score = "综合校园信息", 0
    for topic, kws in TOPICS.items():
        score = sum(hay.count(kw) * (3 if kw in title else 1) for kw in kws)
        if score > best_score:
            best, best_score = topic, score
    return best, best_score


def keep(page: dict) -> bool:
    text = page["text"]
    if len(text) < 150 and not PRIORITY.search(page["title"]):
        return False   # 短页面只有在标题表明是办事信息时保留（如电费价格表 147 字）
    if NEWS_HARD.search(page["title"]):
        return False
    # 纯栏目名标题（栏目页/列表页），正文只是导航与条目标题
    if re.fullmatch(r"[\u4e00-\u9fa5]{0,6}(政策法规|通知公告|工作动态|新闻动态|服务指南|部门概况|"
                    r"机构设置|联系方式|联系我们|友情链接)", page["title"]):
        return False
    if NOISE.search(page["title"]) and not VALUE.search(page["title"]):
        return False
    return True


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--date", default=datetime.now().strftime("%Y%m%d"),
                    help="抓取日期，支持逗号分隔多次抓取，如 20261106,20261107")
    ap.add_argument("--max-per-topic", type=int, default=16)
    ap.add_argument("--max-chars-per-doc", type=int, default=20000)
    ap.add_argument("--out", default=str(ROOT / "docs" / "samples" / "whwl-campus"))
    args = ap.parse_args()

    dates = [d.strip() for d in args.date.split(",") if d.strip()]
    src_dirs = [ROOT / "data" / "crawl" / "whwl" / d for d in dates]
    missing = [str(d) for d in src_dirs if not d.exists()]
    if missing:
        raise SystemExit(f"crawl dir not found: {missing}")
    pages = load_pages(src_dirs)
    crawl_date = f"{dates[-1][:4]}-{dates[-1][4:6]}-{dates[-1][6:]}"

    seen_hash: set[str] = set()
    seen_url: set[str] = set()
    kept: list[dict] = []
    for p in pages:
        if p["url"] in seen_url or not keep(p):
            continue
        h = hashlib.sha1(p["text"][:1200].encode("utf-8")).hexdigest()
        if h in seen_hash:
            continue
        seen_url.add(p["url"])
        seen_hash.add(h)
        topic, score = classify(p["text"], p["title"])
        p["topic"], p["score"] = topic, score
        kept.append(p)

    by_topic: dict[str, list[dict]] = {}
    for p in kept:
        by_topic.setdefault(p["topic"], []).append(p)

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    manifest = []
    for topic, items in sorted(by_topic.items(), key=lambda kv: -len(kv[1])):
        # 排序：日期新→旧，再按主题相关度，最后按“办事知识优先级”（后排序为主）
        items.sort(key=lambda x: x.get("date", ""), reverse=True)
        items.sort(key=lambda x: x.get("score", 0), reverse=True)
        items.sort(key=lambda x: -len(PRIORITY.findall(x["title"])))
        # 段落级去重：同一段声明、同一份页脚在不同页面重复出现时只保留第一次
        seen_paras: set[str] = set()
        chosen: list[tuple[dict, list[str]]] = []
        total = 0
        for p in items:
            if len(chosen) >= args.max_per_topic or total >= args.max_chars_per_doc:
                break
            paras: list[str] = []
            for para in p["text"].split("\n"):
                para = para.strip()
                if not para:
                    continue
                key = re.sub(r"\s+", "", para)[:60]
                if key in seen_paras:
                    continue
                seen_paras.add(key)
                paras.append(para)
            if len("".join(paras)) < 80:
                continue
            chosen.append((p, paras))
            # 单篇最多计 3000 字预算，避免一份超长页面（如 3 万字专业介绍）挤掉其它来源
            total += min(sum(len(x) for x in paras), 3000)
        lines = [
            f"【武汉文理学院校园真实公开资料整理】核对日期：{crawl_date}。"
            f"内容摘自学校官网及二级网站公开发布页面（{topic}），仅作校园问答检索素材；"
            f"具体办事要求以学校最新通知和主管部门答复为准。",
        ]
        for idx, (p, paras) in enumerate(chosen, 1):
            date_txt = f"（{p['date']}）" if p.get("date") else ""
            lines.append(f"{idx}. {p['title']}{date_txt}")
            lines.append("\n".join(paras)[:3000])
            lines.append("")
        lines.append("来源：")
        for idx, (p, _) in enumerate(chosen, 1):
            lines.append(f"[{idx}] {p['title']} {p['url']}")
        name = f"【武汉文理学院·公开资料】{topic}.txt"
        path = out_dir / name
        body, stats = desensitize("\n".join(lines))
        path.write_text(body, encoding="utf-8")
        masked = {k: v for k, v in stats.items() if v}
        if masked:
            print(f"[mask] {name} {masked}")
        manifest.append({
            "file": name, "topic": topic, "pages": len(chosen),
            "chars": path.stat().st_size,
            "urls": " | ".join(p["url"] for p, _ in chosen),
        })
        print(f"[doc] {name} pages={len(chosen)} chars={path.stat().st_size}")

    with (out_dir / "_manifest.csv").open("w", encoding="utf-8-sig", newline="") as fh:
        w = csv.DictWriter(fh, fieldnames=["file", "topic", "pages", "chars", "urls"])
        w.writeheader()
        w.writerows(manifest)

    # 清理本次不再生成的主题文件，避免旧内容被再次导入
    written = {m["file"] for m in manifest}
    for stale in out_dir.glob("*.txt"):
        if stale.name not in written:
            stale.unlink()
            print(f"[stale] removed {stale.name}")

    print(f"\npages crawled={len(pages)} kept={len(kept)} docs={len(manifest)} -> {out_dir}")


if __name__ == "__main__":
    main()
