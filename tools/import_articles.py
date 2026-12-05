# -*- coding: utf-8 -*-
"""把「原始 JSONL 逐篇语料」导成单篇资料，解决"部门合并 md 不方便查看/无法逐篇分级"。

做三件事：
1. 按 data/整理/5-入库决策.csv 里 去向=QA 的 784 篇，从 武汉文理学院知识库/JSONL原始数据/<站点>.jsonl 取原文；
2. 每篇写成一个 md（标题 + 发布日期/来源 + 原栏目 + 正文），落到 data/入库语料-逐篇/<站点>/；
3. 逐篇调 /api/kb/upload 入库，默认 PUBLIC；学工在线的"公示"类含实名名单，默认按 CORE 导入。

可重复执行：已存在同名资料的站点会跳过（以 fileName 判断），中断后重跑不会重复入库。

用法：
  python tools/import_articles.py --dry-run            # 只生成文件，不入库
  python tools/import_articles.py --limit 5            # 只导 5 篇做验证
  python tools/import_articles.py --site 学工在线       # 只导某个站点
  python tools/import_articles.py                      # 全量
"""
from __future__ import annotations

import argparse
import csv
import json
import os
import re
import sys
import time
from collections import defaultdict

import requests

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DECISION = os.path.join(ROOT, "data", "整理", "5-入库决策.csv")
RAW_DIR = os.path.join(ROOT, "武汉文理学院知识库", "JSONL原始数据")
OUT_DIR = os.path.join(ROOT, "data", "入库语料-逐篇")
API = "http://127.0.0.1:8080"
ADMIN = ("admin", "Admin@123456")

# 三级数据分级判定规则（与后端 DataLevel 对齐）：
# - CORE（核心数据）：含实名名单/个人学籍/结果公示/成绩薪酬编制等，不切片不向量化，仅管理员查原文 + 工单出口
# - OFFICE（办公信息）：校内通知、教师流程、部门内部办公与考核细则，正常切片，仅登录用户可查
# - PUBLIC（公开）：规章制度、招生章程、专业介绍、办事指南、公开收费标准等，正常切片，游客与登录均可查
CORE_KEYWORDS = (
    "公示", "学籍清理", "转学（转出）", "转专业公示", "招募结果", "初审结果",
    "获奖及决赛入选", "拟推荐", "获奖教师", "成绩排名", "成绩汇总", "学籍预警名单",
    "薪酬", "核定表", "教职工编制", "人员编制", "名册", "实名名单", "受助名单",
    "个人简介", "个人简历", "简历", "现任领导", "创业成果简介",
)
CORE_EXCLUDE = (
    "收费公示", "收费目录", "收费标准", "课程名单", "管理办法", "实施办法", "办理流程", "工作流程", "预算编制",
)
OFFICE_SITE_COLUMNS = {
    ("教务处", "教师流程"),
    ("教务处", "教务通知"),
    ("科研处", "通知公告-人文社科"),
    ("科研处", "通知公告-自然科学"),
    ("财务处", "通知公告"),
    ("人事处", "管理制度"),
    ("人事处", "通知公告"),
    ("学工在线", "通知公告"),
    ("图书馆", "通知公告"),
    ("主站", "通知公告"),
}
OFFICE_TITLE_KEYWORDS = (
    "教师成绩", "调停课", "监考", "排课", "报账员", "预算编制", "考勤管理",
    "绩效考核", "校内公开选拔", "暑期教师研修", "党政工联席会议", "试卷检查",
    "学工队伍", "综合素质测评", "助学贷款毕业确认", "开闭馆通知", "图书延期通知",
    "工作委员会", "专题会议",
)
PUBLIC_FORCE_KEYWORDS = (
    "招生计划", "招生章程", "专业介绍", "录取通知书", "收费目录", "收费标准",
)

# 内容分类（固定字典，与后端 DataCategory 一致）；顺序即优先级
CATEGORY_RULES = [
    ("ADMISSION", ["招生", "专升本", "专业介绍", "专业特色", "录取"]),
    ("ACADEMIC", ["教务", "教学", "学籍", "考试", "课程", "培养", "学分", "毕业", "学位", "实训基地"]),
    ("FEE", ["收费", "票据", "财务", "价格", "预算", "缴费"]),
    ("GUIDE", ["流程", "指南", "办事"]),
    ("RULE", ["规章制度", "管理制度", "办法", "条例", "规定", "章程", "细则", "政策法规", "准则", "岗位设置", "任聘", "联席会议"]),
    ("PROFILE", ["概况", "简介", "领导", "机构", "院系", "学院介绍", "学校简介", "发展规划", "办学基本", "信息公开年度报告"]),
    ("NOTICE", ["通知", "公告", "公示", "通报", "提示"]),
]


def category_of(category: str, title: str) -> str:
    text = f"{category} {title}"
    for code, keywords in CATEGORY_RULES:
        if any(k in text for k in keywords):
            return code
    return "OTHER"

BAD_CHARS = re.compile(r'[\\/:*?"<>|\r\n\t]+')


def safe_name(title: str, limit: int = 90) -> str:
    name = BAD_CHARS.sub("_", title).strip().strip(".")
    return (name[:limit] or "未命名")


def load_decisions():
    with open(DECISION, encoding="utf-8-sig") as fh:
        rows = list(csv.DictReader(fh))
    return [r for r in rows if r.get("去向") == "QA"]


