# -*- coding: utf-8 -*-
"""
从 wuhan_wenli_campus_v5.blend 导出地图所需的三个产物。

用法（二选一）：
  A. Blender 界面：Scripting 工作区 → 打开本文件 → Run Script
  B. 命令行：
     blender -b "E:/Aqq微信下载/qq下载/wuhan_wenli_campus_v5.blend" -P tools/export_map_from_blend.py

输出（默认写到项目 data/校园地图/export/）：
  1. buildings.csv   42 栋建筑的世界坐标中心、尺寸、标签文字
  2. roads.csv       道路与人行道对象的位置与尺寸（用于人工描中心线）
  3. top_view.png    正交顶视图，作为问答系统的地图底图
  4. meta.json       包围盒、比例尺、坐标系说明

坐标系约定：
  Blender 中 X 为东、Y 为北、Z 为高。ground plane 用 (x, y)。
  脚本同时输出「原始单位」和「按 SCALE 换算后的米」，SCALE 由包围盒反推，
  默认假设 1 单位 = 0.1 米（10 单位 = 1 米），可用 --scale 覆盖。
"""

import bpy
import csv
import json
import os
import sys
import argparse

OUT_DIR = r"C:/Users/17878/Desktop/test/毕设选题-RAG校园问答与工单系统/data/校园地图/export"
RENDER_RES = 4096


def world_bbox(ob):
    """返回世界坐标包围盒的 (min, max) 与中心、尺寸。"""
    corners = [ob.matrix_world @ __import__("mathutils").Vector(c) for c in ob.bound_box]
    xs = [c.x for c in corners]
    ys = [c.y for c in corners]
    zs = [c.z for c in corners]
    return (min(xs), min(ys), min(zs)), (max(xs), max(ys), max(zs))


def label_text(name):
    """从 V5_LABEL_Bxx 文本对象读取标签文字。"""
    ob = bpy.data.objects.get(name)
    if ob and ob.type == "FONT":
        return (ob.data.body or "").replace("\n", " ").strip()
    return ""


def main():
    argv = sys.argv
    argv = argv[argv.index("--") + 1:] if "--" in argv else []
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=OUT_DIR)
    ap.add_argument("--scale", type=float, default=0.0, help="米/单位；0 表示自动推断为 0.1")
    args = ap.parse_args(argv)

    out = args.out
    os.makedirs(out, exist_ok=True)

    meshes = [o for o in bpy.data.objects if o.type == "MESH"]
    print("网格对象总数:", len(meshes))

    # ---- 整体包围盒 ----
    gmin = [1e18] * 3
    gmax = [-1e18] * 3
    for ob in meshes:
        mn, mx = world_bbox(ob)
        for i in range(3):
            gmin[i] = min(gmin[i], mn[i])
            gmax[i] = max(gmax[i], mx[i])
    size = [gmax[i] - gmin[i] for i in range(3)]
    scale = args.scale if args.scale > 0 else 0.1
    print("包围盒 min=%s max=%s" % ([round(v, 1) for v in gmin], [round(v, 1) for v in gmax]))
    print("校园尺寸 %.1f × %.1f 单位 → %.1f × %.1f 米 (1 单位=%.2f 米)" % (
        size[0], size[1], size[0] * scale, size[1] * scale, scale))

    # ---- 1. 建筑 ----
    rows = []
    for ob in meshes:
        n = ob.name
        if not n.startswith("V4_B"):
            continue
        mn, mx = world_bbox(ob)
        cx, cy = (mn[0] + mx[0]) / 2, (mn[1] + mx[1]) / 2
        label = ""
        if n.startswith("V4_B") and "_" not in n[4:]:
            label = label_text("V5_LABEL_" + n.replace("V4_", ""))
        rows.append({
            "object": n,
            "label": label,
            "x_raw": round(cx, 2), "y_raw": round(cy, 2),
            "x_m": round(cx * scale, 2), "y_m": round(cy * scale, 2),
            "w_m": round((mx[0] - mn[0]) * scale, 2),
            "d_m": round((mx[1] - mn[1]) * scale, 2),
            "h_m": round((mx[2] - mn[2]) * scale, 2),
            "z_base_m": round(mn[2] * scale, 2),
        })
    rows.sort(key=lambda r: r["object"])
    with open(os.path.join(out, "buildings.csv"), "w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(rows)
    named = sum(1 for r in rows if r["label"])
    print("建筑导出 %d 栋，其中带标签文字 %d 栋" % (len(rows), named))

    # ---- 2. 道路 ----
    roads = []
    for ob in meshes:
        n = ob.name
        if not (n.startswith("V5_road") or n.startswith("V5_walk")):
            continue
        mn, mx = world_bbox(ob)
        roads.append({
            "object": n,
            "x_min_m": round(mn[0] * scale, 2), "x_max_m": round(mx[0] * scale, 2),
            "y_min_m": round(mn[1] * scale, 2), "y_max_m": round(mx[1] * scale, 2),
            "w_m": round((mx[0] - mn[0]) * scale, 2),
            "d_m": round((mx[1] - mn[1]) * scale, 2),
            "z_base_m": round(mn[2] * scale, 2),
        })
    with open(os.path.join(out, "roads.csv"), "w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=list(roads[0].keys()))
        w.writeheader()
        w.writerows(roads)
    print("道路/人行道导出 %d 个" % len(roads))

    # ---- 3. 顶视图渲染 ----
    scene = bpy.context.scene
    cam = bpy.data.objects.get("CAM_俯视")
    if cam is None:
        print("警告：未找到 CAM_俯视，跳过渲染")
    else:
        scene.camera = cam
        cam.data.type = "ORTHO"
        # 正交宽度覆盖整个校园最长边
        cam.data.ortho_scale = max(size[0], size[1]) * 1.05
        scene.render.resolution_x = RENDER_RES
        scene.render.resolution_y = RENDER_RES
        scene.render.resolution_percentage = 100
        scene.render.film_transparent = False
        scene.render.image_settings.file_format = "PNG"
        scene.render.filepath = os.path.join(out, "top_view.png")
        bpy.ops.render.render(write_still=True)
        print("顶视图已渲染:", scene.render.filepath)

    # ---- 4. 元数据 ----
    meta = {
        "source": bpy.data.filepath,
        "blender_version": bpy.app.version_string,
        "object_counts": {
            "mesh": len(meshes),
            "building": len(rows),
            "road": len(roads),
            "label": len([o for o in bpy.data.objects if o.type == "FONT"]),
        },
        "bbox_raw": {"min": [round(v, 2) for v in gmin], "max": [round(v, 2) for v in gmax]},
        "size_raw": [round(v, 2) for v in size],
        "scale_m_per_unit": scale,
        "size_m": [round(size[0] * scale, 2), round(size[1] * scale, 2), round(size[2] * scale, 2)],
        "axis_convention": "Blender X=东, Y=北, Z=高; 地平面坐标取 (x, y)",
        "render": {"camera": "CAM_俯视", "ortho_scale": max(size[0], size[1]) * 1.05,
                   "resolution": RENDER_RES},
        "note": "坐标单位换算依赖 SCALE 假设，须用东门或已知两点距离实测校核后再固定。",
    }
    with open(os.path.join(out, "meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)
    print("元数据已写出:", os.path.join(out, "meta.json"))
    print("完成。输出目录:", out)


if __name__ == "__main__":
    main()
