#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""入库决策 v4：以学校网站自身的栏目分类为主判据。

职能部门的 category 字段就是官网栏目名（收费公示/学籍学历/学生流程…），
比从标题猜关键词可靠得多；学院站点的 category 是学院名，没有栏目信息，
改用结构特征（专业介绍/培养方案/概况）兜底。

去向：
  QA      进入问答检索库（向量化）
  ARCHIVE 写入数据库留档，不向量化（转工单时供人工查阅）
  DROP    超期且非常青，不入库
"""
from __future__ import annotations

import csv
import glob
import hashlib
import json
import os
import re
from collections import Counter, defaultdict
from datetime import date

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KB = os.path.join(ROOT, "武汉文理学院知识库")
OUT = os.path.join(ROOT, "data")
CUTOFF = date(2024, 11, 20)

# 职能部门的栏目 -> 问答库（官网自己的栏目名）
QA_COLS = {
    "通知公告", "教务通知", "招生公告", "收费公示", "服务指南", "管理制度",
    "借阅规则", "读者服务", "服务", "本馆概况", "部门概况", "规章制度",
    "政策法规", "专业介绍", "招生章程", "历年分数", "学籍学历", "学生流程",
    "教师流程", "教学制度-学校文件", "教学制度-国家政策", "国家文件",
    "省级文件", "学校文件", "办事指南", "基本信息", "财务资产及收费信息",
    "学生管理服务信息", "招生考试信息", "教学质量信息", "学位学科信息",
    "人事师资信息", "对外交流与合作信息", "学校概况", "学校概况-现任领导",
    "心理健康", "资助武装",
}
# 明确归档的栏目（新闻/活动/推荐/抓取失败重试）
ARCHIVE_COLS = {
    "新闻资源动态", "好书推荐", "学生活动", "图书馆风采",
    "读者培训", "学工动态", "学子风采", "教学动态", "党建动态",
    "科研新闻", "成果展示", "最新公开", "师德师风", "教学改革",
    "人才招聘", "教师发展", "师资队伍", "其它信息", "信息公开年报",
    "学术期刊", "公示", "通知公告-公示", "成果奖励", "实践教学",
    "教学运行-考试工作", "教学运行-选课排课", "教学运行-专升本",
    "学科建设", "科研合作", "科研管理", "学院概况", "教学建设", "队伍建设",
}
# 名单/结果类标题：即使落在通知公告栏目，也不进问答库
LIST_TITLE = re.compile(r"(名单|评选结果|评审结果|结果公示|拟录取|拟聘|录用|获奖名单|"
                        r"通过人员|公示名单|公示表|统计表|汇总表|一览表|报名情况)")
# 高价值硬信息：不论落在哪个栏目都进问答库（常青）
HIGH_VALUE = re.compile(r"(收费标准|收费目录|学费|住宿费|收费项目|奖助学金|奖学金评定|"
                        r"助学贷款|困难认定|学籍管理|学位授予|毕业资格|考试安排|校历|"
                        r"作息时间|校园地图|办公电话|联系方式|开放时间|招生章程|"
                        r"培养方案|专业介绍|转专业|休学复学|退学|学分认定)")
FUNC_SITES = {"信息公开站", "财务处", "教务处", "图书馆", "人事处",
              "学工在线", "招生网", "科研处", "主站"}

# 学院站点：只有"介绍型"内容值得进问答库
COLLEGE_QA_TITLE = re.compile(r"(专业介绍|培养方案|简介|概况|学院介绍|专业设置|"
                              r"专业特色|师资队伍|实验实训|实训基地)")
COLLEGE_QA_COL = re.compile(r"(专业介绍|概况|简介)")

# 结构化字段（用于 unknown 栏目的兜底）
FIELDS = [
    re.compile(r"第[一二三四五六七八九十百零\d]{1,4}条"),
    re.compile(r"(申请条件|申报条件|办理条件|受理条件|所需材料|提交材料|申报材料)"),
    re.compile(r"(办理流程|办事流程|操作步骤|申办流程|步骤如下)"),
    re.compile(r"(收费标准|收费项目|学费|住宿费|收费依据)"),
    re.compile(r"(培养目标|主干课程|主要课程|核心课程|就业方向|学制|授予.*学位)"),
    re.compile(r"(申请时间|报名时间|截止时间|办理时间|开放时间|办公时间)"),
    re.compile(r"(联系电话|咨询电话|联系人|办公地点|@[\w.]+)"),
]

BOILER = re.compile(r"^(地址[:：]|联系电话[:：]|招生热线[:：]|CopyRight|鄂公网安备|鄂\s*ICP|"
                    r"版权所有|技术支持|上页$|下页$|尾页$|首页$|共\s*\d+\s*[条页]$|"
                    r"第\s*\d+\s*页$|上一篇|下一篇|打印本页|关闭窗口|友情链接|返回顶部|"
                    r"分享到|扫一扫|点击量|阅读量|字体[:：]|【打印】|【关闭】)")
SITE_SUFFIX = re.compile(r"\s*[-—|｜]\s*武汉文理学院.*$")

# 常青判定：制度/指南/概况/收费类栏目不受两年限制
EVERGREEN_COLS = {"管理制度", "规章制度", "政策法规", "服务指南", "办事指南",
                  "借阅规则", "读者服务", "服务", "本馆概况", "部门概况",
                  "专业介绍", "招生章程", "历年分数", "学籍学历", "学生流程",
                  "教师流程", "教学制度-学校文件", "教学制度-国家政策",
                  "国家文件", "省级文件", "学校文件", "收费标准", "收费公示",
                  "基本信息", "学位学科信息", "人事师资信息", "学校概况",
                  "学校概况-现任领导", "学生管理服务信息", "财务资产及收费信息"}


def clean(text: str) -> str:
    out = []
    for raw in text.splitlines():
        s = raw.strip().replace("\u3000", " ")
        s = re.sub(r"[ \t]+", " ", s)
        if not s or BOILER.match(s):
            continue
        out.append(s)
    return re.sub(r"\n{3,}", "\n\n", "\n".join(out)).strip()


def judge(title: str, col: str, site: str, text: str) -> tuple[str, str, bool]:
    t = SITE_SUFFIX.sub("", title).strip()

    if site in FUNC_SITES:
        if LIST_TITLE.search(t):
            return "ARCHIVE", "名单/结果类", False
        if HIGH_VALUE.search(t):
            return "QA", "高价值硬信息", True
        if col in QA_COLS:
            return "QA", f"栏目[{col}]", col in EVERGREEN_COLS
        if col in ARCHIVE_COLS:
            return "ARCHIVE", f"栏目[{col}]为动态/推荐类", False
        # 未知栏目（含「缺口重试」）：看结构
        n = sum(1 for p in FIELDS if p.search(text))
        if n >= 2:
            return "QA", f"栏目[{col}]结构字段{n}类", True
        return "ARCHIVE", f"栏目[{col}]结构字段{n}类", False

    # 学院站点：只保留介绍型
    if COLLEGE_QA_COL.search(col) or COLLEGE_QA_TITLE.search(t):
        return "QA", "学院介绍型内容", True
    return "ARCHIVE", "学院动态/宣传类", False


def main() -> None:
    os.makedirs(os.path.join(OUT, "整理"), exist_ok=True)
    recs, seen = [], set()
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
                text = clean(r.get("content") or "")
                if len(text) < 40:
                    continue
                title = (r.get("title") or "").strip()
                h = hashlib.sha256((title + text).encode()).hexdigest()
                if h in seen:
                    continue
                seen.add(h)
                recs.append({"site": site, "title": title, "text": text,
                             "col": (r.get("category") or "").strip(),
                             "date": (r.get("date") or "").strip(),
                             "url": r.get("url") or ""})

    rows = []
    for r in recs:
        dest, why, evergreen = judge(r["title"], r["col"], r["site"], r["text"])
        if evergreen:
            keep, rwhy = True, "常青保留"
        elif not r["date"]:
            keep, rwhy = True, "无日期保守保留"
        else:
            try:
                keep = date.fromisoformat(r["date"]) >= CUTOFF
                rwhy = "近两年" if keep else "超期剔除"
            except ValueError:
                keep, rwhy = True, "日期异常保守保留"
        if not keep:
            dest = "DROP"
        rows.append([r["site"], SITE_SUFFIX.sub("", r["title"]).strip(), len(r["text"]),
                     r["date"], dest, why, "是" if keep else "否", rwhy,
                     r["url"], r["text"], r["col"]])

    with open(os.path.join(OUT, "整理", "5-入库决策.csv"), "w", encoding="utf-8-sig", newline="") as fh:
        w = csv.writer(fh)
        w.writerow(["站点", "标题", "字数", "日期", "去向", "判定依据", "留存", "留存依据", "URL", "原栏目"])
        for r in rows:
            w.writerow(r[:8] + [r[8], r[10]])

    qa_dir, ar_dir = os.path.join(OUT, "入库语料"), os.path.join(OUT, "归档语料")
    for d in (qa_dir, ar_dir):
        if os.path.isdir(d):
            for root, _, files in os.walk(d, topdown=False):
                for f in files:
                    os.remove(os.path.join(root, f))
                os.rmdir(root)

    qa, ar = defaultdict(list), defaultdict(list)
    for r in rows:
        item = {"title": r[1], "text": r[9], "date": r[3], "url": r[8]}
        if r[4] == "QA":
            qa[r[0]].append(item)
        elif r[4] == "ARCHIVE":
            ar[r[0]].append(item)

    def write(base: str, groups) -> int:
        n = 0
        for site, items in groups.items():
            items.sort(key=lambda x: x["date"], reverse=True)
            lines = [f"# {site}", ""]
            for it in items:
                lines.append(f"## {it['title']}")
                meta = []
                if it["date"]:
                    meta.append(f"发布：{it['date']}")
                if it["url"]:
                    meta.append(f"来源：{it['url']}")
                if meta:
                    lines.append(" / ".join(meta))
                lines += ["", it["text"], ""]
            os.makedirs(base, exist_ok=True)
            with open(os.path.join(base, site + ".md"), "w", encoding="utf-8") as fh:
                fh.write("\n".join(lines))
            n += 1
        return n

    n1, n2 = write(qa_dir, qa), write(ar_dir, ar)
    cnt, chars = Counter(), defaultdict(int)
    for r in rows:
        cnt[r[4]] += 1
        chars[r[4]] += r[2]

    print("=== 去向 ===")
    for k, label in (("QA", "进问答库"), ("ARCHIVE", "归档(进库不检索)"), ("DROP", "不入库(超期)")):
        print(f"  {label:<16}{cnt[k]:>5,} 篇 {chars[k]:>10,} 字")
    print(f"\n问答语料 {n1} 个 md；归档语料 {n2} 个 md")
    print(f"问答库 {chars['QA']:,} 字 -> 800/100 约 {chars['QA'] // 700:,} 块")
    print("\n=== 问答库按站点 ===")
    for site, items in sorted(qa.items(), key=lambda x: -sum(len(i['text']) for i in x[1])):
        c = sum(len(i["text"]) for i in items)
        print(f"  {site:<12}{len(items):>4} 篇 {c:>9,} 字")
    print("\n=== 归档按栏目 Top ===")
    for col, c in Counter(r[10] for r in rows if r[4] == "ARCHIVE").most_common(10):
        print(f"  {col or '(空)':<20}{c:>5,}")


if __name__ == "__main__":
    main()
