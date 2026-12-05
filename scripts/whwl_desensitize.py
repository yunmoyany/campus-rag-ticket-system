# -*- coding: utf-8 -*-
"""校园资料脱敏：把抓取到的公开页面里的个人标识替换成掩码。

处理对象：docs/samples/whwl-campus/*.txt（以及 build-whwl-docs.py 生成阶段）

规则（保留可用性，去掉可识别个人的部分）：
  手机号      1[3-9]xxxxxxxxx        -> 138****8000
  座机/机构电话 027-xxxxxxxx          -> 保留（学校公开办事电话，属于知识本身）
  身份证号    18 位                   -> 4201**********1234
  学号        20 开头的 10–12 位数字   -> 2023****0118
  个人邮箱    非学校域名的邮箱         -> q***@qq.com（学校域名邮箱保留）
  QQ/微信 号  标注了 QQ/微信 的数字     -> 保留前 2 位 + ****
  姓名+学号   名单里成对出现的姓名      -> 张*
  联系人姓名  联系人：张三             -> 张*

用法：
    python scripts/whwl_desensitize.py --dir docs/samples/whwl-campus [--dry-run]
"""
from __future__ import annotations

import argparse
import re
from pathlib import Path

INSTITUTIONAL_MAIL = ("whwl.edu.cn",)
PERSONAL_MAIL_HOSTS = ("qq.com", "163.com", "126.com", "sina.com", "sina.cn",
                       "139.com", "foxmail.com", "aliyun.com", "outlook.com",
                       "gmail.com", "hotmail.com")

MOBILE = re.compile(r"(?<!\d)(1[3-9]\d)(\d{4})(\d{4})(?!\d)")
IDCARD = re.compile(r"(?<!\d)(\d{6})(\d{8})(\d{3}[\dXx])(?![\dXx])")
STUDENT_ID = re.compile(r"(?<!\d)(20\d{2})(\d{3,5})(\d{4})(?!\d)")
MAIL = re.compile(r"([A-Za-z0-9._%+-]+)@([A-Za-z0-9.-]+\.[A-Za-z]{2,})")
QQ = re.compile(r"(?i)((?:QQ|微信|WeChat)\s*[:：]?\s*)(\d{5,11})")
NAME_WITH_ID = re.compile(r"([\u4e00-\u9fa5]{2,4})(\s+(?:男|女)?\s*)(20\d{2}\d{6,9})(?!\d)")
CONTACT_NAME = re.compile(r"(联系人\s*[:：]\s*)([\u4e00-\u9fa5]{2,3})(?![老师])")
ROLE_NAME = re.compile(r"((?:负责人|联系人|联系人及|科长|处长)\s*[:：]\s*)([\u4e00-\u9fa5]{2,3})(?![\u4e00-\u9fa5])")
# 公开的“职责联系方式”：负责人/报修/充值/联系电话 后紧跟的手机号。默认保留号码本身（学生要按它办事），只打码姓名。
DUTY_PHONE = re.compile(
    r"((?:负责人|联系人|报修|维修|充值|咨询|联系电话|服务电话)[^\d]{0,16}?)(1[3-9]\d{9})(?!\d)")
NOT_A_NAME = ("学院", "大学", "学校", "专业", "中心", "办公室", "委员会", "处", "科", "系",
              "年级", "班级", "名单", "排名", "序号", "备注", "附件", "说明")
TITLES = ("老师", "教师", "主任", "处长", "科长", "书记", "院长", "部长", "经理", "同志", "同学")


def _mask_name(name: str) -> str:
    if len(name) <= 1:
        return name
    return name[0] + "*" * (len(name) - 1)


def _mask_mail(match: re.Match[str]) -> str:
    local, host = match.group(1), match.group(2)
    if any(host.endswith(d) for d in INSTITUTIONAL_MAIL):
        return match.group(0)
    if host.lower() in PERSONAL_MAIL_HOSTS or "." in host:
        return f"{local[0]}***@{host}"
    return match.group(0)


