#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""内容级质量审查 v2：区分「事实型/规范型」与「叙事型/宣传型」。

判定思路（双维度）：
  事实密度：条款、时间、金额、联系方式、办理条件、材料、规模数据、学科术语
  叙事密度：活动动词 / 千人字，越高越像新闻稿
档位：
  A 问答核心 —— 能直接回答「是什么/怎么办/多少钱/什么时候/在哪/什么条件」
  B 参考    —— 有事实但零散，或信息不完整，留在库里备查
  C 噪声    —— 叙事稿、人物通讯、名单公示、图文空壳，不适合问答
"""
from __future__ import annotations

import csv
import glob
import json
import os
import re
from collections import Counter, defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KB = os.path.join(ROOT, "武汉文理学院知识库")
OUT = os.path.join(ROOT, "data", "整理")

# 规范型：出现即强正向
SPEC = re.compile(r"(第[一二三四五六七八九十百零\d]+条|申请条件|办理流程|所需材料|收费标准|"
                  r"应当|不得|须|按照下列|提交.*材料|办理时限|受理|审核标准)")
# 描述型事实
FACT = re.compile(r"(位于|设有|现有|开设|下设|包括|涵盖|学制|学位|培养目标|就业方向|"
                  r"馆藏|建筑面积|占地面积|在校生|教职工|专任教师|实验实训|"
                  r"专业代码|招生计划|录取批次|考试科目|课程设置)")
# 具体数值类
NUM_TIME = re.compile(r"(\d{1,2}[:：]\d{2}|工作日|周一至周五|上午\d|下午\d|每日\d|截止|报名时间|开放时间)")
MONEY = re.compile(r"(\d[\d,.]*\s*(元|万元)|学费|住宿费|奖学金|助学金|补助|报销)")
CONTACT = re.compile(r"(0\d{2,3}[-—]\d{7,8}|[\w.]+@[\w.]+\.\w+|联系电话|咨询电话|联系人|办公地点)")
STEP = re.compile(r"(\d[、.．]\s*\S{2,}|（[一二三四五]）|第[一二三四五]步|步骤如下)")

# 叙事型：活动/会议/人物动词
NARR = re.compile(r"(隆重|举行|召开|出席|致辞|发表讲话|强调|指出|表示|莅临|一行|陪同|"
                  r"开展|组织|参加|赴|走访|调研|座谈|宣讲|培训|推进会|部署|动员|"
                  r"荣获|获奖|斩获|夺冠|圆满|成功举办|胜利闭幕|揭牌|签约|挂牌|"
                  r"党课|主题党日|支部|集体备课|专题学习|学习贯彻|"
                  r"典礼|军训|晚会|运动会|文艺|汇演|比赛|大赛|竞赛|"
                  r"宣传片|招新|迎新|志愿|支教|三下乡|校庆|周年|贺词|慰问|"
                  r"风采|榜样|事迹|专访|访谈|朋辈|故事)")

# 标题强信号
TITLE_NEG = re.compile(r"(招聘|征稿|征才|就业信息|宣讲会|双选会|风采|喜报|荣获|获奖|"
                       r"大赛|竞赛|活动|讲座|论坛|座谈|调研|走访|典礼|晚会|运动会|"
                       r"党课|主题党日|专题学习|故事|专访|人物|记[一-龥]|侧记|纪事|"
                       r"名单|公示|拟录取|成绩查询|录取查询)")
TITLE_POS = re.compile(r"(章程|办法|规定|细则|指南|流程|标准|目录|清单|简介|概况|问答|"
                       r"须知|方案|制度|要求|说明|计划|政策|条件|收费标准|管理|"
                       r"培养方案|专业介绍|招生简章)")


def judge(title: str, text: str) -> tuple[str, str, float]:
    L = max(len(text), 1)
    spec = len(SPEC.findall(text))
    fact = len(FACT.findall(text))
    t = len(NUM_TIME.findall(text))
    money = len(MONEY.findall(text))
    contact = len(CONTACT.findall(text))
    step = len(STEP.findall(text))
    narr = len(NARR.findall(text))
    narr_density = narr * 1000.0 / L

    s = 0.0
    s += min(spec, 6) * 1.6
    s += min(fact, 8) * 1.0
    s += min(t, 5) * 1.0
    s += min(money, 4) * 1.2
    s += min(contact, 3) * 1.5
    s += min(step, 5) * 0.8
    s -= narr_density * 1.8
    if TITLE_POS.search(title):
        s += 3.0
    if TITLE_NEG.search(title):
        s -= 3.5
    if L < 120:
        s -= 3
    elif L < 250:
        s -= 1

    detail = f"S{s:.1f} 规范{spec} 事实{fact} 时间{t} 金额{money} 联系{contact} 步骤{step} 叙事密度{narr_density:.1f}"

    if s >= 7:
        return "A", detail, s
    if s >= 3:
        return "B", detail, s
    return "C", detail, s


def main() -> None:
    rows = []
    for f in sorted(glob.glob(os.path.join(KB, "JSONL原始数据", "*.jsonl"))):
        site = os.path.basename(f).replace(".jsonl", "")
        with open(f, encoding="utf-8") as fh:
            for line in fh:
                line = line.strip()
                if not line:
                    continue
                try:
                    r = json.loads(line)
                except json.JSONDecodeError:
                    continue
                title = (r.get("title") or "").strip()
                text = (r.get("content") or "").strip()
                tier, detail, s = judge(title, text)
                rows.append([site, title, len(text), r.get("date") or "", tier, detail,
                             round(s, 1), r.get("url") or ""])

    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, "4-质量分级.csv"), "w", encoding="utf-8-sig", newline="") as fh:
        w = csv.writer(fh)
        w.writerow(["站点", "标题", "字数", "日期", "档位", "特征明细", "总分", "URL"])
        w.writerows(rows)

    cnt = Counter(r[4] for r in rows)
    chars = defaultdict(int)
    for r in rows:
        chars[r[4]] += r[2]
    print("=== 分级结果 ===")
    for t in ("A", "B", "C"):
        print(f"  {t}: {cnt[t]:>5,} 篇  {chars[t]:>10,} 字")

    for t in ("A", "B", "C"):
        print(f"\n=== {t} 档样例 ===")
        picks = [r for r in rows if r[4] == t]
        step = max(1, len(picks) // 14)
        for r in picks[::step][:14]:
            print(f"  {r[6]:>5.1f} | {r[0]:<9s} | {r[1][:34]:<36s} | {r[2]:>6,}字")


if __name__ == "__main__":
    main()
