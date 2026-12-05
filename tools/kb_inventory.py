#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""知识库汇总与分类：把 21 个 JSONL + 135 个 docx 整理成可入库的结构化清单。

输出（data/整理/）：
  1-条目总表.csv    每篇文章一行：站点/分类/子类/标题/字数/日期/URL/是否办事类
  2-文档清单.csv    114 个入库单元（docx）：部门/主题/字数/预估块数/办事类占比
  3-分类统计.md     分类分布、各站点覆盖率、入库建议
"""
from __future__ import annotations


import csv
import glob
import json
import os
import re
import zipfile
from collections import defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KB = os.path.join(ROOT, "武汉文理学院知识库")
OUT = os.path.join(ROOT, "data", "整理")

# 分类规则：按优先级从上到下匹配，先命中者定类
RULES: list[tuple[str, str]] = [
    ("办事指南", r"流程|指南|办理|服务|须知|申请|预约|报修|开放时间|联系方式|入馆|借阅|报账|报销|一卡通"),
    ("规章制度", r"规定|办法|细则|章程|制度|条例|准则|规范|标准|实施方案|管理办法"),
    ("收费标准", r"收费|缴费|学费|住宿费|奖助|助学|贷款|资助|勤工|减免|退费"),
    ("考试学籍", r"考试|学籍|成绩|专升本|选课|排课|毕业|学位|学分|重修|补考|论文|实习"),
    ("招生就业", r"招生|录取|就业|招聘|双选会|生源|专业介绍|培养方案"),
    ("通知公告", r"通知|公告|公示|通报|告示|征集|申报"),
    ("机构概况", r"概况|简介|领导|部门职责|职责|联系我们|联系方式|组织机构|历史沿革|校训|校徽"),
    ("新闻动态", r"新闻|动态|活动|讲座|论坛|典礼|喜报|荣获|大赛|竞赛|风采|座谈|调研|走访|培训|会议|仪式|晚会|运动会|表彰|展览|沙龙|宣讲"),
]
NON_SUBSTANTIVE = {"新闻动态"}

CSV_HEAD = ["站点", "分类", "标题", "字数", "日期", "URL", "是否办事类"]


def classify(title: str, category: str) -> str:
    text = f"{title} {category}"
    for name, pat in RULES:
        if re.search(pat, text):
            return name
    return "其他"


def site_of(path: str) -> str:
    return os.path.basename(path).replace(".jsonl", "")


def docx_text(path: str) -> str:
    try:
        with zipfile.ZipFile(path) as z:
            xml = z.read("word/document.xml").decode("utf-8", "ignore")
    except Exception:
        return ""
    xml = xml.replace("</w:p>", "\n")
    return re.sub(r"<[^>]+>", "", xml).strip()


def main() -> None:
    os.makedirs(OUT, exist_ok=True)

    # ---------- 1. 文章级总表 ----------
    rows: list[list] = []
    per_site_total: dict[str, int] = defaultdict(int)
    per_site_keep: dict[str, int] = defaultdict(int)
    per_cat: dict[str, int] = defaultdict(int)
    per_cat_chars: dict[str, int] = defaultdict(int)

    for f in sorted(glob.glob(os.path.join(KB, "JSONL原始数据", "*.jsonl"))):
        site = site_of(f)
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
                content = r.get("content") or ""
                cat = classify(title, r.get("category") or "")
                keep = "否" if cat in NON_SUBSTANTIVE else "是"
                rows.append([site, cat, title, len(content), r.get("date") or "",
                             r.get("url") or "", keep])
                per_site_total[site] += 1
                per_cat[cat] += 1
                per_cat_chars[cat] += len(content)
                if keep == "是":
                    per_site_keep[site] += 1

    with open(os.path.join(OUT, "1-条目总表.csv"), "w", encoding="utf-8-sig", newline="") as fh:
        w = csv.writer(fh)
        w.writerow(CSV_HEAD)
        w.writerows(rows)

    # ---------- 2. 文档级清单（入库单元） ----------
    docs: list[list] = []
    for p in sorted(glob.glob(os.path.join(KB, "**", "*.docx"), recursive=True)):
        base = os.path.basename(p)
        if "全量汇总" in base:
            continue
        rel = os.path.relpath(p, KB).replace("\\", "/")
        dept = rel.split("/")[0] if "/" in rel else "（根目录）"
        topic = base.replace(".docx", "")
        chars = len(docx_text(p))
        # 400/80 重叠 -> 步长 320
        chunks = max(1, chars // 320)
        docs.append([rel, dept, topic, chars, chunks])

    docs.sort(key=lambda x: -x[3])
    with open(os.path.join(OUT, "2-文档清单.csv"), "w", encoding="utf-8-sig", newline="") as fh:
        w = csv.writer(fh)
        w.writerow(["相对路径", "部门", "主题", "字数", "预估块数(400/80)"])
        w.writerows(docs)

    # ---------- 3. 统计报告 ----------
    tot_chars = sum(per_cat_chars.values())
    keep_chars = sum(v for k, v in per_cat_chars.items() if k not in NON_SUBSTANTIVE)
    lines = [
        "# 武汉文理学院知识库 · 汇总与分类统计",
        "",
        f"- 文章总数：**{len(rows):,}** 篇，正文 **{tot_chars:,}** 字",
        f"- 入库单元（原子 docx）：**{len(docs)}** 个",
        f"- 已排除：21 个「全量汇总」docx + 22 个 PDF（与汇总内容重复）",
        "",
        "## 一、按内容分类",
        "",
        "| 分类 | 篇数 | 字数 | 占比 | 入库价值 |",
        "|---|---:|---:|---:|---|",
    ]
    value_note = {
        "办事指南": "高（直接回答怎么办）",
        "规章制度": "高（依据类）",
        "收费标准": "高（金额类常问）",
        "考试学籍": "高（学生高频）",
        "招生就业": "中高（外部咨询）",
        "通知公告": "中（时效性强，易过期）",
        "机构概况": "中（背景信息）",
        "新闻动态": "低（问答价值低）",
        "其他": "待人工判断",
    }
    for cat in sorted(per_cat, key=lambda c: -per_cat_chars[c]):
        pct = 100 * per_cat_chars[cat] / tot_chars if tot_chars else 0
        lines.append(f"| {cat} | {per_cat[cat]:,} | {per_cat_chars[cat]:,} | {pct:.1f}% | {value_note.get(cat, '-')} |")

    lines += [
        "",
        "## 二、各站点规模（文章数 / 非新闻类）",
        "",
        "| 站点 | 总数 | 非新闻 | 文档数 |",
        "|---|---:|---:|---:|",
    ]
    doc_count = defaultdict(int)
    for d in docs:
        doc_count[d[1]] += 1
    for site in sorted(per_site_total, key=lambda s: -per_site_total[s]):
        lines.append(f"| {site} | {per_site_total[site]} | {per_site_keep[site]} | {doc_count.get(site, 0)} |")

    lines += [
        "",
        "## 三、入库规模预估",
        "",
        "| 口径 | 字数 | 400/80 块数 | 800/100 块数 |",
        "|---|---:|---:|---:|",
        f"| 全量 | {tot_chars:,} | {tot_chars // 320:,} | {tot_chars // 700:,} |",
        f"| 仅非新闻类 | {keep_chars:,} | {keep_chars // 320:,} | {keep_chars // 700:,} |",
        "",
    ]

    with open(os.path.join(OUT, "3-分类统计.md"), "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines))

    print(f"OK  条目总表 {len(rows)} 行 -> 1-条目总表.csv")
    print(f"OK  文档清单 {len(docs)} 行 -> 2-文档清单.csv")
    print(f"OK  分类统计 -> 3-分类统计.md")
    print(f"    全量 {tot_chars:,} 字 / 非新闻 {keep_chars:,} 字 ({100*keep_chars/tot_chars:.0f}%)")
    for cat in sorted(per_cat, key=lambda c: -per_cat_chars[c]):
        print(f"    {cat:6s} {per_cat[cat]:>6,} 篇  {per_cat_chars[cat]:>10,} 字")


if __name__ == "__main__":
    main()
