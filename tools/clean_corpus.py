# -*- coding: utf-8 -*-
"""语料清理：剔除与武汉文理学院无关的外部文件，并做内容去重。

判定口径（只看标题，且标题里出现校名的一律保留）：
- 国家级法律法规/部委文件：中华人民共和国…、教育部/财政部/税务总局/发改委…
- 省级文件：湖北省人民政府/教育厅/财政厅/发改委/物价局、鄂价费/鄂发改/鄂财/鄂教
- 其他单位：江汉大学（不含"江汉大学文理学院"）、其他高校、数据库厂商手册

去重口径：正文归一（去空白与标点）后完全一致视为重复，保留标题更短、来源单位更明确的一份。

用法：
  python tools/clean_corpus.py --dry-run     # 只报告
  python tools/clean_corpus.py --apply       # 实际删除
"""
from __future__ import annotations

import argparse
import collections
import hashlib
import re

import requests

API = "http://127.0.0.1:8080"
ADMIN = ("admin", "Admin@123456")

SCHOOL = ("武汉文理学院", "文理学院", "我校", "本校")

EXTERNAL_PATTERNS = [
    r"^中华人民共和国",
    r"^(教育部|财政部|国家税务总局|国家发展改革委|人力资源和社会保障部|国务院|中共中央)",
    r"^湖北省(人民政府|教育厅|财政厅|发展和改革委员会|发改委|物价局)",
    r"^(鄂价费|鄂发改|鄂财|鄂教)",
    r"^江汉大学(?!文理学院)",
    r"北大法宝",
    r"^(北京大学|清华大学|复旦大学|浙江大学)",
]


def is_external(title: str) -> bool:
    if any(s in title for s in SCHOOL):
        return False
    return any(re.search(p, title) for p in EXTERNAL_PATTERNS)


def normalize(text: str) -> str:
    """去掉空白与标点，只比正文内容；中文仍算作 \\w，不会被误删。"""
    return re.sub(r"[\s\W_]+", "", text, flags=re.UNICODE)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true")
    args = ap.parse_args()

    s = requests.Session()
    s.post(f"{API}/api/auth/login", json={"username": ADMIN[0], "password": ADMIN[1]},
           headers={"X-Requested-With": "CampusQA"}, timeout=20).raise_for_status()
    docs = s.get(f"{API}/api/kb/documents", timeout=60).json()["data"]
    print(f"当前资料 {len(docs)} 份", flush=True)

    external = [d for d in docs if is_external(d["fileName"])]
    print(f"\n[外部资料] {len(external)} 份：", flush=True)
    for d in external:
        print(f"  {d['id']:>5} {d['fileName'][:60]}", flush=True)

    print("\n正在读取正文做去重…", flush=True)
    bodies, exact = {}, collections.defaultdict(list)
    for i, d in enumerate(docs, 1):
        if any(d["id"] == e["id"] for e in external):
            continue
        text = s.get(f"{API}/api/kb/documents/{d['id']}/text", timeout=60).json()["data"].get("text") or ""
        cleaned = normalize(text)
        bodies[d["id"]] = cleaned
        exact[hashlib.sha1(cleaned.encode()).hexdigest()].append(d)
        if i % 150 == 0:
            print(f"  {i}/{len(docs)}", flush=True)

    dup_ids, suspects = [], []

    # 1) 正文完全一致
    for group in [g for g in exact.values() if len(g) > 1]:
        group.sort(key=lambda d: (len(d["fileName"]), d["id"]))
        print(f"  [完全重复] 保留 {group[0]['fileName'][:44]}", flush=True)
        for d in group[1:]:
            print(f"      删除 {d['id']:>5} {d['fileName'][:44]}", flush=True)
            dup_ids.append(d["id"])

    # 2) 文件名带 -2/-3 且基名存在（重复导入的残留）
    names = {d["fileName"] for d in docs}
    for d in docs:
        if d["id"] in dup_ids or d["id"] in {e["id"] for e in external}:
            continue
        m = re.match(r"^(.*)-\d+(\.md)$", d["fileName"])
        if m and (m.group(1) + m.group(2)) in names:
            print(f"  [重复导入] 删除 {d['id']:>5} {d['fileName'][:44]}", flush=True)
            dup_ids.append(d["id"])

    # 3) 近重复：按正文长度排序后与邻近若干篇比对，Jaccard ≥0.95 判重，0.8–0.95 只报告
    ordered = sorted([d for d in docs if d["id"] in bodies], key=lambda d: len(bodies[d["id"]]))
    def shingles(text: str):
        return {text[k:k + 12] for k in range(0, max(0, len(text) - 12), 5)}

    shingle_cache = {}
    for i, a in enumerate(ordered):
        if a["id"] in dup_ids:
            continue
        sa = shingle_cache.setdefault(a["id"], shingles(bodies[a["id"]]))
        if not sa:
            continue
        for b in ordered[i + 1:i + 9]:
            if b["id"] in dup_ids or len(bodies[b["id"]]) == 0:
                continue
            la, lb = len(bodies[a["id"]]), len(bodies[b["id"]])
            if abs(la - lb) / max(la, lb) > 0.15:
                break
            sb = shingle_cache.setdefault(b["id"], shingles(bodies[b["id"]]))
            if not sb:
                continue
            jac = len(sa & sb) / len(sa | sb)
            if jac >= 0.95:
                print(f"  [近重复 {jac:.2f}] 删除 {b['id']:>5} {b['fileName'][:40]}（保留 {a['fileName'][:30]}）", flush=True)
                dup_ids.append(b["id"])
            elif jac >= 0.80:
                suspects.append((round(jac, 2), a["fileName"], b["fileName"]))

    # 4) 过期版本：收费目录保留近两年（2025/2026），招生章程/简章保留 2024 年起
    for d in docs:
        if d["id"] in dup_ids or d["id"] in {e["id"] for e in external}:
            continue
        name = d["fileName"]
        year = re.search(r"(20\d{2})", name)
        if not year:
            continue
        y = int(year.group(1))
        if "收费目录" in name and y < 2025:
            print(f"  [过期版本 {y}] 删除 {d['id']:>5} {name[:44]}", flush=True)
            dup_ids.append(d["id"])
        elif ("招生章程" in name or "招生简章" in name) and y < 2024:
            print(f"  [过期版本 {y}] 删除 {d['id']:>5} {name[:44]}", flush=True)
            dup_ids.append(d["id"])

    if suspects:
        print(f"\n[疑似重复，未删除] {len(suspects)} 对：", flush=True)
        for jac, a, b in suspects:
            print(f"  {jac}  {a[:38]}  ≈  {b[:38]}", flush=True)

    print(f"\n[重复] 共删除 {len(dup_ids)} 份", flush=True)
    to_delete = [d["id"] for d in external] + dup_ids
    print(f"\n合计待删除 {len(to_delete)} 份（外部 {len(external)} + 重复 {len(dup_ids)}），剩余 {len(docs)-len(to_delete)} 份", flush=True)
    if not args.apply:
        print("dry-run：未改动数据", flush=True)
        return

    ok = 0
    for i, doc_id in enumerate(to_delete, 1):
        resp = s.delete(f"{API}/api/kb/documents/{doc_id}", headers={"X-Requested-With": "CampusQA"}, timeout=30)
        if resp.json().get("code") == 200:
            ok += 1
        else:
            print(f"  删除失败 {doc_id}: {resp.json().get('msg')}", flush=True)
        if i % 50 == 0:
            print(f"  已删除 {i}/{len(to_delete)}", flush=True)
    print(f"已删除 {ok} 份", flush=True)


if __name__ == "__main__":
    main()
