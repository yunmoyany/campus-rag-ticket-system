# -*- coding: utf-8 -*-
"""审计「PDF 原件挂接」的完整性，找出仍然没有 PDF 的表格类资料。

判定"表格类"的启发式（用于发现漏挂，不追求 100% 精确）：
正文中同时满足以下条件的行占比 ≥ 12%，且这样的行不少于 4 行：
  - 行内以空格分隔出 ≥ 4 段；
  - 至少 2 段是纯数字/金额/百分比/日期。
这类行是网页表格被拍平成文本后的典型特征。

输出：
  docs/PDF原件缺口清单.csv   每篇资料是否挂到 PDF、启发式表格特征
  docs/PDF原件挂接报告.md     汇总（覆盖原报告）
"""
from __future__ import annotations

import csv
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CORPUS = os.path.join(ROOT, "data", "入库语料-逐篇")
MAP_CSV = os.path.join(ROOT, "data", "整理", "6-PDF原件映射.csv")
GAP_CSV = os.path.join(ROOT, "data", "整理", "7-PDF缺口清单.csv")
REPORT = os.path.join(ROOT, "docs", "PDF原件挂接报告.md")

NUM = re.compile(r"^[\d.,%¥￥元/年月日\-—~至:：()（）]*\d[\d.,%¥￥元/年月日\-—~至:：()（）]*$")


def table_like(text: str) -> tuple[int, float]:
    lines = [ln.strip() for ln in text.splitlines() if ln.strip()]
    if not lines:
        return 0, 0.0
    hits = 0
    for ln in lines:
        parts = ln.split()
        if len(parts) < 4:
            continue
        nums = sum(1 for p in parts if NUM.match(p) and any(ch.isdigit() for ch in p))
        if nums >= 2:
            hits += 1
    return hits, hits / len(lines)


def main() -> None:
    mapped = {}
    if os.path.isfile(MAP_CSV):
        with open(MAP_CSV, encoding="utf-8-sig") as fh:
            for r in csv.DictReader(fh):
                mapped[(r["站点"], r["资料文件名"])] = r["匹配方式"]

    rows = []
    for site in sorted(os.listdir(CORPUS)):
        d = os.path.join(CORPUS, site)
        if not os.path.isdir(d):
            continue
        for f in sorted(os.listdir(d)):
            if not f.endswith(".md"):
                continue
            body = open(os.path.join(d, f), encoding="utf-8", errors="replace").read()
            body = body.split("\n\n\n", 1)[-1]
            hits, ratio = table_like(body)
            rows.append({
                "站点": site, "资料文件名": f,
                "是否挂PDF": "是" if (site, f) in mapped else "否",
                "匹配方式": mapped.get((site, f), ""),
                "表格特征行数": hits,
                "表格特征占比": f"{ratio:.2%}",
                "疑似表格缺PDF": "是" if ((site, f) not in mapped and hits >= 4 and ratio >= 0.12) else "",
            })

    with open(GAP_CSV, "w", encoding="utf-8-sig", newline="") as fh:
        w = csv.DictWriter(fh, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(rows)

    total = len(rows)
    with_pdf = sum(1 for r in rows if r["是否挂PDF"] == "是")
    suspect = [r for r in rows if r["疑似表格缺PDF"] == "是"]

    by_site = {}
    for r in rows:
        s = by_site.setdefault(r["站点"], [0, 0, 0])
        s[0] += 1
        s[1] += r["是否挂PDF"] == "是"
        s[2] += r["疑似表格缺PDF"] == "是"

    lines = [
        "# PDF 原件挂接报告", "",
        "## 结论", "",
        f"- 逐篇语料共 **{total}** 篇；已挂 PDF 原件 **{with_pdf}** 篇，覆盖率 {with_pdf / total:.1%}。",
        f"- 未挂 PDF 的 **{total - with_pdf}** 篇中，启发式判定仍像「表格被拍平」的有 **{len(suspect)}** 篇，"
        f"需要人工确认（清单见 `data/整理/7-PDF缺口清单.csv`，筛选「疑似表格缺PDF=是」）。",
        "- 差额部分主要是政策法规原文、新闻稿、院系简介等本身不含表格的页面，"
        "这类资料继续用文本查看，不影响完整性。",
        "",
        "## 按站点覆盖",
        "",
        "| 站点 | 资料数 | 已挂PDF | 疑似表格缺PDF |",
        "| --- | --- | --- | --- |",
    ]
    for site, (t, w_, s_) in sorted(by_site.items()):
        lines.append(f"| {site} | {t} | {w_} | {s_} |")
    lines += [
        "",
        "## 说明",
        "",
        "- PDF 来自「武汉文理学院知识库-表格原样版」，按 `<站点>/<资料标题>.pdf` 落到 `backend/data/pdf-origin/`；",
        "  后端按「来源单位 + 文件名」解析，找不到原件时查看端自动回退文本，不会出现空窗。",
        "- 匹配规则：标题归一化后精确相等；曾用模糊匹配，因出现 2023 简章误挂 2025 简章而收紧，"
        "现已禁用跨年份模糊匹配。",
        "- PDF 包内 1105 篇表格文章中，有 900 篇尚未进入语料库（清单见 `docs/PDF包内未入库清单.csv`），"
        "本轮按 A 方案不自动入库。",
    ]
    with open(REPORT, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")

    print(f"资料 {total}，已挂PDF {with_pdf}，疑似表格缺PDF {len(suspect)}")
    print("清单:", os.path.relpath(GAP_CSV, ROOT))
    print("报告:", os.path.relpath(REPORT, ROOT))


if __name__ == "__main__":
    main()
