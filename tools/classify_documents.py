# -*- coding: utf-8 -*-
"""给已有资料补「内容分类 + 来源单位」。

从资料正文头部的 `原栏目：X / 站点：Y` 解析，按固定字典归一后写回；
只影响展示与筛选，不重建索引、不动向量。可重复执行。

用法：
  python tools/classify_documents.py --dry-run   # 只看分布，不写库
  python tools/classify_documents.py             # 写库
  python tools/classify_documents.py --all       # 连已分类的也重算
"""
from __future__ import annotations

import argparse
import collections
import re

import requests

API = "http://127.0.0.1:8080"
ADMIN = ("admin", "Admin@123456")

# 顺序即优先级：先判招生/教学，再判制度/指南/通知，避免"招生公告"被算成通知
RULES = [
    ("ADMISSION", ["招生", "专升本", "专业介绍", "专业特色", "录取"]),
    ("ACADEMIC", ["教务", "教学", "学籍", "考试", "课程", "培养", "学分", "毕业", "学位", "实训基地"]),
    ("FEE", ["收费", "票据", "财务", "价格", "预算", "缴费"]),
    ("GUIDE", ["流程", "指南", "办事"]),
    ("RULE", ["规章制度", "管理制度", "办法", "条例", "规定", "章程", "细则", "政策法规", "准则", "岗位设置", "任聘", "联席会议"]),
    ("PROFILE", ["概况", "简介", "领导", "机构", "院系", "学院介绍", "学校简介", "发展规划", "办学基本", "信息公开年度报告"]),
    ("NOTICE", ["通知", "公告", "公示", "通报", "提示"]),
]

HEADER = re.compile(r"原栏目：(.+?) / 站点：(\S+)")


def category_of(category: str, title: str) -> str:
    text = f"{category} {title}"
    for code, keywords in RULES:
        if any(k in text for k in keywords):
            return code
    return "OTHER"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--all", action="store_true", help="连已分类的也重算")
    args = ap.parse_args()

    s = requests.Session()
    r = s.post(f"{API}/api/auth/login", json={"username": ADMIN[0], "password": ADMIN[1]},
               headers={"X-Requested-With": "CampusQA"}, timeout=20)
    r.raise_for_status()
    docs = s.get(f"{API}/api/kb/documents", timeout=60).json()["data"]
    todo = [d for d in docs if args.all or not d.get("sourceSite") or (d.get("category") or "OTHER") == "OTHER"]
    print(f"资料 {len(docs)} 份，待补 {len(todo)} 份", flush=True)

    dist, sites = collections.Counter(), collections.Counter()
    changed = 0
    for i, d in enumerate(todo, 1):
        text = s.get(f"{API}/api/kb/documents/{d['id']}/text", timeout=60).json()["data"].get("text") or ""
        m = HEADER.search(text)
        category = category_of(m.group(1) if m else "", d["fileName"])
        site = m.group(2) if m else (d.get("sourceSite") or "")
        dist[category] += 1
        sites[site or "未标注"] += 1
        if args.dry_run:
            continue
        resp = s.patch(f"{API}/api/kb/documents/{d['id']}/meta",
                       json={"visibility": d.get("visibility") or "PUBLIC", "category": category, "site": site},
                       headers={"X-Requested-With": "CampusQA"}, timeout=30)
        if resp.json().get("code") == 200:
            changed += 1
        else:
            print(f"[失败] {d['fileName']}: {resp.json().get('msg')}", flush=True)
        if i % 100 == 0:
            print(f"  {i}/{len(todo)}", flush=True)

    print("分类分布:", dict(dist.most_common()), flush=True)
    print("来源单位:", dict(sites.most_common()), flush=True)
    if not args.dry_run:
        print(f"已更新 {changed} 份", flush=True)


if __name__ == "__main__":
    main()