def load_articles(site: str):
    path = os.path.join(RAW_DIR, f"{site}.jsonl")
    if not os.path.isfile(path):
        return {}
    by_url, by_title = {}, defaultdict(list)
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line:
                continue
            try:
                item = json.loads(line)
            except json.JSONDecodeError:
                continue
            if item.get("status") not in (None, "ok"):
                continue
            if not (item.get("content") or "").strip():
                continue
            by_url[item.get("url", "").strip()] = item
            by_title[(item.get("title") or "").strip()].append(item)
    return {"url": by_url, "title": by_title}


def pick(index, row):
    item = index["url"].get((row.get("URL") or "").strip())
    if item:
        return item
    bucket = index["title"].get((row.get("标题") or "").strip()) or []
    return bucket[0] if bucket else None


def visibility_of(site: str, title: str, col: str = "") -> str:
    t = title or ""
    c = col or ""
    if any(k in t for k in CORE_KEYWORDS) and not any(ex in t for ex in CORE_EXCLUDE) and c != "收费公示":
        return "CORE"
    if any(k in t for k in PUBLIC_FORCE_KEYWORDS):
        return "PUBLIC"
    if (site, c) in OFFICE_SITE_COLUMNS or any(k in t for k in OFFICE_TITLE_KEYWORDS):
        return "OFFICE"
    return "PUBLIC"


def render(site: str, category: str, item: dict) -> str:
    head = [f"# {item.get('title','').strip()}", ""]
    meta = []
    if item.get("date"):
        meta.append(f"发布：{item['date']}")
    if item.get("url"):
        meta.append(f"来源：{item['url']}")
    if meta:
        head.append(" / ".join(meta))
    head.append(f"原栏目：{category or item.get('category','')} / 站点：{site}")
    head.extend(["", ""])
    return "\n".join(head) + (item.get("content") or "").strip() + "\n"


def login(session: requests.Session):
    resp = session.post(f"{API}/api/auth/login", json={"username": ADMIN[0], "password": ADMIN[1]},
                        headers={"X-Requested-With": "CampusQA"}, timeout=20)
    resp.raise_for_status()
    if resp.json().get("code") != 200:
        raise SystemExit(f"登录失败：{resp.json().get('msg')}")


def existing_names(session: requests.Session):
    resp = session.get(f"{API}/api/kb/documents", timeout=30)
    resp.raise_for_status()
    return {d["fileName"] for d in resp.json()["data"]}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true", help="只写文件，不调接口")
    ap.add_argument("--limit", type=int, default=0, help="最多导入多少篇")
    ap.add_argument("--site", default="", help="只处理指定站点")
    ap.add_argument("--sleep", type=float, default=0.15, help="每篇之间的间隔秒数")
    args = ap.parse_args()

    rows = load_decisions()
    if args.site:
        rows = [r for r in rows if r["站点"] == args.site]
    if args.limit:
        rows = rows[: args.limit]
    print(f"待处理 {len(rows)} 篇", flush=True)

    session = requests.Session()
    if not args.dry_run:
        login(session)
        known = existing_names(session)
        print(f"库中已有 {len(known)} 份资料，同名将跳过", flush=True)
    else:
        known = set()

    indexes, stats = {}, defaultdict(int)
    written = uploaded = skipped = failed = 0
    for i, row in enumerate(rows, 1):
        site, title = row["站点"], row["标题"]
        if site not in indexes:
            indexes[site] = load_articles(site)
        item = pick(indexes[site], row)
        if not item:
            stats["原文缺失"] += 1
            print(f"[缺原文] {site} / {title}（URL {row.get('URL','')}）", flush=True)
            continue

        folder = os.path.join(OUT_DIR, site)
        os.makedirs(folder, exist_ok=True)
        text = render(site, row.get("原栏目", ""), item)
        # 同一站点可能有同名文章：内容相同就复用，内容不同才追加序号，避免重复导入
        base = safe_name(title)
        path = os.path.join(folder, base + ".md")
        n = 2
        while os.path.exists(path):
            with open(path, encoding="utf-8") as fh:
                if fh.read() == text:
                    break
            path = os.path.join(folder, f"{base}-{n}.md")
            n += 1
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(text)
        written += 1

        file_name = os.path.basename(path)
        if args.dry_run:
            continue
        if file_name in known:
            skipped += 1
            continue
        level = visibility_of(site, title, row.get("原栏目", ""))
        try:
            with open(path, "rb") as fh:
                resp = session.post(f"{API}/api/kb/upload",
                                    files={"file": (file_name, fh, "text/markdown")},
                                    data={"visibility": level,
                                          "category": category_of(row.get("原栏目", ""), title),
                                          "site": site},
                                    headers={"X-Requested-With": "CampusQA"}, timeout=60)
            payload = resp.json()
            if payload.get("code") != 200:
                failed += 1
                print(f"[失败] {site}/{file_name}: {payload.get('msg')}", flush=True)
            else:
                uploaded += 1
                known.add(file_name)
                stats[level] += 1
        except Exception as e:  # 网络或接口异常：记录后继续，支持断点重跑
            failed += 1
            print(f"[异常] {site}/{file_name}: {e}", flush=True)
        if i % 25 == 0:
            print(f"进度 {i}/{len(rows)}｜写入 {written}｜入库 {uploaded}｜跳过 {skipped}｜失败 {failed}", flush=True)
        time.sleep(args.sleep)

    print(json.dumps({"待处理": len(rows), "写入文件": written, "已入库": uploaded,
                      "跳过已存在": skipped, "失败": failed, "分级": dict(stats),
                      "原文缺失": stats["原文缺失"]}, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
