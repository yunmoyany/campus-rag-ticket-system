# -*- coding: utf-8 -*-
"""
通过高德 Web 服务 API 获取校园真实 POI 与步行路线，用于校准模型与平面图。

用途：
  1. 拉取校区周边 POI（真实楼名 + GCJ-02 经纬度）
  2. 拉取若干条步行路线（真实距离），用于校核"1 单位 = 1 米"的假设
  3. 与模型坐标做仿射配准，得出生尺度与旋转角（校准北向）

使用前必须申请 Key（免费）：
  1. 打开 https://lbs.amap.com/ 注册并登录
  2. 控制台 → 应用管理 → 我的应用 → 创建新应用
  3. 添加 Key，服务平台选「Web服务」（注意不是「Web端(JS API)」）
  4. 把 Key 配到环境变量：
       PowerShell:  $env:AMAP_KEY = "你的key"
       Bash:        export AMAP_KEY=你的key

运行：
  python tools/amap_probe.py
输出：data/校园地图/amap/poi.csv、walk.csv、summary.json
"""
import csv
import json
import math
import os
import sys
import time
import urllib.parse
import urllib.request

KEY = os.environ.get("AMAP_KEY", "").strip()
OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                   "data", "校园地图", "amap")
BASE = "https://restapi.amap.com/v3"


def call(path, **params):
    params["key"] = KEY
    url = "%s/%s?%s" % (BASE, path, urllib.parse.urlencode(params, encoding="utf-8"))
    with urllib.request.urlopen(url, timeout=20) as r:
        data = json.loads(r.read().decode("utf-8"))
    if data.get("status") != "1":
        raise RuntimeError("高德接口返回错误：%s %s" % (data.get("info"), data.get("infocode")))
    return data


def parse_loc(s):
    lng, lat = s.split(",")
    return float(lng), float(lat)


def haversine(a, b):
    """两点球面距离（米）"""
    R = 6371008.8
    lon1, lat1, lon2, lat2 = map(math.radians, [a[0], a[1], b[0], b[1]])
    dlon, dlat = lon2 - lon1, lat2 - lat1
    h = math.sin(dlat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlon / 2) ** 2
    return 2 * R * math.asin(math.sqrt(h))


def main():
    if not KEY:
        print("未检测到 AMAP_KEY 环境变量。\n")
        print("申请步骤：")
        print("  1) https://lbs.amap.com/ 注册登录")
        print("  2) 控制台 → 应用管理 → 创建新应用")
        print("  3) 添加 Key，服务平台选「Web服务」")
        print("  4) Windows PowerShell 执行：$env:AMAP_KEY = \"你的key\"")
        print("     然后重新运行本脚本")
        sys.exit(1)

    os.makedirs(OUT, exist_ok=True)

    # 1) 定位校区中心
    d = call("place/text", keywords="武汉文理学院", city="武汉", offset=5, page=1)
    pois = d.get("pois", [])
    if not pois:
        print("未搜到学校，请检查 Key 是否开通 Web 服务")
        sys.exit(1)
    school = pois[0]
    center = parse_loc(school["location"])
    print("校区中心：%s  %s" % (school["name"], school["location"]))
    print("地址：%s" % school.get("address"))

    # 2) 周边 POI 搜索（校园半径 1.2km）
    rows, seen = [], set()
    for page in range(1, 9):
        d = call("place/around", location="%.6f,%.6f" % center, radius=1200,
                 offset=25, page=page, sortrule="distance")
        got = d.get("pois", [])
        if not got:
            break
        for p in got:
            pid = p.get("id")
            if pid in seen:
                continue
            seen.add(pid)
            lng, lat = parse_loc(p["location"])
            rows.append({
                "name": p.get("name", ""),
                "type": p.get("type", ""),
                "lng": lng, "lat": lat,
                "distance_m": round(haversine(center, (lng, lat))),
                "address": (p.get("address") if isinstance(p.get("address"), str) else ""),
                "id": pid,
            })
        time.sleep(0.2)

    # 只保留与校园问答相关的类别/名称
    KW = ("苑", "楼", "学院", "门", "食堂", "馆", "场", "中心", "广场", "宿舍", "门诊", "医务")
    rel = [r for r in rows if any(k in r["name"] for k in KW)]
    print("周边 POI 共 %d 个，其中疑似校内设施 %d 个" % (len(rows), len(rel)))

    with open(os.path.join(OUT, "poi.csv"), "w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=["name", "type", "lng", "lat", "distance_m", "address", "id"])
        w.writeheader()
        w.writerows(rel)

    # 3) 步行路线（用于校核距离）
    walk_rows = []
    targets = [r for r in rel if any(k in r["name"] for k in ("苑", "楼", "学院", "食堂", "馆"))][:12]
    for t in targets:
        try:
            d = call("direction/walking",
                     origin="%.6f,%.6f" % center,
                     destination="%.6f,%.6f" % (t["lng"], t["lat"]))
        except Exception as e:
            print("  步行规划失败：%s（%s）" % (t["name"], e))
            continue
        paths = (d.get("route") or {}).get("paths") or []
        if not paths:
            continue
        p0 = paths[0]
        walk_rows.append({
            "to": t["name"],
            "distance_m_api": int(p0.get("distance", 0)),
            "straight_m": round(haversine(center, (t["lng"], t["lat"]))),
            "duration_s": int(p0.get("duration", 0)),
            "steps": len(p0.get("steps", [])),
        })
        print("  %s：步行 %s 米（直线 %s 米）" % (
            t["name"], walk_rows[-1]["distance_m_api"], walk_rows[-1]["straight_m"]))
        time.sleep(0.2)

    with open(os.path.join(OUT, "walk.csv"), "w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=["to", "distance_m_api", "straight_m", "duration_s", "steps"])
        w.writeheader()
        w.writerows(walk_rows)

    # 4) 汇总：给出与模型坐标配准所需的基准点
    summary = {
        "center": {"name": school["name"], "lng": center[0], "lat": center[1]},
        "poi_total": len(rows),
        "poi_campus": len(rel),
        "walk_samples": len(walk_rows),
        "next_step": [
            "挑 2 个已知模型坐标的 POI（建议东门与最西南角建筑）",
            "用两点经纬度算真实距离，与模型坐标距离相比，得出 米/单位 比例",
            "用两点的方位角差，得出模型的旋转角（校准北向）",
        ],
    }
    json.dump(summary, open(os.path.join(OUT, "summary.json"), "w", encoding="utf-8"),
              ensure_ascii=False, indent=2)
    print("\n输出目录：", OUT)
    print("下一步：从 poi.csv 里挑东门和最西南角建筑，我用两点距离反推比例尺并校准北向。")


if __name__ == "__main__":
    main()
