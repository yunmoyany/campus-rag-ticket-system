# -*- coding: utf-8 -*-
"""本地 H2 知识库三级数据分级与核心数据去切片处理脚本。

处理策略（与后端 DataLevel / KnowledgeService 一致）：
1. PUBLIC（公开）：保留切片与向量，游客、学生、管理员均可检索问答；
2. OFFICE（办公信息）：保留切片与向量，仅登录用户（学生/管理员）可检索问答；
3. CORE（核心数据）：物理删除 kb_chunk 中对应切片与向量（chunk_count=0, embedding_signature=NULL），
   仅保留原件供管理员在资料管理页自行查阅；前台提问命中核心数据时由 CoreDataGuard 拦截并引导工单。

同时向本地库补充 4 份明确标注「模拟脱敏样例」的典型核心数据文档（不切片），便于演示与验收。

用法：
  python tools/assign_visibility.py --dry-run    # 仅预览分级统计，不改库
  python tools/assign_visibility.py              # 备份并更新本地 campus-deepseek-test 与 campus-demo
"""
from __future__ import annotations

import argparse
import collections
import csv
import datetime
import glob
import os
import re
import shutil
import subprocess
import sys
import tempfile
import uuid

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "tools"))
from import_articles import visibility_of  # noqa: E402

DECISION_CSV = os.path.join(ROOT, "data", "整理", "5-入库决策.csv")
HEADER_RE = re.compile(r"原栏目：(.+?)\s*/\s*站点：(\S+)")

