# -*- coding: utf-8 -*-
"""把资料管理里状态为「处理失败」的资料重新排队处理（批量导入后补跑用）。

用法：python tools/reindex_failed.py [--sleep 0.5]
"""
import argparse
import time

import requests

API = "http://127.0.0.1:8080"
ADMIN = ("admin", "Admin@123456")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--sleep", type=float, default=0.5)
    args = ap.parse_args()

    s = requests.Session()
    r = s.post(f"{API}/api/auth/login", json={"username": ADMIN[0], "password": ADMIN[1]},
               headers={"X-Requested-With": "CampusQA"}, timeout=20)
    r.raise_for_status()
    docs = s.get(f"{API}/api/kb/documents", timeout=60).json()["data"]
    failed = [d for d in docs if d["status"] == "FAILED"]
    print(f"失败 {len(failed)} 份，开始重排", flush=True)
    ok = 0
    for i, d in enumerate(failed, 1):
        resp = s.post(f"{API}/api/kb/documents/{d['id']}/reindex",
                      headers={"X-Requested-With": "CampusQA"}, timeout=30)
        if resp.json().get("code") == 200:
            ok += 1
        else:
            print(f"[跳过] {d['fileName']}: {resp.json().get('msg')}", flush=True)
        if i % 50 == 0:
            print(f"  {i}/{len(failed)}", flush=True)
        time.sleep(args.sleep)
    print(f"已重排 {ok} 份，等待处理完成后检查状态", flush=True)


if __name__ == "__main__":
    main()
