# -*- coding: utf-8 -*-
"""
从 campus GLB 生成地图数据集（POI 表 + 可通行栅格 + 寻路验证）。

产物（data/校园地图/plan_v5/）：
  buildings.csv        42 栋建筑：编号、名称、坐标、尺寸、面积、高度
  walk_mask.png        可通行区域栅格（道路+人行道+广场），供 A* 寻路
  route_demo.png       在栅格上实测一条路线，用于验证
  sql/campus-map-real.sql  poi 表数据（真实坐标）

坐标：沿用模型坐标（1 单位 = 1 米），X 向东，Z 向南为模型 Z 正方向。
"""
import json
import math
import os
import struct

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont
from scipy.ndimage import distance_transform_edt

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GLB = r"E:/Aqq微信下载/qq下载/wuhan_wenli_campus_v5.glb"
OUT = os.path.join(ROOT, "data", "校园地图", "plan_v5")
SQL_OUT = os.path.join(ROOT, "sql", "campus-map-real.sql")

# 从模型标签几何中读出的真实楼名（其余 38 栋在模型里就是"建筑（待核实）"）
NAME = {
    "V4_B04": "和澄苑14号楼",
    "V4_B05": "和澄苑",
    "V4_B10": "和润苑",
    "V4_B29": "商学院",
}

WALK_MATS = {"V5_沥青", "V5_人行道", "MAT_广场铺装", "MAT_石材"}


def load_glb(path):
    f = open(path, "rb")
    magic, _, _ = struct.unpack("<III", f.read(12))
    assert magic == 0x46546C67
    jl, _ = struct.unpack("<II", f.read(8))
    js = json.loads(f.read(jl).decode("utf-8"))
    bl, _ = struct.unpack("<II", f.read(8))
    return js, f.read(bl)


def ident():
    return [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]


def mmul(a, b):
    r = [0.0] * 16
    for c in range(4):
        for i in range(4):
            r[c * 4 + i] = sum(a[k * 4 + i] * b[c * 4 + k] for k in range(4))
    return r


def nmat(nd):
    if "matrix" in nd:
        return list(nd["matrix"])
    t = nd.get("translation", [0, 0, 0])
    x, y, z, w = nd.get("rotation", [0, 0, 0, 1])
    s = nd.get("scale", [1, 1, 1])
    m = [1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w), 0,
         2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w), 0,
         2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y), 0,
         0, 0, 0, 1]
    for c in range(3):
        for r in range(3):
            m[c * 4 + r] *= s[c]
    m[12], m[13], m[14] = t
    return m


def read_pos(js, bin_, idx):
    ac = js["accessors"][idx]
    bv = js["bufferViews"][ac["bufferView"]]
    base = bv.get("byteOffset", 0) + ac.get("byteOffset", 0)
    stride = bv.get("byteStride") or 12
    if stride == 12:
        flat = np.frombuffer(bin_, dtype="<f4", count=ac["count"] * 3, offset=base)
        return flat.reshape(-1, 3)
    out = np.empty((ac["count"], 3), dtype=np.float32)
    for i in range(ac["count"]):
        out[i] = struct.unpack_from("<fff", bin_, base + i * stride)
    return out


def read_idx(js, bin_, idx):
    ac = js["accessors"][idx]
    bv = js["bufferViews"][ac["bufferView"]]
    base = bv.get("byteOffset", 0) + ac.get("byteOffset", 0)
    fmt = {5121: "<u1", 5123: "<u2", 5125: "<u4"}[ac["componentType"]]
    return np.frombuffer(bin_, dtype=fmt, count=ac["count"], offset=base).astype(np.int32)


def project(pts, m):
    x = pts[:, 0] * m[0] + pts[:, 1] * m[4] + pts[:, 2] * m[8] + m[12]
    z = pts[:, 0] * m[2] + pts[:, 1] * m[6] + pts[:, 2] * m[10] + m[14]
    y = pts[:, 0] * m[1] + pts[:, 1] * m[5] + pts[:, 2] * m[9] + m[13]
    return np.stack([x, z], 1), y


