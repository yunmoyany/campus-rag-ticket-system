# -*- coding: utf-8 -*-
"""
从 campus GLB 生成校园平面图（逐三角面栅格化版）。

不依赖 Blender：解析 glTF 场景图 → 世界矩阵 → 顶点投影 X-Z → 按材质分层填充三角面
→ 掩膜边缘检测得到建筑轮廓 → 输出 PNG。

要点：
  · 剔除 V5_建筑标签（42 个标签网格占 33 万面，不参与绘制）
  · 按材质配色：草地 / 广场铺装 / 人行道 / 沥青 / 跑道 / 建筑
  · 2 倍超采样后降采样，边缘平滑
  · 标签自动避让 + 白色描边
  · 含标题块、图例、比例尺、说明

用法：
  python tools/render_plan_from_glb.py [glb路径] [--w 3000]
输出：data/校园地图/plan_v5/campus_plan.png、plan_meta.json
"""
import json
import os
import struct
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont, ImageChops

GLB = r"E:/Aqq微信下载/qq下载/wuhan_wenli_campus_v5.glb"
ARGS = list(sys.argv[1:])
if ARGS and ARGS[0].lower().endswith(".glb"):
    GLB = ARGS.pop(0)
W_OUT = 3000
if "--w" in ARGS:
    W_OUT = int(ARGS[ARGS.index("--w") + 1])

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                   "data", "校园地图", "plan_v5")
SS = 2
PAD = 100

PAPER = "#FBFAF6"
C_GRASS = "#DCE9C7"
C_PLAZA = "#EEE8DA"
C_WALK = "#EDE9DD"
C_ROAD = "#C8C3B4"
C_TRACK = "#D8A48E"
C_FIELD = "#C6DB9F"
C_BLD = "#E0DACC"
C_GLASS = "#C6CDC4"
C_OUTLINE = "#7D796D"
C_STAND = {"MAT_看台_红": "#C9A79F", "MAT_看台_蓝": "#A8B6C9", "MAT_看台_黄": "#D6C99A"}
TXT = "#33332F"
TXT2 = "#6B6B64"

LAYER = {
    "V5_草地": 1,
    "MAT_足球场草": 2,
    "MAT_广场铺装": 3, "MAT_石材": 3, "MAT_路缘石": 3,
    "V5_人行道": 4,
    "V5_沥青": 5,
    "MAT_看台_红": 6, "MAT_看台_蓝": 6, "MAT_看台_黄": 6,
    "MAT_塑胶跑道": 7,
    "V4_屋面": 8, "V4_屋面_深灰": 8, "V4_教学浅灰": 8, "V4_宿舍暖白": 8,
    "V4_综合楼": 8, "V4_公共建筑": 8, "V4_附属": 8, "V4_檐口": 8, "MAT_女儿墙": 8,
    "V4_窗玻璃": 9, "MAT_玻璃": 9,
    "MAT_金属": 10, "MAT_围网": 10,
    "V5_树冠": 11,
}
STAND_DX = -17.0        # 看台整体西移，避免压在跑道西直道上（模型原始位置有重叠）
STADIUM_DZ = 12.0       # 整个运动场南移，避免顶端顶住北侧道路与 B02（显示修正，可置 0）


def offset_of(name, mat):
    """运动场整体位移：看台西移 + 跑道/内场/看台一起南移。"""
    dx = dz = 0.0
    is_stand = "看台" in (name or "")
    if is_stand:
        dx += STAND_DX
    if is_stand or mat in (TRACK_MAT, "MAT_足球场草"):
        dz += STADIUM_DZ
    return dx, dz
TRACK_MAT = "MAT_塑胶跑道"
NO_OUTLINE = {"MAT_看台_红", "MAT_看台_蓝", "MAT_看台_黄"}
SKIP = {"V5_建筑标签", "V5_平面图参考", "MAT_外围地表", "MAT_场外影像", "V5_树干", "MAT_白线"}


def load_glb(path):
    f = open(path, "rb")
    magic, _, _ = struct.unpack("<III", f.read(12))
    assert magic == 0x46546C67, "不是 GLB"
    jlen, _ = struct.unpack("<II", f.read(8))
    js = json.loads(f.read(jlen).decode("utf-8"))
    blen, _ = struct.unpack("<II", f.read(8))
    return js, f.read(blen)


def mat_identity():
    return [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]


def mat_mul(a, b):
    r = [0.0] * 16
    for c in range(4):
        for row in range(4):
            r[c * 4 + row] = sum(a[k * 4 + row] * b[c * 4 + k] for k in range(4))
    return r