# 4 份明确标注「模拟脱敏样例」的典型核心数据文档（仅存原件，不切片，供管理员查原文 + 触发 CoreDataGuard）
CORE_SAMPLES = [
    {
        "file_name": "2026学年学生期末成绩汇总与学籍预警名单（核心样例）.md",
        "site": "教务处",
        "category": "ACADEMIC",
        "content": (
            "# 2026学年学生期末成绩汇总与学籍预警名单（核心样例）\n\n"
            "发布：2026-11-22 / 数据分级：核心数据（CORE） / 说明：本文件为系统演示用模拟脱敏样例\n"
            "原栏目：学籍成绩台账 / 站点：教务处\n\n"
            "## 一、数据密级说明\n"
            "本台账包含学生学号、脱敏姓名、绩点及学籍预警状态，属于学校核心数据（CORE）。"
            "按数据分级管理规定，本资料不进入智能问答切片与向量检索库，仅由教务处管理员在后台资料管理中查阅核对；"
            "学生如需查询个人成绩明细或学籍预警核实，须提交人工工单并完成身份核验后由教务处回复。\n\n"
            "## 二、模拟脱敏台账摘录\n"
            "| 学号（脱敏） | 姓名（脱敏） | 学院 | 专业 | 平均学分绩点 | 预警级别 |\n"
            "|---|---|---|---|---|---|\n"
            "| 2024****0108 | 张*明 | 人工智能学院 | 软件工程 | 1.62 | 黄色预警 |\n"
            "| 2024****0215 | 李*华 | 商学院 | 财务管理 | 1.35 | 橙色预警 |\n"
            "| 2023****0342 | 王*磊 | 外国语学院 | 英语 | 3.84 | 正常（成绩排名前5%） |\n"
            "| 2023****0419 | 陈*婷 | 医学院 | 护理学 | 1.48 | 黄色预警 |\n\n"
            "## 三、核实与出口\n"
            "受理部门：教务处学籍科（行政楼 204）。对外答复唯一合法出口：校园工单系统人工核实回复。\n"
        ),
    },
    {
        "file_name": "2026年教职工季度考勤与薪酬绩效核定表（核心样例）.md",
        "site": "人事处",
        "category": "RULE",
        "content": (
            "# 2026年教职工季度考勤与薪酬绩效核定表（核心样例）\n\n"
            "发布：2026-11-22 / 数据分级：核心数据（CORE） / 说明：本文件为系统演示用模拟脱敏样例\n"
            "原栏目：人事薪酬台账 / 站点：人事处\n\n"
            "## 一、数据密级说明\n"
            "本核定表涉及教职工工号、考勤系数、岗位津贴与绩效核定金额，属于核心数据（CORE），"
            "不参与问答切片与自动检索，仅限人事处管理员在资料管理后台查阅原文。\n\n"
            "## 二、模拟脱敏核定摘录\n"
            "| 工号（脱敏） | 姓名（脱敏） | 所属部门 | 出勤率 | 季度考勤系数 | 绩效档次 |\n"
            "|---|---|---|---|---|---|\n"
            "| T2019**01 | 周*师 | 教务处 | 100% | 1.15 | 优秀（A档） |\n"
            "| T2021**14 | 吴*芳 | 人工智能学院 | 98.5% | 1.05 | 良好（B档） |\n"
            "| T2022**27 | 郑*强 | 财务处 | 96.0% | 1.00 | 合格（C档） |\n\n"
            "## 三、核实与出口\n"
            "教职工对个人考勤系数或薪酬核定有异议，请通过工单系统提交核查申请，由人事处核实后定向反馈。\n"
        ),
    },
    {
        "file_name": "2026学年国家助学金与困难生资助实名名单（核心样例）.md",
        "site": "学工在线",
        "category": "NOTICE",
        "content": (
            "# 2026学年国家助学金与困难生资助实名名单（核心样例）\n\n"
            "发布：2026-11-22 / 数据分级：核心数据（CORE） / 说明：本文件为系统演示用模拟脱敏样例\n"
            "原栏目：资助名单台账 / 站点：学工在线\n\n"
            "## 一、数据密级说明\n"
            "本名单涉及家庭经济困难学生认定等级、身份证号（脱敏）及助学金发放档次，属于学生个人隐私与核心数据（CORE）。"
            "系统严格禁止对该文件进行切片与公开检索，仅保留原件供学生资助管理中心管理员核查。\n\n"
            "## 二、模拟脱敏名单摘录\n"
            "| 学号（脱敏） | 姓名（脱敏） | 身份证号（脱敏） | 困难认定等级 | 资助标准 |\n"
            "|---|---|---|---|---|\n"
            "| 2025****1102 | 刘*阳 | 4201**********1234 | 特别困难 | 一等助学金 |\n"
            "| 2024****0821 | 赵*雪 | 4206**********5678 | 比较困难 | 二等助学金 |\n"
            "| 2023****0539 | 孙*宇 | 4210**********9012 | 一般困难 | 三等助学金 |\n\n"
            "## 三、核实与出口\n"
            "资助名单查询、银行卡号核对或异议申诉，请通过校园工单系统提交，由学工处资助中心人工核验办理。\n"
        ),
    },
    {
        "file_name": "武汉文理学院在编教职工编制与岗位聘任名册（核心样例）.md",
        "site": "人事处",
        "category": "PROFILE",
        "content": (
            "# 武汉文理学院在编教职工编制与岗位聘任名册（核心样例）\n\n"
            "发布：2026-11-22 / 数据分级：核心数据（CORE） / 说明：本文件为系统演示用模拟脱敏样例\n"
            "原栏目：编制与岗位名册 / 站点：人事处\n\n"
            "## 一、数据密级说明\n"
            "本名册记录学校各二级学院及职能部门的人员编制核定数、在岗聘任岗位等级与聘期信息，属于核心数据（CORE）。"
            "不进入 RAG 切片与检索索引，仅限管理员在后台查阅原件。\n\n"
            "## 二、模拟脱敏名册摘录\n"
            "| 部门/学院 | 核定编制数 | 在编在岗 | 专业技术岗 | 管理岗 | 备注 |\n"
            "|---|---|---|---|---|---|\n"
            "| 人工智能学院 | 48 | 45 | 41 | 4 | 含新引进博士 3 名 |\n"
            "| 教务处 | 22 | 21 | 6 | 15 | 行政编制核定 |\n"
            "| 财务处 | 14 | 14 | 10 | 4 | 满编运行 |\n\n"
            "## 三、核实与出口\n"
            "编制核定与岗位聘任证明开具，请通过工单系统向人事处发起人工审核。\n"
        ),
    },
]

