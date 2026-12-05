"""直连且验证证书指纹；密码通过环境变量传入，仅用于一次测试登录。"""
import json
import os
from pathlib import Path
from importlib.machinery import SourceFileLoader

module = SourceFileLoader("online_direct", str(Path(__file__).with_name("online-eval-direct.py"))).load_module()

def main():
    password = os.environ.pop("CAMPUS_TASK_PASSWORD")
    client = module.Client()
    try:
        client.call("POST", "/auth/login", {"username": "admin", "password": password})
        password = None
        conn = module.PinnedConnection(module.HOST, 443, timeout=120, context=client.context)
        payload = json.dumps({"question": "北京大学本科生因病如何申请缓考？"}, ensure_ascii=False).encode("utf-8")
        conn.request("POST", "/api/chat/stream", body=payload, headers={"Cookie": client.cookie,
            "X-Requested-With": "CampusQA", "Content-Type": "application/json", "Accept": "text/event-stream"})
        response = conn.getresponse()
        if response.status != 200 or "text/event-stream" not in response.getheader("Content-Type", ""):
            raise RuntimeError(f"流式请求失败：HTTP {response.status}")
        kind, tokens, done = None, [], None
        for raw in response:
            line = raw.decode("utf-8").strip()
            if line.startswith("event:"):
                kind = line[6:].strip()
            elif line.startswith("data:"):
                data = json.loads(line[5:].strip())
                if kind == "token": tokens.append(data.get("delta", ""))
                elif kind == "failure": raise RuntimeError("流式服务返回失败")
                elif kind == "done": done = data; break
        conn.close()
        if not done or not tokens or done.get("fallback") or not done.get("references"):
            raise RuntimeError("流式问答未得到带引用的完整回答")
        path = module.ROOT / ".test-output/online-stream-check-20261104.json"
        path.parent.mkdir(exist_ok=True)
        path.write_text(json.dumps({"question": "北京大学本科生因病如何申请缓考？", "answer": done}, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"流式问答完成，增量片段数={len(tokens)}，消息 ID={done['messageId']}，引用数={len(done['references'])}")
    finally:
        password = None
        if client.cookie:
            client.call("POST", "/auth/logout", {})

if __name__ == "__main__":
    main()