def node_matrix(nd):
    if "matrix" in nd:
        return list(nd["matrix"])
    t = nd.get("translation", [0, 0, 0])
    x, y, z, w = nd.get("rotation", [0, 0, 0, 1])
    sc = nd.get("scale", [1, 1, 1])
    m = [1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w), 0,
         2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w), 0,
         2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y), 0,
         0, 0, 0, 1]
    for c in range(3):
        for row in range(3):
            m[c * 4 + row] *= sc[c]
    m[12], m[13], m[14] = t[0], t[1], t[2]
    return m


CTYPE = {5120: ("b", 1), 5121: ("B", 1), 5122: ("h", 2), 5123: ("H", 2), 5125: ("I", 4), 5126: ("f", 4)}
NCOMP = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}


def _acc(js, bin_, idx):
    ac = js["accessors"][idx]
    bv = js["bufferViews"][ac["bufferView"]]
    fmt, size = CTYPE[ac["componentType"]]
    n = NCOMP[ac["type"]]
    base = bv.get("byteOffset", 0) + ac.get("byteOffset", 0)
    stride = bv.get("byteStride") or n * size
    return ac, base, fmt, n, stride


def read_vec3(js, bin_, idx):
    ac, base, fmt, n, stride = _acc(js, bin_, idx)
    if stride == n * 4:
        flat = struct.unpack_from("<" + fmt * (n * ac["count"]), bin_, base)
        return [flat[i:i + n] for i in range(0, len(flat), n)]
    return [struct.unpack_from("<" + fmt * n, bin_, base + i * stride) for i in range(ac["count"])]


def read_idx(js, bin_, idx):
    ac, base, fmt, n, stride = _acc(js, bin_, idx)
    if stride == n[1] if False else True:
        try:
            return list(struct.unpack_from("<" + fmt * ac["count"], bin_, base))
        except Exception:
            return [struct.unpack_from("<" + fmt, bin_, base + i * stride)[0] for i in range(ac["count"])]


