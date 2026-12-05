# -*- coding: utf-8 -*-
"""知识库历史文档时效性归档治理脚本。

设计原则（二维正交治理：visibility 管权限密级，status 管时效生命周期）：
1. 绝不将过期的公开/办公资料错误划入 CORE（核心数据），避免混淆密级语义或误触发 CoreDataGuard 拦截当期正常问答；
2. 将被 2026（及 2026-2027 学年）新版覆盖的旧版周期性资料、以及 2025 及以前已结束的一次性事务通知设为 status='ARCHIVED'（已归档）：
   - 保留原文件与已有 kb_chunk 切片留档，管理员在后台切换「已归档 / 全部（含归档）」可随时查阅或一键恢复；
   - 自动从游客/学生前台公开资料列表（/api/kb/public/documents）和 RAG 问答检索（selectReadyChunks）中隐藏，杜绝新旧版本冲突；
3. 严格保留以下虽带旧年份但现行有效或具纵向参考价值的资料为 status='READY'：
   - 现行有效的常青规章制度（如 2023 版奖助学金/勤工助学/申诉/违纪处分办法、2025 修订版综合素质测评办法、2017 授予学位基本要求）；
   - 历年纵向参考资料（如 2020/2021 年录取分数线、信息公开年度报告、学院科研概况、2025 报考指南、2025-2026 学年度校历）；
   - 所有 CORE（核心数据）保持 READY，确保 CoreDataGuard 拦截范围不变。

用法：
  python tools/archive_outdated.py --dry-run    # 仅预览归档与保留清单，不改库
  python tools/archive_outdated.py              # 自动备份并更新本地主业务库 campus-deepseek-test
"""
from __future__ import annotations

import argparse
import collections
import csv
import datetime
import os
import re
import shutil
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "tools"))
from assign_visibility import find_h2_jar, run_h2_script, run_h2_shell  # noqa: E402

# 标题最高年份 <= 2025 但仍属现行有效制度或重要纵向参考、必须保留 READY 的文件名（不含冗余副本）
KEEP_PRE2026_FILES = {
    "1.授予学位基本要求(2017).md",
    "2020年录取分数线.md",
    "2021年录取分数线.md",
    "6.信息公开年度报告（武汉文理学院2022-2023学年信息公开工作报告）.md",
    "2.学生奖助贷相关管理规定[武汉文理学院学生勤工助学管理条例]（2023）.md",
    "2.学生奖助贷相关管理规定[武汉文理学院学生校内助学金实施办法（试行）](2023).md",
    "2.学生奖助贷相关管理规定[武汉文理学院奖（助）学金管理办法](2023).md",
    "4.学生申诉办法（2023）.md",
    "3.学生奖励处罚办法[武汉文理学院学生违纪处分办法](2023).md",
    "学生综合素质测评办法（2025年修订版）.md",
    "武汉文理学院2025年报考指南.md",
    "武汉文理学院教育学院科研概况（2023—2025年）.md",
}

# 跨 2025-2026 学年、但已被 2026-2027-1 新学期同名通知覆盖或已结束的常规学期教务通知
SUPERSEDED_2025_2026_FILES = {
    "2025-2026-1学期公选课网上选课通知.md",
    "2025-2026-2学期公选课网上选课通知.md",
    "2025-2026-1学期大学体育网上选课通知.md",
    "2025-2026-2学期大学体育网上选课通知.md",
    "2025-2026-2学期公共选修课征集的通知.md",
    "2025-2026-2学期教材征订工作的通知.md",
    "2025-2026-1学期学生评教工作通知.md",
    "2025-2026-2学期学生评教通知.md",
    "关于做好2025—2026学年第一学期期末考试工作的通知.md",
    "关于做好2025—2026学年第二学期期末考试工作的通知.md",
    "武汉文理学院2025-2026-1重修工作通知.md",
    "武汉文理学院2025-2026-2学期重修工作通知.md",
    "关于组织开展2025-2026学年第二学期实验室开放项目申报工作的通知.md",
}