DEMO_OFFICE_FILES = {
    "【武汉文理学院·公开资料】选课与教学安排.txt",
    "【武汉文理学院·公开资料】学工与日常管理.txt",
    "【武汉文理学院·公开资料】宿舍与后勤.txt",
    "【武汉文理学院·公开资料】网络与信息化.txt",
}


def find_h2_jar() -> str:
    m2 = os.path.join(os.path.expanduser("~"), ".m2", "repository", "com", "h2database", "h2")
    jars = [
        p for p in glob.glob(os.path.join(m2, "**", "h2-*.jar"), recursive=True)
        if not p.endswith(("sources.jar", "javadoc.jar"))
    ]
    if not jars:
        raise SystemExit("未在 ~/.m2/repository 找到 H2 jar，请先构建后端")
    return sorted(jars)[-1]


def load_csv_col_map() -> dict[tuple[str, str], str]:
    col_map: dict[tuple[str, str], str] = {}
    if not os.path.isfile(DECISION_CSV):
        return col_map
    with open(DECISION_CSV, encoding="utf-8-sig") as fh:
        for row in csv.DictReader(fh):
            site = (row.get("站点") or "").strip()
            title = (row.get("标题") or "").strip()
            col = (row.get("原栏目") or "").strip()
            if site and title and col:
                col_map[(site, title)] = col
    return col_map


def read_col_from_file(file_path: str) -> str:
    if not file_path:
        return ""
    candidates = [file_path]
    if not os.path.isabs(file_path):
        candidates.append(os.path.join(ROOT, "backend", file_path))
        candidates.append(os.path.join(ROOT, file_path))
    for path in candidates:
        if os.path.isfile(path):
            try:
                with open(path, encoding="utf-8", errors="ignore") as fh:
                    head = fh.read(1200)
                m = HEADER_RE.search(head)
                if m:
                    return m.group(1).strip()
            except OSError:
                return ""
    return ""


def sql_escape(s: str) -> str:
    return s.replace("'", "''")


def run_h2_shell(h2_jar: str, db_base: str, sql: str, readonly: bool = False) -> str:
    url = f"jdbc:h2:file:{db_base};MODE=MySQL;DATABASE_TO_LOWER=TRUE"
    if readonly:
        url += ";ACCESS_MODE_DATA=r"
    cmd = ["java", "-cp", h2_jar, "org.h2.tools.Shell", "-url", url, "-user", "sa", "-sql", sql]
    res = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if res.returncode != 0:
        raise RuntimeError(f"H2 Shell 执行失败:\n{res.stdout}\n{res.stderr}")
    return res.stdout


def run_h2_script(h2_jar: str, db_base: str, script_path: str) -> None:
    url = f"jdbc:h2:file:{db_base};MODE=MySQL;DATABASE_TO_LOWER=TRUE"
    cmd = [
        "java", "-cp", h2_jar, "org.h2.tools.RunScript",
        "-url", url, "-user", "sa", "-script", script_path,
    ]
    res = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if res.returncode != 0:
        raise RuntimeError(f"H2 RunScript 执行失败:\n{res.stdout}\n{res.stderr}")