def main():
    js, bin_ = load_glb(GLB)
    os.makedirs(OUT, exist_ok=True)
    mats = [m.get("name", "?") for m in js["materials"]]
    nodes = js["nodes"]
    scene = js["scenes"][js.get("scene", 0)]

    world, stack = {}, [(i, mat_identity()) for i in scene.get("nodes", [])]
    while stack:
        ni, pm = stack.pop()
        m = mat_mul(pm, node_matrix(nodes[ni]))
        world[ni] = m
        for ch in nodes[ni].get("children", []):
            stack.append((ch, m))

    prims, anchors = [], {}
    for ni, m in world.items():
        nd = nodes[ni]
        name = nd.get("name", "")
        if "mesh" not in nd:
            continue
        if name.startswith("V5_LABEL_B"):
            ac = js["accessors"][js["meshes"][nd["mesh"]]["primitives"][0]["attributes"]["POSITION"]]
            if "min" in ac:
                cx = (ac["min"][0] + ac["max"][0]) / 2
                cz = (ac["min"][2] + ac["max"][2]) / 2
                wy = (ac["min"][1] + ac["max"][1]) / 2
                wx = m[0] * cx + m[4] * wy + m[8] * cz + m[12]
                wz = m[2] * cx + m[6] * wy + m[10] * cz + m[14]
                anchors[name.replace("V5_LABEL_", "")] = (wx, wz)
            continue
        for pr in js["meshes"][nd["mesh"]].get("primitives", []):
            mi = pr.get("material")
            mname = mats[mi] if mi is not None else "(none)"
            if mname in SKIP:
                continue
            layer = LAYER.get(mname)
            if layer is None:
                continue
            prims.append({"name": name, "mat": mname, "layer": layer, "mm": m,
                          "pos": pr["attributes"]["POSITION"], "idx": pr.get("indices")})

    # 定标：只看建筑
    xs, zs = [], []
    for p in prims:
        if not p["name"].startswith("V4_B") or p["layer"] not in (8, 9):
            continue
        ac = js["accessors"][p["pos"]]
        if "min" not in ac:
            continue
        mm = p["mm"]
        for cx in (ac["min"][0], ac["max"][0]):
            for cz in (ac["min"][2], ac["max"][2]):
                xs.append(mm[0] * cx + mm[8] * cz + mm[12])
                zs.append(mm[2] * cx + mm[10] * cz + mm[14])
    pad_world = 60
    x0, x1 = min(xs) - pad_world, max(xs) + pad_world
    z0, z1 = min(zs) - pad_world, max(zs) + pad_world
    s = (W_OUT - 2 * PAD) / max(x1 - x0, 1e-6)
    if (z1 - z0) * s > (W_OUT - 2 * PAD) * 1.35:
        s = (W_OUT - 2 * PAD) * 1.35 / (z1 - z0)
    FOOT = 176
    MAP_H = int((z1 - z0) * s)
    H_OUT = PAD + MAP_H + PAD + FOOT
    print("建筑范围 %.0f×%.0f 单位 → 画布 %d×%d，px/单位 %.3f" % (x1 - x0, z1 - z0, W_OUT, H_OUT, s))

    img = Image.new("RGB", (W_OUT * SS, H_OUT * SS), PAPER)
    dr = ImageDraw.Draw(img)
    mask = Image.new("L", img.size, 0)
    dm = ImageDraw.Draw(mask)

    tx = lambda x: (PAD + (x - x0) * s) * SS
    tz = lambda z: (PAD + (z - z0) * s) * SS

    def color_of(mname, layer):
        return {1: C_GRASS, 2: C_FIELD, 3: C_PLAZA, 4: C_WALK, 5: C_ROAD,
                7: C_TRACK, 8: C_BLD, 9: C_GLASS, 10: C_WALK}.get(
            layer, C_STAND.get(mname, C_BLD) if layer == 6 else None)

    drawn = 0
    TRACK_BOX = []
    for p in sorted(prims, key=lambda q: q["layer"]):
        mm = p["mm"]
        verts = read_vec3(js, bin_, p["pos"])
        if p["idx"] is not None:
            idx = read_idx(js, bin_, p["idx"])
        else:
            idx = list(range(len(verts)))
        dxw, dzw = offset_of(p["name"], p["mat"])
        pts = [(tx(mm[0] * v[0] + mm[4] * v[1] + mm[8] * v[2] + mm[12] + dxw),
                tz(mm[2] * v[0] + mm[6] * v[1] + mm[10] * v[2] + mm[14] + dzw)) for v in verts]
        if p["mat"] == TRACK_MAT:
            tdx, tdz = offset_of(p["name"], p["mat"])
            wx = [mm[0] * v[0] + mm[4] * v[1] + mm[8] * v[2] + mm[12] + tdx for v in verts]
            wz = [mm[2] * v[0] + mm[6] * v[1] + mm[10] * v[2] + mm[14] + tdz for v in verts]
            TRACK_BOX.extend([(min(wx), min(wz)), (max(wx), max(wz))])
            drawn += 1
            continue
        fill = color_of(p["mat"], p["layer"])
        if fill:
            for i in range(0, len(idx) - 2, 3):
                try:
                    dr.polygon([pts[idx[i]], pts[idx[i + 1]], pts[idx[i + 2]]], fill=fill)
                except Exception:
                    pass
        if p["layer"] in (8, 9) and p["mat"] not in NO_OUTLINE:
            for i in range(0, len(idx) - 2, 3):
                try:
                    dm.polygon([pts[idx[i]], pts[idx[i + 1]], pts[idx[i + 2]]], fill=255)
                except Exception:
                    pass
        drawn += 1
    print("绘制图元 %d 个" % drawn)

    if TRACK_BOX:
        xs_ = [q[0] for q in TRACK_BOX]
        zs_ = [q[1] for q in TRACK_BOX]
        cx, cz = (min(xs_) + max(xs_)) / 2, (min(zs_) + max(zs_)) / 2
        hw = (max(xs_) - min(xs_)) / 2
        hl = (max(zs_) - min(zs_)) / 2
        band = 9.0
        r = hw - band
        straight = hl - hw
        X = lambda x: tx(x)
        Y = lambda z: tz(z)
        wpx = max(2, int(band * s * SS))
        for zc in (cz - straight, cz + straight):
            dr.ellipse([X(cx - hw), Y(zc - hw), X(cx + hw), Y(zc + hw)], fill=C_TRACK)
        dr.rectangle([X(cx - hw), Y(cz - straight), X(cx + hw), Y(cz + straight)], fill=C_TRACK)
        for zc in (cz - straight, cz + straight):
            dr.ellipse([X(cx - r), Y(zc - r), X(cx + r), Y(zc + r)], fill=C_FIELD)
        dr.rectangle([X(cx - r), Y(cz - straight), X(cx + r), Y(cz + straight)], fill=C_FIELD)

    # 先用建筑色铺满掩膜，避免细长构件被侵蚀成黑色块
    img.paste(Image.new("RGB", img.size, C_BLD), (0, 0), mask)
    er = mask.filter(ImageFilter.MinFilter(5))
    edge = ImageChops.subtract(mask, er).filter(ImageFilter.MaxFilter(5))
    img.paste(Image.new("RGB", img.size, C_OUTLINE), (0, 0), edge)

    # 树：用树冠图元的中心点
    for p in prims:
        if p["layer"] != 11:
            continue
        mm = p["mm"]
        ac = js["accessors"][p["pos"]]
        if "min" not in ac:
            continue
        cx = (ac["min"][0] + ac["max"][0]) / 2
        cz = (ac["min"][2] + ac["max"][2]) / 2
        x = tx(mm[0] * cx + mm[8] * cz + mm[12])
        y = tz(mm[2] * cx + mm[10] * cz + mm[14])
        dr.ellipse([x - 2.4 * SS, y - 2.4 * SS, x + 2.4 * SS, y + 2.4 * SS], fill="#B7C89E")

    img = img.resize((W_OUT, H_OUT), Image.LANCZOS)
    dr = ImageDraw.Draw(img)

    def font(sz, bold=False):
        cands = ([r"C:/Windows/Fonts/msyhbd.ttc"] if bold else []) + \
                [r"C:/Windows/Fonts/msyh.ttc", r"C:/Windows/Fonts/simhei.ttf"]
        for p in cands:
            try:
                return ImageFont.truetype(p, sz)
            except Exception:
                pass
        return ImageFont.load_default()

    f_title, f_sub, f_lab, f_leg = font(40, True), font(20), font(19), font(18)

    placed = []
    for tag, (wx, wz) in sorted(anchors.items()):
        x = PAD + (wx - x0) * s
        y = PAD + (wz - z0) * s
        x = min(max(x, PAD * 0.6), W_OUT - PAD * 0.6)
        y = min(max(y, PAD * 0.9), H_OUT - PAD * 0.9)
        for _ in range(10):
            if all(abs(x - px) > 40 or abs(y - py) > 18 for px, py in placed):
                break
            y += 14
        placed.append((x, y))
        dr.text((x, y), tag, font=f_lab, fill=TXT, anchor="mm", stroke_width=3, stroke_fill=PAPER)

    dr.text((PAD, 32), "武汉文理学院校园平面图", font=f_title, fill=TXT)
    dr.text((PAD, 84), "由 v5 三维模型几何投影生成 · 校区范围约 %.0f × %.0f 米 · 2026-11-20"
            % (W_OUT and (x1 - x0 - 2 * pad_world), (z1 - z0 - 2 * pad_world)), font=f_sub, fill=TXT2)

    fy = PAD + MAP_H + 34
    dr.line([PAD, fy - 16, W_OUT - PAD, fy - 16], fill="#E3E0D6", width=1)

    lg = [("建筑", C_BLD), ("车行道", C_ROAD), ("人行道", C_WALK),
          ("广场铺装", C_PLAZA), ("绿地", C_GRASS), ("运动场", C_TRACK)]
    cell = 168
    lx = W_OUT - PAD - cell * 3
    for i, (nm, col) in enumerate(lg):
        cxx = lx + (i % 3) * cell
        cyy = fy + 54 + (i // 3) * 34
        dr.rectangle([cxx, cyy, cxx + 30, cyy + 16], fill=col, outline=C_OUTLINE)
        dr.text((cxx + 40, cyy + 8), nm, font=f_leg, fill=TXT2, anchor="lm")

    bar = 100 * s
    bx, by = PAD + 8, fy + 44
    dr.line([bx, by, bx + bar, by], fill=TXT, width=4)
    for xx in (bx, bx + bar):
        dr.line([xx, by - 7, xx, by + 7], fill=TXT, width=3)
    dr.text((bx + bar / 2, by - 16), "100 米", font=f_leg, fill=TXT, anchor="ms")

    dr.text((PAD + 8, fy + 82), "楼栋编号为模型对象名（B01–B42），非建筑名称。", font=f_leg, fill=TXT2)
    dr.text((PAD + 8, fy + 110), "北向未校准；比例按 1 单位 = 1 米估算，须用实测距离校核。", font=f_leg, fill=TXT2)
    dr.text((PAD + 8, fy + 138), "图形由 v5 三维模型几何投影生成，模型更新后重新运行脚本即可同步。", font=f_leg, fill=TXT2)

    png = os.path.join(OUT, "campus_plan.png")
    img.save(png)
    print("PNG:", png, img.size)

    json.dump({
        "source_glb": GLB,
        "size_px": [W_OUT, H_OUT],
        "extent_units": {"x": [round(x0, 1), round(x1, 1)], "z": [round(z0, 1), round(z1, 1)]},
        "extent_m_est": {"x": round(x1 - x0, 1), "z": round(z1 - z0, 1)},
        "px_per_unit": round(s, 4),
        "anchors": {k: [round(v[0], 1), round(v[1], 1)] for k, v in anchors.items()},
        "caveats": ["楼栋编号非建筑名", "北向未校准", "1 单位=1 米为估算", "已剔除建筑标签网格"],
    }, open(os.path.join(OUT, "plan_meta.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    print("完成")


if __name__ == "__main__":
    main()
