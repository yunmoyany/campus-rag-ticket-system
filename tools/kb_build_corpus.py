#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""按留存策略生成可入库的语料（Markdown，按 部门 × 分类 重组）。

留存策略：
  - 常青类（规章制度 / 办事指南 / 机构概况 / 收费标准）：全量保留
  - 混合类（考试学籍 / 招生就业）：标题含"通知|公告|安排|名单|结果"等视为时效，按两年过滤
  - 时效类（通知公告 / 新闻动态）：仅保留近两年
  - 「其他」类（宣传稿 / 人物通讯 / 党建学习）：不入库
输出：data/入库语料/<部门>/<分类>.md  +  入库清单.csv
"""
from __future__ import annotations

import csv
import glob
import hashlib
import json
import os
import re
from collections import defaultdict
from datetime import date

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KB = os.path.join(ROOT, "武汉文理学院知识库")
OUT = os.path.join(ROOT, "data", "入库语料")
CUTOFF = date(2024, 11, 20)          # 近两年（当前 2026-11-20）

EVERGREEN = {"规章制度", "办事指南", "机构概况", "收费标准"}
MIXED = {"考试学籍", "招生就业"}
TIMELY = {"通知公告", "新闻动态"}
DROP = {"其他"}
TIMELY_TRIGGER = re.compile(r"通知|公告|公示|安排|名单|结果|日程|报名|时间表|一览表|拟录取|成绩")

# 页脚/导航等模板文字
BOILER = re.compile(
    r"^(地址[:：]|联系电话[:：]|招生热线[:：]|CopyRight|鄂公网安备|鄂\s*ICP|版权所有|技术支持|"
    r"上页$|下页$|尾页$|首页$|共\s*\d+\s*[条页]$|第\s*\d+\s*页$|上一篇|下一篇|打印本页|"
    r"关闭窗口|友情链接|返回顶部|分享到|扫一扫|点击量|阅读量|字体[:：]|【打印】|【关闭】)"
)


def clean(text: str) -> str:
    lines = []
    for raw in text.splitlines():
        s = raw.strip().replace("\u3000", " ")
        s = re.sub(r"[ \t]+", " ", s)
        if not s or BOILER.match(s):
            continue
        lines.append(s)
    out = "\n".join(lines)
    return re.sub(r"\n{3,}", "\n\n", out).strip()


def category_of(title: str, raw_cat: str) -> str:
    """复用清单脚本的分类结果（这里重新按同一规则判定，保持口径一致）。"""
    rules = [
        ("办事指南", r"流程|指南|办理|服务|须知|申请|预约|报修|开放时间|联系方式|入馆|借阅|报账|报销|一卡通"),
        ("规章制度", r"规定|办法|细则|章程|制度|条例|准则|规范|标准|实施方案|管理办法"),
        ("收费标准", r"收费|缴费|学费|住宿费|奖助|助学|贷款|资助|勤工|减免|退费"),
        ("考试学籍", r"考试|学籍|成绩|专升本|选课|排课|毕业|学位|学分|重修|补考|论文|实习"),
        ("招生就业", r"招生|录取|就业|招聘|双选会|生源|专业介绍|培养方案"),
        ("通知公告", r"通知|公告|公示|通报|告示|征集|申报"),
        ("机构概况", r"概况|简介|领导|部门职责|职责|联系我们|联系方式|组织机构|历史沿革|校训|校徽"),
        ("新闻动态", r"新闻|动态|活动|讲座|论坛|典礼|喜报|荣获|大赛|竞赛|风采|座谈|调研|走访|培训|会议|仪式|晚会|运动会|表彰|展览|沙龙|宣讲"),
    ]
    text = f"{title} {raw_cat}"
    for name, pat in rules:
        if re.search(pat, text):
            return name
    return "其他"


def keep(row: dict) -> tuple[bool, str]:
    cat = row["cat"]
    if cat in DROP:
        return False, "宣传稿类剔除"
    if cat in EVERGREEN:
        return True, "常青全留"
    if cat in MIXED and not TIMELY_TRIGGER.search(row["title"]):
        return True, "混合类常青条目"
    d = row["date"]
    if not d:
        return True, "无日期保守保留"
    try:
        dt = date.fromisoformat(d)
    except ValueError:
        return True, "日期异常保守保留"
    if dt >= CUTOFF:
        return True, "近两年"
    return False, "超期剔除"


def main() -> None:
    # 收集
    rows = []
    seen_hash = set()
    seen_url = set()
    for f in sorted(glob.glob(os.path.join(KB, "JSONL原始数据", "*.jsonl"))):
        site = os.path.basename(f).replace(".jsonl", "")
        with open(f, encoding="utf-8") as fh:
            for line in fh:
                line = line.strip()
                if not line:
                    continue
                try:
                    r = json.loads(line)
                except json.JSONDecodeError:
                    continue
                title = (r.get("title") or "").strip()
                content = clean(r.get("content") or "")
                if len(content) < 30:          # 空壳正文，跳过
                    continue
                url = r.get("url") or ""
                h = hashlib.sha256((title + content).encode("utf-8")).hexdigest()
                if h in seen_hash or (url and url in seen_url):
                    continue
                seen_hash.add(h)
                seen_url.add(url if url else h)
                rows.append({
                    "site": site, "title": title, "content": content,
                    "date": (r.get("date") or "").strip(), "url": url,
                    "cat": category_of(title, r.get("category") or ""),
                })

    # 过滤
    kept = []
    reasons = defaultdict(int)
    for r in rows:
        ok, why = keep(r)
        reasons[why] += 1
        if ok:
            kept.append(r)

    # 按 部门 × 分类 分组
    groups: dict[tuple[str, str], list[dict]] = defaultdict(list)
    for r in kept:
        groups[(r["site"], r["cat"])].append(r)

    os.makedirs(OUT, exist_ok=True)
    manifest = []
    total_chars = 0
    for (site, cat), items in sorted(groups.items()):
        items.sort(key=lambda x: x["date"], reverse=True)
        lines = [f"# {site} · {cat}", ""]
        for it in items:
            lines.append(f"## {it['title']}")
            meta = []
            if it["date"]:
                meta.append(f"发布：{it['date']}")
            if it["url"]:
                meta.append(f"来源：{it['url']}")
            if meta:
                lines.append(" / ".join(meta))
            lines.append("")
            lines.append(it["content"])
            lines.append("")
        body = "\n".join(lines)
        d = os.path.join(OUT, site)
        os.makedirs(d, exist_ok=True)
        fp = os.path.join(d, f"{cat}.md")
        with open(fp, "w", encoding="utf-8") as fh:
            fh.write(body)
        manifest.append([f"{site}/{cat}.md", site, cat, len(items), len(body), max(1, len(body) // 700)])
        total_chars += len(body)

    with open(os.path.join(OUT, "入库清单.csv"), "w", encoding="utf-8-sig", newline="") as fh:
        w = csv.writer(fh)
        w.writerow(["文件", "部门", "分类", "条目数", "字数", "预估块数(800/100)"])
        w.writerows(sorted(manifest, key=lambda x: -x[4]))

    print(f"原始有效记录: {len(rows):,}")
    for why, n in sorted(reasons.items(), key=lambda x: -x[1]):
        print(f"  {why:14s} {n:>6,}")
    print(f"\n入库语料: {len(manifest)} 个 md 文件 / {len(kept):,} 条 / {total_chars:,} 字")
    print(f"预估分块(800/100): {total_chars // 700:,} 块")


if __name__ == "__main__":
    main()