def main():
    js, bin_ = load_glb(GLB)
    os.makedirs(OUT, exist_ok=True)
    mats = [m.get("name") for m in js["materials"]]
    nodes = js["nodes"]
    world, stack = {}, [(i, ident()) for i in js["scenes"][0]["nodes"]]
    while stack:
        i, pm = stack.pop()
        m = mmul(pm, nmat(nodes[i]))
        world[i] = m
        for c in nodes[i].get("children", []):
            stack.append((c, m))

    buildings, walk_prims, gate_prims, track_prims = [], [], [], []
    for i, m in world.items():
        nd = nodes[i]
        nm = nd.get("name", "")
        if "mesh" not in nd:
            continue
        for pr in js["meshes"][nd["mesh"]].get("primitives", []):
            mi = pr.get("material")
            mn = mats[mi] if mi is not None else ""
            pos = read_pos(js, bin_, pr["attributes"]["POSITION"])
            if nm.startswith("V4_B") and "_" not in nm[4:]:
                xy, y = project(pos, m)
                buildings.append((nm, xy, y))
            elif nm.startswith("东门") and "_" in nm and not nm.startswith("东门（南）"):
                xy, y = project(pos, m)
                gate_prims.append((nm, xy, y))
            elif nm.startswith("东门（南）"):
                xy, y = project(pos, m)
                gate_prims.append((nm, xy, y))
            elif mn in ("MAT_塑胶跑道", "MAT_足球场草"):
                xy, y = project(pos, m)
                track_prims.append((nm, xy, y))
            if mn in WALK_MATS:
                xy, _ = project(pos, m)
                walk_prims.append((nm, xy))

    # 运动场整体范围
    def merge_bbox(items):
        allp = np.vstack([it[1] for it in items])
        return allp.min(0), allp.max(0)

    # 归并同名建筑（多材质部件）
    agg = {}
    for nm, xy, y in buildings:
        agg.setdefault(nm, []).append((xy, y))
    rows = []
    for nm, parts in sorted(agg.items()):
        allxy = np.vstack([p[0] for p in parts])
        ally = np.concatenate([p[1] for p in parts])
        area = 0.0
        for xy, _ in parts:
            pass
        # 面积用凸包近似
        from math import atan2
        pts = allxy[np.lexsort((allxy[:, 1], allxy[:, 0]))]
        def hull(P):
            def cross(o, a, b):
                return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
            lo, up = [], []
            for p in P:
                while len(lo) >= 2 and cross(lo[-2], lo[-1], p) <= 0:
                    lo.pop()
                lo.append(tuple(p))
            for p in P[::-1]:
                while len(up) >= 2 and cross(up[-2], up[-1], p) <= 0:
                    up.pop()
                up.append(tuple(p))
            return lo[:-1] + up[:-1]
        h = hull(pts)
        for k in range(len(h)):
            x1, y1 = h[k]
            x2, y2 = h[(k + 1) % len(h)]
            area += x1 * y2 - x2 * y1
        area = abs(area) / 2
        rows.append({
            "id": "poi_b" + nm.replace("V4_B", ""),
            "model_name": nm,
            "name": NAME.get(nm, ""),
            "cx": float(allxy[:, 0].mean()),
            "cz": float(allxy[:, 1].mean()),
            "x0": float(allxy[:, 0].min()), "x1": float(allxy[:, 0].max()),
            "z0": float(allxy[:, 1].min()), "z1": float(allxy[:, 1].max()),
            "w": float(allxy[:, 0].max() - allxy[:, 0].min()),
            "d": float(allxy[:, 1].max() - allxy[:, 1].min()),
            "h": float(ally.max() - ally.min()),
            "area": area,
        })

    # 校门
    gates = {}
    for nm, xy, y in gate_prims:
        g = "东门（南）" if nm.startswith("东门（南）") else "东门"
        gates.setdefault(g, []).append(xy)
    gate_rows = []
    for g, arrs in gates.items():
        a = np.vstack(arrs)
        gate_rows.append({"id": "poi_gate_e" + ("s" if "南" in g else ""), "name": g,
                          "cx": float(a[:, 0].mean()), "cz": float(a[:, 1].mean())})

    # 运动场
    tb0, tb1 = merge_bbox(track_prims) if track_prims else (None, None)
    track = None
    if tb0 is not None:
        # 与平面图一致：整体南移 12 m（见 render_plan_from_glb.STADIUM_DZ）
        track = {"id": "poi_track", "name": "田径运动场",
                 "cx": float((tb0[0] + tb1[0]) / 2), "cz": float((tb0[1] + tb1[1]) / 2) + 12.0}

    print("建筑 %d 栋，校门 %d 个，运动场 %s" % (len(rows), len(gate_rows), "有" if track else "无"))

    # ---- buildings.csv ----
    import csv
    with open(os.path.join(OUT, "buildings.csv"), "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f)
        w.writerow(["编号", "模型对象名", "建筑名称", "中心X", "中心Z", "西", "东", "北", "南",
                    "宽(m)", "深(m)", "高(m)", "占地面积(㎡)"])
        for r in rows:
            w.writerow([r["id"].replace("poi_b", "B"), r["model_name"], r["name"] or "（待命名）",
                        round(r["cx"], 1), round(r["cz"], 1), round(r["x0"], 1), round(r["x1"], 1),
                        round(r["z0"], 1), round(r["z1"], 1), round(r["w"], 1), round(r["d"], 1),
                        round(r["h"], 1), round(r["area"], 0)])

    # ---- 可通行栅格 ----
    allp = np.vstack([p for _, p in walk_prims])
    x0, z0 = allp.min(0)
    x1, z1 = allp.max(0)
    RES = 2.0            # 每米像素数
    MW, MH = int((x1 - x0) * RES) + 2, int((z1 - z0) * RES) + 2
    mask = Image.new("L", (MW, MH), 0)
    dm = ImageDraw.Draw(mask)
    for _, xy in walk_prims:
        # 三角面填充过于细碎，改用每 3 点一组的多边形近似（此处按顶点包络填充）
        pass
    # 用逐三角面填充
    for i, m in world.items():
        nd = nodes[i]
        if "mesh" not in nd:
            continue
        for pr in js["meshes"][nd["mesh"]].get("primitives", []):
            mi = pr.get("material")
            if mi is None or mats[mi] not in WALK_MATS:
                continue
            pos = read_pos(js, bin_, pr["attributes"]["POSITION"])
            xy, _ = project(pos, m)
            px = (xy[:, 0] - x0) * RES + 1
            pz = (xy[:, 1] - z0) * RES + 1
            if pr.get("indices") is not None:
                idx = read_idx(js, bin_, pr["indices"])
                for k in range(0, len(idx) - 2, 3):
                    dm.polygon([(px[idx[k]], pz[idx[k]]), (px[idx[k + 1]], pz[idx[k + 1]]),
                                (px[idx[k + 2]], pz[idx[k + 2]])], fill=255)
    # 轻微闭运算，连通小缝隙
    mask = mask.filter(ImageFilter.MaxFilter(3)).filter(ImageFilter.MinFilter(3))
    mask.save(os.path.join(OUT, "walk_mask.png"))
    walkable = np.array(mask) > 128
    print("栅格 %dx%d，可通行像素 %d（%.1f%%）" % (MW, MH, walkable.sum(), 100 * walkable.mean()))

    # ---- A* 寻路验证（只在最大连通块内寻路）----
    from scipy.ndimage import label as ndlabel
    lab, ncomp = ndlabel(walkable)
    if ncomp > 1:
        sizes = np.bincount(lab.ravel())
        sizes[0] = 0
        walkable = lab == int(np.argmax(sizes))
        print("保留最大连通块：%d 像素（原 %d 块）" % (walkable.sum(), ncomp))
    edt = distance_transform_edt(walkable)
    yy, xx = np.where(walkable)

    def snap(x, z):
        px_, pz_ = int((x - x0) * RES + 1), int((z - z0) * RES + 1)
        if 0 <= pz_ < MH and 0 <= px_ < MW and walkable[pz_, px_]:
            return px_, pz_
        d = (xx - px_) ** 2 + (yy - pz_) ** 2
        k = int(np.argmin(d))
        return int(xx[k]), int(yy[k])

    def astar(start, goal):
        import heapq
        sx, sy = start
        gx, gy = goal
        openq = [(0.0, (sx, sy))]
        came, cost = {}, {start: 0.0}
        dirs = [(-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1)]
        while openq:
            _, (cx, cy) = heapq.heappop(openq)
            if (cx, cy) == (gx, gy):
                path = [(cx, cy)]
                while path[-1] in came:
                    path.append(came[path[-1]])
                return path[::-1]
            g = cost[(cx, cy)]
            for dx, dy in dirs:
                nx, ny = cx + dx, cy + dy
                if not (0 <= nx < MW and 0 <= ny < MH) or not walkable[ny, nx]:
                    continue
                step = math.hypot(dx, dy) * (1.0 + 2.2 * math.exp(-edt[ny, nx] / 2.5))
                ng = g + step
                if ng < cost.get((nx, ny), 1e18):
                    cost[(nx, ny)] = ng
                    came[(nx, ny)] = (cx, cy)
                    heapq.heappush(openq, (ng + math.hypot(nx - gx, ny - gy), (nx, ny)))
        return None

    route_info = None
    gate = next((g for g in gate_rows if "南" not in g["name"]), gate_rows[0] if gate_rows else None)
    targets = [r for r in rows if r["name"]] or sorted(rows, key=lambda r: -r["area"])[:3]
    base = Image.open(os.path.join(OUT, "campus_plan.png")).convert("RGB")
    dr2 = ImageDraw.Draw(base)
    PAD2 = 100
    X0 = min(r["x0"] for r in rows) - 60
    X1 = max(r["x1"] for r in rows) + 60
    Z0 = min(r["z0"] for r in rows) - 60
    Z1 = max(r["z1"] for r in rows) + 60
    s2 = (base.size[0] - 2 * PAD2) / max(X1 - X0, 1e-6)
    if (Z1 - Z0) * s2 > (base.size[0] - 2 * PAD2) * 1.35:
        s2 = (base.size[0] - 2 * PAD2) * 1.35 / (Z1 - Z0)
    routes = []
    if gate:
        s_px = snap(gate["cx"], gate["cz"])
        for t in targets:
            g_px = snap(t["cx"], t["cz"])
            path = astar(s_px, g_px)
            if not path:
                print("  %s → %s 不可达" % (gate["name"], t.get("name") or t["model_name"]))
                continue
            meters = sum(math.hypot(path[i + 1][0] - path[i][0], path[i + 1][1] - path[i][1])
                         for i in range(len(path) - 1)) / RES
            print("  %s → %s：%.0f 米（%d 点）" % (gate["name"], t.get("name") or t["model_name"], meters, len(path)))
            routes.append({"from": gate["name"], "to": t.get("name") or t["model_name"], "meters": round(meters)})
            pl = [(PAD2 + ((x0 + (px - 1) / RES) - X0) * s2,
                   PAD2 + ((z0 + (py - 1) / RES) - Z0) * s2) for px, py in path[::2]]
            col = ["#0F6E56", "#A32D2D", "#185FA5"][len(routes) % 3]
            dr2.line(pl, fill=col, width=8, joint="curve")
            for p_, c_ in ((pl[0], col), (pl[-1], col)):
                dr2.ellipse([p_[0] - 11, p_[1] - 11, p_[0] + 11, p_[1] + 11], fill=c_, outline="white", width=3)
    if routes:
        route_info = routes
        base.save(os.path.join(OUT, "route_demo.png"))
        print("路线图:", os.path.join(OUT, "route_demo.png"))

    # ---- SQL ----
    def esc(s):
        return (s or "").replace("'", "''")

    lines = [
        "-- 校园地图真实数据（由 campus GLB 模型几何导出，1 单位 = 1 米）",
        "-- 坐标沿用模型坐标：pos_x 向东，pos_z 向南（模型 Z 正方向）",
        "-- 建筑名称：仅 B04/B05/B10/B29 在模型标签中有实名，其余待人工指认",
        "-- 田径运动场坐标含 +12 m 南向显示修正，与 campus_plan.png 保持一致",
        "USE `campus_map`;",
        "DELETE FROM `poi`;",
        "",
        "INSERT INTO `poi` (`id`,`name`,`category`,`pos_x`,`pos_y`,`pos_z`,`intro`,`data_level`,`sort_no`,`visible`,`status`) VALUES",
    ]
    vals = []
    for r in rows:
        nm = r["name"] or ("建筑%s（待命名）" % r["id"].replace("poi_b", "B"))
        vals.append("('%s','%s','building',%.1f,0.0,%.1f,'占地约 %.0f ㎡，高 %.1f m；模型对象 %s','PUBLIC',%d,1,1)"
                    % (r["id"], esc(nm), r["cx"], r["cz"], r["area"], r["h"], r["model_name"],
                       int(r["cz"])))
    for g in gate_rows:
        vals.append("('%s','%s','gate',%.1f,0.0,%.1f','校园出入口','PUBLIC',900,1,1)"
                    % (g["id"], esc(g["name"]), g["cx"], g["cz"]))
    if track:
        vals.append("('%s','%s','sport',%.1f,0.0,%.1f','标准田径场与足球场，含看台与灯塔','PUBLIC',800,1,1)"
                    % (track["id"], track["name"], track["cx"], track["cz"]))
    lines.append(",\n".join(vals) + ";")
    lines.append("")
    lines.append("-- 别名（人工补充俗称，例如“一教”“1号楼”指向同一 POI）")
    lines.append("-- INSERT INTO poi_alias (poi_id, alias, weight) VALUES ('poi_b05','和澄苑5栋',100);")
    os.makedirs(os.path.dirname(SQL_OUT), exist_ok=True)
    open(SQL_OUT, "w", encoding="utf-8").write("\n".join(lines))
    print("SQL:", SQL_OUT)

    json.dump({"counts": {"buildings": len(rows), "gates": len(gate_rows)},
               "route_demo": route_info,
               "raster": {"width": MW, "height": MH, "res_px_per_m": RES,
                          "origin_x": float(x0), "origin_z": float(z0)}},
              open(os.path.join(OUT, "dataset_meta.json"), "w", encoding="utf-8"),
              ensure_ascii=False, indent=2)


if __name__ == "__main__":
    main()