def desensitize(text: str, strict: bool = False) -> tuple[str, dict[str, int]]:
    stats = {
        "mobile": 0, "idcard": 0, "student_id": 0, "mail": 0,
        "qq": 0, "name": 0, "contact": 0,
    }

    def sub_mobile(m: re.Match[str]) -> str:
        stats["mobile"] += 1
        return f"{m.group(1)}****{m.group(3)}"

    def sub_idcard(m: re.Match[str]) -> str:
        stats["idcard"] += 1
        return f"{m.group(1)}********{m.group(3)}"

    def sub_student(m: re.Match[str]) -> str:
        stats["student_id"] += 1
        return f"{m.group(1)}****{m.group(3)}"
    def sub_mail(m: re.Match[str]) -> str:
        out = _mask_mail(m)
        if out != m.group(0):
            stats["mail"] += 1
        return out

    def sub_qq(m: re.Match[str]) -> str:
        stats["qq"] += 1
        num = m.group(2)
        return f"{m.group(1)}{num[:2]}****"

    def sub_name_id(m: re.Match[str]) -> str:
        name = m.group(1)
        if name.endswith(NOT_A_NAME):
            return m.group(0)
        stats["name"] += 1
        return f"{_mask_name(name)}{m.group(2)}{m.group(3)}"

    def sub_contact(m: re.Match[str]) -> str:
        name = m.group(2)
        if name.endswith(TITLES):
            return m.group(0)   # 只带姓氏的称呼（如“蔡老师”）不构成识别信息
        stats["contact"] += 1
        return f"{m.group(1)}{_mask_name(name)}"

    def sub_role(m: re.Match[str]) -> str:
        name = m.group(2)
        if name.endswith(TITLES):
            return m.group(0)
        stats["contact"] += 1
        return f"{m.group(1)}{_mask_name(name)}"

    out = text
    protected: dict[str, str] = {}
    if not strict:
        def _protect(m: re.Match[str]) -> str:
            token = f"\u0000DUTY{len(protected)}\u0000"
            protected[token] = m.group(2)
            return m.group(1) + token
        out = DUTY_PHONE.sub(_protect, out)

    out = IDCARD.sub(sub_idcard, out)   # 先处理 18 位，避免被学号规则拆开
    out = MOBILE.sub(sub_mobile, out)
    out = NAME_WITH_ID.sub(sub_name_id, out)   # 姓名必须在学号被打码前替换
    out = STUDENT_ID.sub(sub_student, out)
    out = MAIL.sub(sub_mail, out)
    out = QQ.sub(sub_qq, out)
    out = CONTACT_NAME.sub(sub_contact, out)
    out = ROLE_NAME.sub(sub_role, out)
    for token, phone in protected.items():
        out = out.replace(token, phone)
        stats["duty_phone"] = stats.get("duty_phone", 0) + 1
    return out, stats


def process_dir(directory: Path, dry_run: bool = False) -> dict[str, dict[str, int]]:
    report: dict[str, dict[str, int]] = {}
    for path in sorted(directory.glob("*.txt")):
        text = path.read_text(encoding="utf-8")
        cleaned, stats = desensitize(text)
        report[path.name] = stats
        if not dry_run and cleaned != text:
            path.write_text(cleaned, encoding="utf-8")
    return report


def process_raw(raw_dir: Path, dry_run: bool = False) -> dict[str, int]:
    """对抓取原始数据 raw.jsonl 的 text 字段做同样处理。"""
    import json

    total: dict[str, int] = {}
    for path in sorted(raw_dir.glob("*/raw.jsonl")):
        rows = []
        changed = False
        for line in path.read_text(encoding="utf-8").splitlines():
            if not line.strip():
                continue
            row = json.loads(line)
            cleaned, stats = desensitize(row.get("text", ""))
            if cleaned != row.get("text", ""):
                row["text"] = cleaned
                changed = True
            for k, v in stats.items():
                total[k] = total.get(k, 0) + v
            rows.append(row)
        if changed and not dry_run:
            path.write_text("\n".join(json.dumps(r, ensure_ascii=False) for r in rows) + "\n", encoding="utf-8")
            print(f"[raw] {path} rewritten")
    return total


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default=str(Path(__file__).resolve().parents[1] / "docs" / "samples" / "whwl-campus"))
    ap.add_argument("--raw-dir", default="", help="同时处理抓取原始数据目录（含 */raw.jsonl）")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    report = process_dir(Path(args.dir), args.dry_run)
    total: dict[str, int] = {}
    for name, stats in report.items():
        changed = {k: v for k, v in stats.items() if v}
        if changed:
            print(f"{name}: {changed}")
        for k, v in stats.items():
            total[k] = total.get(k, 0) + v
    if args.raw_dir:
        raw_total = process_raw(Path(args.raw_dir), args.dry_run)
        for k, v in raw_total.items():
            total[k] = total.get(k, 0) + v
    print("TOTAL:", {k: v for k, v in total.items() if v})
    print("dry-run" if args.dry_run else "written")


if __name__ == "__main__":
    main()