def classify_archive(row: dict[str, str]) -> tuple[bool, str]:
    """返回 (是否应归档, 原因说明)。"""
    fname = row["file_name"]
    vis = row.get("visibility") or "PUBLIC"

    # 核心数据保持 READY（不切片，供 CoreDataGuard 识别拦截）
    if vis == "CORE":
        return False, "核心数据保持拦截就绪"

    if fname in SUPERSEDED_2025_2026_FILES:
        return True, "2025-2026学年过期/已被2026-2027新学期覆盖的教务通知"

    years = re.findall(r"20\d{2}", fname)
    if not years:
        return False, "无特定年份常青资料"

    max_year = max(years)
    if max_year >= "2026":
        return False, f"当期或跨期有效资料({max_year})"

    if fname in KEEP_PRE2026_FILES:
        return False, f"常青制度或历年参考保留({max_year})"

    # 细分归档原因，便于输出清晰的治理报告
    if "招生章程" in fname or "专升本" in fname:
        return True, f"已被2026新版覆盖的招生章程/专升本资料({max_year})"
    if "收费" in fname or "学费" in fname:
        return True, f"已被2026学年收费目录覆盖的旧收费标准({max_year})"
    if "专业介绍" in fname or re.match(r"^2024\D", fname):
        return True, f"已被《2026年专业介绍》覆盖的旧版专业介绍({max_year})"
    if "录取" in fname:
        return True, f"往年已结束的录取批次查询({max_year})"
    if "违纪处分办法（2022" in fname or "2023—2025学年科研概况" in fname:
        return True, f"存在更新修订版或同内容副本({max_year})"
    return True, f"往年已结束的一次性事务通知/动态({max_year})"


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true", help="仅预览归档统计，不修改数据库")
    args = ap.parse_args()

    h2_jar = find_h2_jar()
    db_base = os.path.join(ROOT, "backend", "data", "campus-deepseek-test").replace("\\", "/")
    mv_file = db_base + ".mv.db"
    if not os.path.isfile(mv_file):
        raise SystemExit(f"数据库不存在: {mv_file}")

    with tempfile.TemporaryDirectory() as tmp:
        docs_csv = os.path.join(tmp, "docs.csv").replace("\\", "/")
        export_sql = (
            f"CALL CSVWRITE('{docs_csv}', "
            "'SELECT id, file_name, status, visibility, category, source_site, chunk_count FROM kb_document ORDER BY id', "
            "'charset=UTF-8');"
        )
        run_h2_shell(h2_jar, db_base, export_sql, readonly=True)
        with open(docs_csv, encoding="utf-8") as fh:
            docs = list(csv.DictReader(fh))

        to_archive = []
        kept_pre2026 = []
        reason_counts = collections.Counter()

        for d in docs:
            should_archive, reason = classify_archive(d)
            if should_archive:
                to_archive.append((int(d["id"]), d["visibility"], d["source_site"], d["file_name"], reason))
                reason_counts[reason] += 1
            else:
                years = re.findall(r"20\d{2}", d["file_name"])
                if years and max(years) <= "2025" and d.get("visibility") != "CORE":
                    kept_pre2026.append((int(d["id"]), d["visibility"], d["source_site"], d["file_name"], reason))

        print(f"总文档数: {len(docs)} 份")
        print(f"拟归档历史/被覆盖文档: {len(to_archive)} 份")
        print("按归档原因统计:")
        for r, c in reason_counts.most_common():
            print(f"  - {r}: {c} 份")

        print(f"\n保留为 READY 的 2025 及以前常青制度/历年参考文档 ({len(kept_pre2026)} 份):")
        for doc_id, vis, site, fname, reason in kept_pre2026:
            print(f"  + [id={doc_id}][{vis}] {site} | {fname} ({reason})")

        if args.dry_run:
            return

        ts = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
        backup_dir = os.path.join(ROOT, "backend", "data", f"backup-archive-{ts}")
        os.makedirs(backup_dir, exist_ok=True)
        shutil.copy2(mv_file, os.path.join(backup_dir, os.path.basename(mv_file)))
        print(f"\n已备份数据库至: {backup_dir}")

        archive_ids = [str(item[0]) for item in to_archive]
        sql_lines = [
            "UPDATE kb_document SET status = 'READY' WHERE status = 'ARCHIVED';",
        ]
        if archive_ids:
            id_list = ", ".join(archive_ids)
            sql_lines.append(
                f"UPDATE kb_document SET status = 'ARCHIVED', error_msg = NULL WHERE id IN ({id_list});"
            )

        script_file = os.path.join(tmp, "archive.sql")
        with open(script_file, "w", encoding="utf-8") as fh:
            fh.write("\n".join(sql_lines) + "\n")
        run_h2_script(h2_jar, db_base, script_file)

        verify_sql = (
            "SELECT status, visibility, COUNT(*) AS docs, SUM(chunk_count) AS chunks "
            "FROM kb_document GROUP BY status, visibility ORDER BY status, visibility;"
        )
        print("\n--- 归档后数据库状态分布 ---")
        print(run_h2_shell(h2_jar, db_base, verify_sql, readonly=True).strip())


if __name__ == "__main__":
    main()
