"""管理员授权下直连线上服务；密码由环境变量传入，不记录密码或会话。"""
import csv
import hashlib
import http.client
import json
import os
from pathlib import Path
import ssl
import time
import uuid

ROOT = Path(__file__).resolve().parents[1]
HOST = "YOUR_SERVER_IP"
FINGERPRINT = "8117d2547756b73773bc34c43f178879e3fae6ff0f5cffb0dc0807d34ce010a6"

class PinnedConnection(http.client.HTTPSConnection):
    def connect(self):
        super().connect()
        if hashlib.sha256(self.sock.getpeercert(binary_form=True)).hexdigest() != FINGERPRINT:
            self.close()
            raise RuntimeError("网站证书与通过 SSH 核验的指纹不一致，已停止。")

class Client:
    def __init__(self):
        self.cookie = None
        self.context = ssl._create_unverified_context()

    def call(self, method, path, data=None, content_type="application/json"):
        conn = PinnedConnection(HOST, 443, timeout=90, context=self.context)
        headers = {"X-Requested-With": "CampusQA"}
        if self.cookie:
            headers["Cookie"] = self.cookie
        if data is not None:
            headers["Content-Type"] = content_type
            if content_type == "application/json":
                data = json.dumps(data, ensure_ascii=False).encode("utf-8")
        try:
            conn.request(method, "/api" + path, body=data, headers=headers)
            response = conn.getresponse()
            raw = response.read()
            cookie = response.getheader("Set-Cookie")
            if cookie and method == "POST" and path == "/auth/login":
                self.cookie = cookie.split(";", 1)[0]
            if response.status != 200:
                raise RuntimeError(f"{method} {path}: HTTP {response.status}")
            value = json.loads(raw.decode("utf-8"))
            if value.get("code") != 200:
                raise RuntimeError(f"{method} {path}: {value.get('message', '接口失败')}")
            return value.get("data")
        finally:
            conn.close()

    def upload(self, path):
        boundary = "campus" + uuid.uuid4().hex
        name = path.name
        body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\n'
                'Content-Type: text/plain; charset=utf-8\r\n\r\n').encode() + path.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
        return self.call("POST", "/kb/upload", body, "multipart/form-data; boundary=" + boundary)

