#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 H2 导出的 CSV 转成 MySQL INSERT 语句。

- file_path 里的 Windows 路径重写为容器内 /app/data/uploads/<basename>
- 保留原 id，保证外键关系
- 输出 single-transaction 脚本
"""
import csv
import os
import sys
from datetime import datetime

SRC = os.path.join(os.environ.get("TEMP", "/tmp"), "h2exp")
OUT = os.path.join(os.environ.get("TEMP", "/tmp"), "import_mysql.sql")

# 表顺序：先父表后子表
TABLES = [
    "sys_user",
    "kb_knowledge_base",
    "kb_document",
    "kb_chunk",
    "chat_session",
    "chat_message",
    "ticket",
    "ticket_record",
    "account_audit",
]

# 容器内上传目录
UPLOAD_PREFIX = "/app/data/uploads/"


def esc(val):
    """MySQL 字符串转义，None -> NULL。"""
    if val is None:
        return "NULL"
    val = str(val)
    if val == "":
        return "NULL" if val == "" else "''"
    out = []
    for ch in val:
        if ch == "\\":
            out.append("\\\\")
        elif ch == "'":
            out.append("\\'")
        elif ch == '"':
            out.append('\\"')
        elif ch == "\n":
            out.append("\\n")
        elif ch == "\r":
            out.append("\\r")
        elif ch == "\t":
            out.append("\\t")
        elif ch == "\x00":
            out.append("\\0")
        else:
            out.append(ch)
    return "'" + "".join(out) + "'"


def norm_datetime(val):
    """H2 输出 2026-10-22 00:29:08.955879 -> 2026-10-22 00:29:08.9558（MySQL 最多 6 位）"""
    if not val:
        return None
    val = str(val).strip()
    if not val or val.upper() == "NULL":
        return None
    if "." in val:
        base, frac = val.split(".", 1)
        frac = "".join(c for c in frac if c.isdigit())
        return f"{base}.{(frac + '000000')[:6]}"
    return val


def rewrite_path(path):
    if not path:
        return None
    name = str(path).replace("\\", "/").split("/")[-1]
    if not name:
        return None
    return UPLOAD_PREFIX + name


def main():
    lines = [
        "-- 由 H2 CSV 导出的数据",
        "SET NAMES utf8mb4;",
        "SET FOREIGN_KEY_CHECKS=0;",
        "START TRANSACTION;",
        "",
    ]
    counts = {}

    for table in TABLES:
        path = os.path.join(SRC, table + ".csv")
        if not os.path.exists(path):
            print(f"skip {table}: no csv", file=sys.stderr)
            continue
        with open(path, newline="", encoding="utf-8") as f:
            rows = list(csv.DictReader(f))
        if not rows:
            continue

        lines.append(f"-- {table}: {len(rows)} rows")
        cols = list(rows[0].keys())
        # 去掉 Excel/H2 可能带出的空列名
        cols = [c for c in cols if c]

        for row in rows:
            vals = []
            for c in cols:
                v = row.get(c)
                if v is not None and str(v).strip().upper() == "NULL":
                    v = None
                if c == "file_path":
                    v = rewrite_path(v)
                elif c in ("create_time", "update_time", "upload_time",
                           "expires_at", "assign_time", "finish_time", "deadline"):
                    v = norm_datetime(v)
                elif v is not None and str(v).strip() == "":
                    v = None
                vals.append(esc(v))
            lines.append(f"INSERT INTO `{table}` ({', '.join('`'+c+'`' for c in cols)}) VALUES ({', '.join(vals)});")
        counts[table] = len(rows)
        lines.append("")

    lines += [
        "COMMIT;",
        "SET FOREIGN_KEY_CHECKS=1;",
        "",
    ]
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))

    print(f"written: {OUT}")
    for t, c in counts.items():
        print(f"  {t:22s} {c:5d} rows")
    print(f"total size: {os.path.getsize(OUT)} bytes")


if __name__ == "__main__":
    main()