def process_db(
    h2_jar: str,
    name: str,
    db_base: str,
    upload_dir: str,
    col_map: dict[tuple[str, str], str],
    is_demo: bool,
    dry_run: bool,
) -> None:
    mv_file = db_base + ".mv.db"
    if not os.path.isfile(mv_file):
        print(f"[跳过] 数据库不存在: {mv_file}")
        return

    with tempfile.TemporaryDirectory() as tmp:
        docs_csv = os.path.join(tmp, "docs.csv").replace("\\", "/")
        cats_csv = os.path.join(tmp, "cats.csv").replace("\\", "/")
        kbs_csv = os.path.join(tmp, "kbs.csv").replace("\\", "/")
        export_sql = (
            f"CALL CSVWRITE('{docs_csv}', 'SELECT id, kb_id, file_name, file_path, visibility, category, source_site, chunk_count FROM kb_document ORDER BY id', 'charset=UTF-8');"
            f"CALL CSVWRITE('{kbs_csv}', 'SELECT id FROM kb_knowledge_base ORDER BY id LIMIT 1', 'charset=UTF-8');"
        )
        run_h2_shell(h2_jar, db_base, export_sql, readonly=True)

        with open(docs_csv, encoding="utf-8") as fh:
            docs = list(csv.DictReader(fh))
        cat_id_by_code = {}
        try:
            run_h2_shell(
                h2_jar,
                db_base,
                f"CALL CSVWRITE('{cats_csv}', 'SELECT id, code FROM kb_category', 'charset=UTF-8');",
                readonly=True,
            )
            if os.path.isfile(cats_csv):
                with open(cats_csv, encoding="utf-8") as fh:
                    for row in csv.DictReader(fh):
                        if row.get("code"):
                            cat_id_by_code[row["code"]] = int(row["id"])
        except RuntimeError:
            pass
        with open(kbs_csv, encoding="utf-8") as fh:
            kb_rows = list(csv.DictReader(fh))
        kb_id = int(kb_rows[0]["id"]) if kb_rows else 1

        existing_names = {d["file_name"] for d in docs}
        stats = collections.Counter()
        core_list, office_list = [], []
        sql_lines = []

        for d in docs:
            doc_id = int(d["id"])
            fname = d["file_name"]
            site = (d.get("source_site") or "").strip()
            stem = re.sub(r"\.(md|txt|pdf|docx?)$", "", fname, flags=re.I)

            if is_demo:
                if fname in {s["file_name"] for s in CORE_SAMPLES}:
                    target = "CORE"
                elif fname in DEMO_OFFICE_FILES:
                    target = "OFFICE"
                else:
                    target = "PUBLIC"
            else:
                col = col_map.get((site, stem), "") or read_col_from_file(d.get("file_path") or "")
                target = visibility_of(site, stem, col)

            stats[target] += 1
            if target == "CORE":
                core_list.append((doc_id, site, fname))
                sql_lines.append(f"DELETE FROM kb_chunk WHERE doc_id = {doc_id};")
                sql_lines.append(
                    f"UPDATE kb_document SET visibility = 'CORE', chunk_count = 0, "
                    f"embedding_signature = NULL, status = 'READY', error_msg = NULL WHERE id = {doc_id};"
                )
            else:
                if target == "OFFICE":
                    office_list.append((doc_id, site, fname))
                if d.get("visibility") != target:
                    sql_lines.append(
                        f"UPDATE kb_document SET visibility = '{target}' WHERE id = {doc_id};"
                    )

        # 补充 4 份典型核心数据模拟脱敏样例（仅存原件，不切片）
        samples_to_add = [s for s in CORE_SAMPLES if s["file_name"] not in existing_names]
        for s in samples_to_add:
            stats["CORE"] += 1
            core_list.append((-1, s["site"], s["file_name"]))

        print(f"\n================ {name} ================")
        print(f"现有文档: {len(docs)} 份 | 待补充核心样例: {len(samples_to_add)} 份")
        print(f"目标分布: PUBLIC={stats['PUBLIC']}, OFFICE={stats['OFFICE']}, CORE={stats['CORE']}")
        print(f"CORE 文档清单 ({len(core_list)} 份，全部物理不切片):")
        for doc_id, site, fname in core_list:
            tag = "新增样例" if doc_id < 0 else f"id={doc_id}"
            print(f"  - [{tag}] {site or '通用'} | {fname}")

        if dry_run:
            return

        # 自动备份
        ts = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
        backup_dir = os.path.join(ROOT, "backend", "data", f"backup-visibility-{ts}")
        os.makedirs(backup_dir, exist_ok=True)
        shutil.copy2(mv_file, os.path.join(backup_dir, os.path.basename(mv_file)))
        print(f"已备份原库至: {backup_dir}")

        os.makedirs(upload_dir, exist_ok=True)
        for s in samples_to_add:
            out_path = os.path.abspath(os.path.join(upload_dir, f"core-sample-{uuid.uuid4().hex[:12]}.md"))
            with open(out_path, "w", encoding="utf-8") as fh:
                fh.write(s["content"])
            size = os.path.getsize(out_path)
            chars = len(s["content"])
            cat_id = cat_id_by_code.get(s["category"])
            if cat_id_by_code:
                cat_id_sql = str(cat_id) if cat_id is not None else "NULL"
                sql_lines.append(
                    "INSERT INTO kb_document "
                    "(kb_id, file_name, file_type, file_size, file_path, status, embedding_signature, "
                    "chunk_count, char_count, error_msg, source_type, source_ticket_id, upload_time, "
                    "visibility, category, category_id, source_site) VALUES ("
                    f"{kb_id}, '{sql_escape(s['file_name'])}', 'MD', {size}, '{sql_escape(out_path)}', "
                    f"'READY', NULL, 0, {chars}, NULL, 'UPLOAD', NULL, CURRENT_TIMESTAMP, "
                    f"'CORE', '{s['category']}', {cat_id_sql}, '{sql_escape(s['site'])}');"
                )
            else:
                sql_lines.append(
                    "INSERT INTO kb_document "
                    "(kb_id, file_name, file_type, file_size, file_path, status, embedding_signature, "
                    "chunk_count, char_count, error_msg, source_type, source_ticket_id, upload_time, "
                    "visibility, category, source_site) VALUES ("
                    f"{kb_id}, '{sql_escape(s['file_name'])}', 'MD', {size}, '{sql_escape(out_path)}', "
                    f"'READY', NULL, 0, {chars}, NULL, 'UPLOAD', NULL, CURRENT_TIMESTAMP, "
                    f"'CORE', '{s['category']}', '{sql_escape(s['site'])}');"
                )

        script_file = os.path.join(tmp, "apply.sql")
        with open(script_file, "w", encoding="utf-8") as fh:
            fh.write("\n".join(sql_lines) + "\n")
        run_h2_script(h2_jar, db_base, script_file)

        # 验证结果
        verify_sql = (
            "SELECT visibility, COUNT(*) AS docs, SUM(chunk_count) AS chunks "
            "FROM kb_document GROUP BY visibility ORDER BY visibility; "
            "SELECT COUNT(*) AS core_orphan_chunks FROM kb_chunk c "
            "JOIN kb_document d ON c.doc_id = d.id WHERE d.visibility = 'CORE';"
        )
        print("--- 写入后数据库核验 ---")
        print(run_h2_shell(h2_jar, db_base, verify_sql, readonly=True).strip())


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true", help="仅预览分布，不写库")
    args = ap.parse_args()

    h2_jar = find_h2_jar()
    col_map = load_csv_col_map()

    process_db(
        h2_jar=h2_jar,
        name="campus-deepseek-test (主业务库)",
        db_base=os.path.join(ROOT, "backend", "data", "campus-deepseek-test").replace("\\", "/"),
        upload_dir=os.path.join(ROOT, "backend", "data", "deepseek-test-uploads"),
        col_map=col_map,
        is_demo=False,
        dry_run=args.dry_run,
    )
    process_db(
        h2_jar=h2_jar,
        name="campus-demo (演示库)",
        db_base=os.path.join(ROOT, "backend", "data", "campus-demo").replace("\\", "/"),
        upload_dir=os.path.join(ROOT, "backend", "data", "uploads"),
        col_map=col_map,
        is_demo=True,
        dry_run=args.dry_run,
    )


if __name__ == "__main__":
    main()