def main():
    password = os.environ.pop("CAMPUS_TASK_PASSWORD")
    client = Client()
    try:
        profile = client.call("POST", "/auth/login", {"username": "admin", "password": password})
        password = None
        if profile.get("role") != "ADMIN":
            raise RuntimeError("登录账号不是管理员")
        print("管理员登录成功，证书指纹已验证。", flush=True)
        docs = client.call("GET", "/kb/documents")
        print(f"资料列表读取成功，共 {len(docs)} 份。", flush=True)
        replacements = [
            (31, ROOT / "docs/samples/pku-campus/【真实资料-北大】校园无线网与网关.txt", "逐步停用"),
            (10, ROOT / "docs/samples/pku-library/【真实资料-北大】图书借阅与续借.txt", "2天"),
        ]
        for old_id, path, marker in replacements:
            same = [d for d in docs if d.get("fileName") == path.name]
            if len(same) == 1 and same[0].get("id") != old_id and same[0].get("status") == "READY":
                existing_chunks = client.call("GET", f"/kb/documents/{same[0]['id']}/chunks")
                if any(marker in c.get("content", "") for c in existing_chunks):
                    print(f"已更新，跳过：{path.name}", flush=True)
                    continue
            if len(same) != 1 or same[0].get("id") != old_id or same[0].get("status") != "READY":
                raise RuntimeError(f"原资料状态发生变化，请人工核对：{path.name}")
            new = client.upload(path)
            new_id = new["id"]
            print(f"已上传待替换资料 {path.name}，新 ID {new_id}。", flush=True)
            for _ in range(60):
                docs = client.call("GET", "/kb/documents")
                current = next((d for d in docs if d.get("id") == new_id), None)
                if current and current.get("status") == "FAILED":
                    raise RuntimeError(f"新资料索引失败，旧资料仍保留：{path.name}")
                if current and current.get("status") == "READY":
                    break
                time.sleep(2)
            else:
                raise RuntimeError(f"新资料索引超时，旧资料仍保留：{path.name}")
            chunks = client.call("GET", f"/kb/documents/{new_id}/chunks")
            if not any(marker in c.get("content", "") for c in chunks):
                raise RuntimeError(f"新片段缺少预期内容，旧资料仍保留：{path.name}")
            client.call("DELETE", f"/kb/documents/{old_id}")
            docs = client.call("GET", "/kb/documents")
            if any(d.get("id") == old_id for d in docs):
                raise RuntimeError(f"旧资料删除后仍可见，请人工核对：{path.name}")
            print(f"新资料就绪并核实内容，已移除旧 ID {old_id}。", flush=True)

        # Only use labels whose expected original text is present in exactly one live chunk.
        cases = []
        excluded = []
        with (ROOT / "docs/毕设验收与实验/检索问题候选集.csv").open(encoding="utf-8-sig", newline="") as f:
            for row in csv.DictReader(f):
                matched = [d for d in docs if d.get("fileName") == row["预期资料"] and d.get("status") == "READY"]
                if len(matched) != 1:
                    excluded.append(row["编号"] + ": 资料不唯一或未就绪")
                    continue
                chunks = client.call("GET", f"/kb/documents/{matched[0]['id']}/chunks")
                matches = [c for c in chunks if row["本地原文定位（第二行）"] in c.get("content", "")]
                if len(matches) != 1:
                    excluded.append(row["编号"] + ": 线上片段与本地标注不一致")
                    continue
                cases.append({"question": row["问题"], "expectedChunkId": matches[0]["id"]})
        print(f"原文自动核对后可用 {len(cases)} 条，排除 {len(excluded)} 条。", flush=True)
        if not cases:
            raise RuntimeError("没有可用标注，未运行评估。")
        out = ROOT / "docs/毕设验收与实验/线上探索性检索结果-2026-11-03.json"
        if out.exists():
            results = json.loads(out.read_text(encoding="utf-8"))
            if results["cases"] != cases or results["topK"] != 6:
                raise RuntimeError("资料或标注已变化，禁止混合之前的评估结果。")
        else:
            results = {"note": "探索性测试；前10题曾用于回归，并非独立测试集；不评估生成与阈值。", "topK": 6, "cases": cases, "excluded": excluded, "runs": {}}
        for strategy in ("VECTOR", "KEYWORD", "HYBRID"):
            if strategy not in results["runs"]:
                try:
                    if strategy == "HYBRID":
                        raise RuntimeError("HTTP 400 (prior batch attempt)")
                    results["runs"][strategy] = client.call("POST", "/kb/eval/run", {"strategy": strategy, "topK": 6, "cases": cases})
                except RuntimeError as exc:
                    if strategy != "HYBRID" or "HTTP 400" not in str(exc):
                        raise
                    print("线上批量接口不接受 HYBRID，尝试逐题检索接口。", flush=True)
                    hits = []
                    for item in cases:
                        start = time.monotonic()
                        found = client.call("POST", "/kb/search-test", {"strategy": strategy, "topK": 6, "question": item["question"]})
                        elapsed = round((time.monotonic() - start) * 1000)
                        ids = [hit["chunkId"] for hit in found["results"]]
                        rank = ids.index(item["expectedChunkId"]) + 1 if item["expectedChunkId"] in ids else 0
                        hits.append({**item, "hitRank": rank, "hitChunkIds": ids, "latencyMs": elapsed})
                    results["runs"][strategy] = {"strategy": strategy, "topK": 6, "hits": hits, "timingNote": "客户端请求耗时，包含网络，不能与其他两组的服务器检索耗时直接比较"}
            hits = results["runs"][strategy]["hits"]
            ranks = [h["hitRank"] for h in hits]
            results["runs"][strategy]["calculatedMetrics"] = {
                "top1Rate": sum(rank == 1 for rank in ranks) / len(ranks),
                "top3Rate": sum(0 < rank <= 3 for rank in ranks) / len(ranks),
                "mrrAt6": sum(1 / rank if rank else 0 for rank in ranks) / len(ranks),
                "avgLatencyMs": sum(hit["latencyMs"] for hit in hits) / len(hits),
            }
            out.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"{strategy} 完成：{results['runs'][strategy]['calculatedMetrics']}", flush=True)
        answers_path = ROOT / "docs/毕设验收与实验/线上问答抽查-2026-11-03.json"
        answers = json.loads(answers_path.read_text(encoding="utf-8")) if answers_path.exists() else {"note": "探索性问答；写入管理员问答历史，需人工核对引用，不代表总体准确率。", "cases": []}
        existing = {item["id"] for item in answers["cases"]}
        with (ROOT / "docs/毕设验收与实验/回答人工评测表.csv").open(encoding="utf-8-sig", newline="") as f:
            answer_cases = list(csv.DictReader(f))
        answer_cases += [
            {"编号": "W1", "问题": "北京大学原来开放式无线网 PKU 还能使用吗？", "核查点": "是否引用新资料并说明逐步停用"},
            {"编号": "W2", "问题": "北京大学图书馆教学参考书借期多久？", "核查点": "是否说明两份资料表述不同及以馆方为准"},
        ]
        for row in answer_cases:
                if row["编号"] in existing:
                    continue
                answer = client.call("POST", "/chat/ask", {"question": row["问题"]})
                answers["cases"].append({"id": row["编号"], "question": row["问题"], "check": row["核查点"], "result": answer})
                answers_path.write_text(json.dumps(answers, ensure_ascii=False, indent=2), encoding="utf-8")
                print(f"问答 {row['编号']} 完成，fallback={answer.get('fallback')}。", flush=True)
    finally:
        password = None
        if client.cookie:
            try:
                client.call("POST", "/auth/logout", {})
            except Exception:
                print("会话退出失败；请稍后检查账号会话。", flush=True)

if __name__ == "__main__":
    main()
