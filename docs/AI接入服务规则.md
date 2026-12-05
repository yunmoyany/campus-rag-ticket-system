# AI 接入服务规则（Connection & Service Rules for Other AIs）

> 这份文件是**给其他 AI / Agent / 自动化客户端看的接入契约**。读完本文即可在不问人的前提下正确连接、调用、容错、退出本服务。
>
> 读者对象：任何要读写「校园咨询与工单管理系统」（本项目后端）的 AI 程序。
> 人类可读的完整接口说明见 [核心接口](核心接口.md)、[账号注册与找回](账号注册与找回.md)。
> 本文与代码冲突时，**以运行中的服务实际响应为准**，其次以 `核心接口.md` 为准，最后才是本文。

---

## 0. 五分钟接入摘要（TL;DR）

| 项 | 值 |
|---|---|
| 服务名 | 校园咨询服务（Campus QA） |
| 协议 | HTTP/1.1 + JSON，问答可选 SSE |
| 本机后端地址 | `http://127.0.0.1:8080`（端口由环境变量 `PORT` 覆盖，默认 8080） |
| 本机前端地址 | `http://localhost:5173`（Vite 开发代理把 `/api` 转发到 8080） |
| API 前缀 | `/api`，无 context-path |
| 鉴权方式 | `POST /api/auth/login` 换取 HttpOnly Cookie `campus_session`（JWT，8 小时） |
| 强制请求头 | 所有非 `GET/HEAD/OPTIONS` 请求必须带 `X-Requested-With: CampusQA` |
| 统一响应体 | `{"code":200,"msg":"success","data":...}`；失败时 HTTP 状态码 = `code` |
| 上传上限 | 单文件 10MB，整请求 11MB |
| 问答上限 | `question` ≤ 2000 字 |
| SSE 超时 | 单次流式连接 120 秒 |
| 演示模式判定 | `GET /api/auth/info` 的 `data.demo == true` |
| 是否允许跨域 | 不允许（默认无 CORS），必须同源或走你自己的反向代理 |

**最小可用调用序列：**

```
GET  /api/auth/info                 → 判断 demo / localEmbedding
POST /api/auth/login                → 拿 Cookie（公开接口，也要 X-Requested-With）
GET  /api/auth/me                   → 确认身份与 role
POST /api/chat/ask  或 /stream      → 提问
POST /api/ticket                    → 未解决时提交工单（可选）
POST /api/auth/logout               → 释放会话
```

---

## 1. 服务是什么、不是什么

**是**：一个单知识库的 RAG 校园问答系统。检索命中资料后由大模型生成带引用的回答；答不上来时可以由学生转成工单，管理员处理后回流到知识库。角色只有两种：`STUDENT`、`ADMIN`。

**不是**（不要假设这些能力存在）：

- 不是多轮对话系统：`/api/chat/*` 是**单轮**，问题之间不携带上下文。
- 不是多知识库：只有一份校园公共知识库。
- 不是通用大模型网关：只回答与已入库资料相关的问题，其余走兜底提示。
- 不是公开查询接口：除登录/注册/找回，以及**只读游客问答**（`/api/public/chat/**`，回答不落库、不能转工单）外，全部需要会话。
- 不是实时权威校规来源：`demo=true` 时使用的是本地字符二元组哈希向量 + 内置虚构资料，**页面与回答都明确标注这是演示模式**。

---

## 2. 连接与网络规则

### 2.1 地址

```
BASE_URL = http://127.0.0.1:8080          # 本机默认
BASE_URL = https://<你的域名>              # 生产：前端与 /api 同站，反向代理转发
```

- 开发环境推荐直接连 `5173` 端口的前端源，由 Vite 代理 `/api`，可避免 Cookie 跨端口问题。
- 生产环境前端静态文件与 `/api` **必须同站**；HTTPS 下服务端需设置 `COOKIE_SECURE=true`。

### 2.2 同源约束（硬性）

- 服务端**默认不开放 CORS**。浏览器端 AI（如网页插件、iframe 助手）不能跨域直连，必须由你自己的服务端中转。
- Cookie `campus_session` 带 `SameSite=Strict`、`Path=/api`、`HttpOnly`：
  - 任何跨站发起的请求都不会带上它；
  - 它只在 `/api` 下生效；
  - JS 读不到它，**不要尝试 `document.cookie`**。

### 2.3 请求头清单

| 场景 | 必须 | 说明 |
|---|---|---|
| 所有 `POST/PUT/DELETE` | `X-Requested-With: CampusQA` | 缺失直接 `403 无效请求来源`，与是否登录无关 |
| 带 JSON 体 | `Content-Type: application/json` | 错误类型 → `415` |
| 上传 | `Content-Type: multipart/form-data`，字段名 `file` | 缺字段 → `400` |
| 读 SSE | `Accept: text/event-stream` | 用 `fetch`/流式 HTTP 客户端，不要用会缓冲的库 |

### 2.4 健康与模式探测

```
GET /api/auth/info        # 公开
→ { "code":200, "msg":"success",
    "data": { "demo": true, "localEmbedding": true, "name": "校园咨询服务" } }
```

**每次新建会话前必须先探测一次**，因为 `demo` 决定你的输出标注义务（见 §7 规则 R1）。

---

## 3. 统一响应与错误码（含重试策略）

### 3.1 响应体

```json
{ "code": 200, "msg": "success", "data": { } }
```

- 成功：HTTP 200，`code=200`。
- 失败：HTTP 状态码与 `code` 相同，`data` 为 `null`，`msg` 是中文原因。
- **以 HTTP 状态码为主判断，以 `code` 冗余校验**；不要只看 `msg` 文本做分支。

### 3.2 错误码表

| HTTP / code | 含义 | AI 应该怎么做 |
|---|---|---|
| 400 | 参数/JSON 格式/必填缺失/类型错误/文件 > 10MB/统计周期非 7、30 | 修正请求，**不要原样重试** |
| 401 | 未登录、Cookie 缺失或会话已撤销/过期 | 重新登录**一次**；仍失败则停止并上报 |
| 403 | 需要管理员权限，或缺少 `X-Requested-With` | 补头；权限不足则换流程，禁止尝试绕过 |
| 404 | 接口不存在 | 检查路径拼写，不要猜端点 |
| 405 | 方法不受支持（响应头含 `Allow`） | 按 `Allow` 改方法 |
| 409 | 并发更新冲突、重复入库/重复登记、资料处理中 | 等待并读取最新状态后重试，不要盲目循环 |
| 415 | 请求内容类型不受支持 | 改 `Content-Type` |
| 429 | 公开接口限流（每 IP 每动作 10 分钟 20 次） | 退避 ≥ 10 分钟，或换动作 |
| 500 | 服务端未预期错误 | 采集时间点 + 请求摘要，退避重试 ≤ 2 次 |
| 503 | 问答线程池队列满（core 4 / max 8 / queue 20） | **退避重试**：1s → 2s → 4s，最多 3 次 |

### 3.3 退避纪律

- 统一指数退避：`delay = 1s * 2^(n-1)`，上限 3 次；`429` 不受此约束，按 10 分钟窗口处理。
- 禁止对同一端点做无间隔重试风暴；并发上限：问答 ≤ 2 路，上传/重建资料 **串行**。
- 任何 `5xx` 连续 3 次失败 → 停止本任务，向人类报告，不要继续制造负载。

---

## 4. 身份与会话规则

### 4.1 登录

```http
POST /api/auth/login
Content-Type: application/json
X-Requested-With: CampusQA

{ "username": "student", "password": "Student@123456" }
```

成功：`200` + `Set-Cookie: campus_session=...; HttpOnly; SameSite=Strict; Path=/api; Max-Age=28800`，`data = { id, username, realName, role }`。

- JWT 有效期 **8 小时**；服务端 `auth_session` 只存令牌 SHA-256 摘要，**每次请求同时核验令牌、会话、账号状态**。
- 每次登录独立签发；退出只撤销当前会话，同账号其他会话仍有效。
- 会话失效只会表现为 `401`，不会返回"令牌过期"细节。

### 4.2 会话维护

```http
GET  /api/auth/me      → { id, username, realName, role }
POST /api/auth/logout  → 撤销当前会话并清除 Cookie
```

- **角色只能来自服务端会话**。请求体/查询参数里的 `userId`、`role`、`operatorId` 一律不被信任（统计与审计的查询参数只用于筛选，不改身份）。
- 需要登录态的接口，身份由 `campus_session` 推导；学生只能看到自己的会话与工单，管理员可见全部。

### 4.3 你自己开账号（可选）

```http
POST /api/auth/register   { username, password, realName, dept? }   # 公开，限流
POST /api/auth/recover    { username, recoveryCode, newPassword }   # 公开，限流
```

- 密码规则：**≥ 10 个字符，UTF-8 ≤ 72 字节**，不能与旧密码相同。
- `register` / `recover` / `recovery-code` 三个动作按**直连对端 IP** 限流：每动作每 10 分钟 20 次，超限 `429`。**不要用脚本批量注册**。
- 自助注册出来的账号默认是学生角色；管理员账号只能由管理员在 `/api/admin/accounts` 创建。

### 4.4 改密

```http
POST /api/auth/password  { oldPassword, newPassword }
```

成功后**该账号全部会话立即失效**并清除 Cookie，必须用新密码重新登录。AI 不要主动改密，除非人类明确要求。

---

## 5. 端点清单（唯一权威列表）

> 只调用下表端点。表外路径返回 `404`，不要穷举猜测。

### 5.1 认证 `/api/auth`

| 方法 | 路径 | 请求 | 权限 |
|---|---|---|---|
| GET | `/api/auth/info` | — | 公开 |
| POST | `/api/auth/login` | `{username, password}` | 公开 |
| POST | `/api/auth/register` | `{username, password, realName, dept?}` | 公开（限流） |
| POST | `/api/auth/recover` | `{username, recoveryCode, newPassword}` | 公开（限流） |
| POST | `/api/auth/recovery-code` | `{password}` | 已登录（限流） |
| GET | `/api/auth/me` | — | 已登录 |
| POST | `/api/auth/logout` | — | 已登录 |
| POST | `/api/auth/password` | `{oldPassword, newPassword}` | 已登录 |

### 5.2 问答 `/api/chat`

| 方法 | 路径 | 请求 | 权限 |
|---|---|---|---|
| POST | `/api/chat/ask` | `{question}`（≤2000 字） | 已登录 |
| POST | `/api/chat/stream` | `{question}`，返回 SSE | 已登录 |
| GET | `/api/chat/knowledge-status` | — | 已登录 |

### 5.2.1 游客只读问答 `/api/public/chat`

不需要 Cookie。回答不落库（`messageId` 为 `null`、`persisted: false`），不能直接转工单；要提交工单必须先登录。

| 方法 | 路径 | 请求 | 权限 |
|---|---|---|---|
| POST | `/api/public/chat/ask` | `{question}`（≤2000 字） | 公开（20 次/10 分钟/IP） |
| POST | `/api/public/chat/stream` | `{question}`，返回 SSE | 公开（20 次/10 分钟/IP） |
| GET | `/api/public/chat/knowledge-status` | — | 公开（60 次/10 分钟/IP） |

### 5.3 工单 `/api/ticket`

| 方法 | 路径 | 请求 | 权限 |
|---|---|---|---|
| POST | `/api/ticket` | `{messageId}` 或 `{title, content}` | 已登录 |
| GET | `/api/ticket` | `?status=` | 已登录（学生=本人，管理员=全部，最近 200 条） |
| GET | `/api/ticket/page` | `?page&size&status&keyword` | 已登录 |
| GET | `/api/ticket/{id}` | — | 本人或管理员 |
| POST | `/api/ticket/admin/{id}/start` | — | 管理员 |
| POST | `/api/ticket/admin/{id}/reply` | `{content, resolve}` | 管理员 |
| POST | `/api/ticket/admin/{id}/deposit` | `{title, content, confirmed:true}` | 管理员 |

### 5.4 知识库 `/api/kb`（全部管理员）

| 方法 | 路径 | 请求 |
|---|---|---|
| GET | `/api/kb/documents` | — |
| POST | `/api/kb/upload` | `multipart/form-data`，字段 `file` |
| GET | `/api/kb/documents/{id}/chunks` | —（不含向量） |
| DELETE | `/api/kb/documents/{id}` | — |
| POST | `/api/kb/documents/{id}/reindex` | — |
| POST | `/api/kb/search-test` | `{question, strategy:"VECTOR"\|"KEYWORD", topK?:1-20}` |
| POST | `/api/kb/eval/run` | `{strategy, topK?, cases:[{question, expectedChunkId}]}`，1–100 条 |
| GET | `/api/kb/eval/stats` | — |
| GET | `/api/kb/eval/logs` | `?strategy=VECTOR\|KEYWORD&limit=1-200` |

### 5.5 管理 `/api/admin/*`（全部管理员）

| 方法 | 路径 | 请求 |
|---|---|---|
| GET | `/api/admin/accounts` | `?page&size&keyword&role&status` |
| POST | `/api/admin/accounts` | `{username, password(10-72), realName, dept?, role}` |
| PUT | `/api/admin/accounts/{id}` | `{realName, dept?, role, status:0\|1}` |
| POST | `/api/admin/accounts/{id}/recovery-code` | `{confirmed:true}` |
| GET | `/api/admin/accounts/audit` | `?page&size&userId&operatorId&action` |
| GET | `/api/admin/statistics` | `?days=7\|30`（其它值 `400`） |

### 5.6 系统 `/api/system`（管理员）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/system/status` | 模式、数据库、模型名、域名、索引统计，**不返回密钥** |
| POST | `/api/system/check-models` | 发两条固定短文本验证向量/对话接口，**真实模式可能产生少量费用** |

---

## 6. 问答接口契约

### 6.1 非流式

```http
POST /api/chat/ask
Content-Type: application/json
X-Requested-With: CampusQA

{ "question": "星河观测站周末预约办法是什么？" }
```

```json
{ "code": 200, "msg": "success", "data": {
    "messageId": 128, "sessionId": 42,
    "answer": "……",
    "fallback": false, "demo": true,
    "latencyMs": 1830,
    "fallbackReason": null,
    "modelInvoked": true,
    "references": [ { "chunkId": 17, "docName": "示例资料.txt", "page": null, "preview": "……" } ]
} }
```

### 6.2 流式（SSE）

```http
POST /api/chat/stream
Accept: text/event-stream
Content-Type: application/json
X-Requested-With: CampusQA
```

- 单连接超时 **120 秒**；超时或断开都会终止后续生成回调。
- 认证走同源 Cookie，**绝不把令牌写进 URL 或 query**。

事件序列与字段：

| 事件 | data | 说明 |
|---|---|---|
| `references` | `[{chunkId, docName, page, preview}]` | 先到，命中的资料块 |
| `token` | `{delta:"增量文本"}` | 可多次，**只是增量** |
| `done` | 见下 | 完成，含最终答案 |
| `failure` | `{message:"错误信息"}` | 本次没有完整回答 |

`done` 的 data：

```json
{ "messageId":128, "sessionId":42, "answer":"最终完整答案",
  "fallback":false, "demo":true, "latencyMs":1830,
  "fallbackReason":null, "modelInvoked":true,
  "references":[ ... ] }
```

### 6.3 判读规则（重要）

1. **一律以 `done.answer` 为最终答案**。已收到的 `token` 文本可能被替换（例如引用校验失败时）。
2. `fallback=true` 表示**建议人工核实**，**不代表已经创建工单**。
3. `fallbackReason` 语义：

| 值 | 含义 | 你的处理 |
|---|---|---|
| `NO_MATCH` | 没有命中资料 | 告知资料不足，建议提交工单 |
| `INSUFFICIENT_CONTENT` | 命中但内容不足 | 同上，且不要补写外部知识 |
| `MODEL_UNAVAILABLE` | 模型服务失败 | 可提示稍后重试，不要归因于"学校规定没写" |
| `INVALID_CITATION` | 真模型答案缺引用或引用编号不属于本次资料 | 丢弃已流出文本，改用 `done.answer` |
| `null` | 正常 | 仍建议标注引用来源 |

4. `modelInvoked=false` 表示本次没有真正调用大模型；此时 `answer` 是兜底文本。
5. `latencyMs` 是"检索到保存完成"的总耗时，**不是首 token 延迟**，不要当性能指标写进论文。
6. 只有保存成功才会发 `done`；会话、问题、回答在同一短事务里提交，失败则全部回滚。
7. 编号校验通过**不代表事实正确**。凡对外转述，必须带上 `docName`（+ 有则 `page`）。

### 6.4 资料覆盖度

```http
GET /api/chat/knowledge-status
```

返回可用资料数量、目录、演示用途标记与推荐问题。**回答"能不能答"之前先看它**，不要凭空承诺覆盖范围。

---

## 7. 给 AI 的行为规则（MUST / SHOULD / MUST NOT）

### R1 演示模式标注（MUST）

`/api/auth/info` 或问答结果里 `demo=true` 时，你的输出**必须**包含类似说明：

> 当前为演示模式：使用本地字符二元组哈希向量与内置虚构示例资料，不能作为学校实际规定。

`localEmbedding=true` 时同样提示"检索未使用语义 Embedding"。

### R2 引用纪律（MUST）

- 只引用 `references` / `done.references` 里出现过的 `chunkId`、`docName`、`page`、`preview`。
- **禁止编造**资料名、页码、编号、链接。
- 引用内容只能转述，不得改写关键数字与期限。

### R3 身份与越权（MUST NOT）

- 不尝试以他人身份操作；不构造 `userId`/`role` 参数冒用身份。
- 不访问非本人会话与工单详情；`403` 后停止，不做绕过尝试（含路径分号、大小写、重复编码等）。
- 修改类操作（改密、删资料、回复工单）仅在人类明确指示时执行。

### R4 负载纪律（MUST）

- 问答并发 ≤ 2；上传、`reindex`、`eval/run` **串行**。
- `503`/`500` 按 §3.3 退避；`429` 停 10 分钟。
- **不做**压力测试、批量注册、批量上传、字典遍历。

### R5 工单纪律（MUST）

- 仅在学生确认"未解决"后提交；问答转工单用 `{messageId}` 而不是复制正文，避免丢失引用。
- 同一 `messageId` 不要重复提交（重复登记返回 `409`）。
- 已解决（`RESOLVED`）的工单不能再回复；锁冲突 `409` 时先重新读取状态。
- 知识入库 `deposit` 必须 `confirmed:true`，且只由管理员执行。

### R6 数据与隐私（MUST NOT）

- 不在日志、URL、错误上报里写入 `password`、`recoveryCode`、Cookie/令牌、API Key。
- 不把工单正文、学生姓名、审计记录发到外部服务。
- 上传前确认是**公开校园资料**；`TXT` 或**文字版 PDF**，≤10MB，单文档 ≤100 万字，PDF ≤300 页，≤5000 个片段。

### R7 口径纪律（MUST）

- 检索评估指标（Top-1 / Top-3 / MRR）来自 `qa_eval_log`，样本少时不得外推。
- 拒答阈值是**检索分数阈值**，不是答案正确率；不得把它写成"模型准确率"。
- 演示模式数据、内置虚构资料**不能**作为论文实验数据。

### R8 失败即上报（SHOULD）

连续失败、`5xx`、`403`、`409` 无法自愈时，向人类报告：时间、端点、HTTP 状态、`msg`、请求摘要（脱敏），然后停止。

---

## 8. 参考客户端（可直接复制）

### 8.1 Python（带 Cookie 会话 + SSE 解析）

```python
import json
import requests

BASE = "http://127.0.0.1:8080"
HEADERS = {"X-Requested-With": "CampusQA"}

s = requests.Session()
s.headers.update(HEADERS)

info = s.get(f"{BASE}/api/auth/info").json()["data"]
demo = bool(info.get("demo"))

r = s.post(f"{BASE}/api/auth/login", json={"username": "student", "password": "Student@123456"})
r.raise_for_status()
role = r.json()["data"]["role"]

def ask_stream(question: str):
    """生成器：yield ('references'|'token'|'done'|'failure', data)"""
    with s.post(f"{BASE}/api/chat/stream",
                json={"question": question},
                headers={"Accept": "text/event-stream"},
                stream=True, timeout=130) as resp:
        resp.raise_for_status()
        event, buf, data_lines = None, "", []
        for raw in resp.iter_lines(decode_unicode=True):
            line = raw or ""
            if line.startswith("event:"):
                event = line[6:].strip()
            elif line.startswith("data:"):
                data_lines.append(line[5:].strip())
            elif line == "":                       # 空行 = 一个事件结束
                if event and data_lines:
                    yield event, json.loads("\n".join(data_lines))
                event, data_lines = None, []
        # 末尾可能没有空行，补一次
        if event and data_lines:
            yield event, json.loads("\n".join(data_lines))

final = None
for name, payload in ask_stream("图书馆周末开放时间是什么？"):
    if name == "references":
        refs = payload                      # [{chunkId, docName, page, preview}]
    elif name == "token":
        pass                                # 只做打字机效果，不要落库
    elif name == "done":
        final = payload                     # 以 answer 为准
    elif name == "failure":
        raise RuntimeError(payload["message"])

answer = final["answer"]
if demo:
    answer += "\n\n（当前为演示模式：内置虚构示例资料，不代表学校实际规定。）"

s.post(f"{BASE}/api/auth/logout")
```

### 8.2 curl（排查用）

```bash
BASE=http://127.0.0.1:8080
curl -s "$BASE/api/auth/info"
curl -s -c jar.txt -H 'Content-Type: application/json' -H 'X-Requested-With: CampusQA' \
     -d '{"username":"student","password":"Student@123456"}' "$BASE/api/auth/login"
curl -s -b jar.txt -H 'Content-Type: application/json' -H 'X-Requested-With: CampusQA' \
     -d '{"question":"校园卡丢了怎么办"}' "$BASE/api/chat/ask"
curl -s -b jar.txt -N -H 'Accept: text/event-stream' -H 'Content-Type: application/json' \
     -H 'X-Requested-With: CampusQA' -d '{"question":"图书馆怎么借书"}' "$BASE/api/chat/stream"
curl -s -b jar.txt "$BASE/api/ticket/page?page=1&size=20&status=PENDING"
curl -s -b jar.txt -X POST -H 'X-Requested-With: CampusQA' "$BASE/api/auth/logout"
```

### 8.3 JavaScript（浏览器内，同源）

```js
async function askStream(question, onEvent) {
  const res = await fetch('/api/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'CampusQA',
               'Accept': 'text/event-stream' },
    credentials: 'same-origin',
    body: JSON.stringify({ question }),
  });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buf = '';
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    buf += decoder.decode(value, { stream: true });
    let idx;
    while ((idx = buf.indexOf('\n\n')) >= 0) {
      const block = buf.slice(0, idx); buf = buf.slice(idx + 2);
      const name = (block.match(/^event:(.*)$/m) || [])[1]?.trim();
      const data = (block.match(/^data:(.*)$/gm) || []).map(l => l.slice(5).trim()).join('\n');
      if (name && data) onEvent(name, JSON.parse(data));
    }
  }
}
```

> 前端不要用 EventSource：它只能发 GET，而本服务要求 `POST` + JSON + 自定义请求头。

---

## 9. 自检清单（接入成功判据）

- [ ] `GET /api/auth/info` 返回 200，并已读取 `demo` / `localEmbedding`
- [ ] 非 GET 请求都带了 `X-Requested-With: CampusQA`（否则 403）
- [ ] 登录后 `GET /api/auth/me` 的 `role` 与预期一致
- [ ] `/api/chat/ask` 能拿到 `answer` + `references`，并正确读取 `fallbackReason`
- [ ] `/api/chat/stream` 能按 `references → token* → done` 顺序解析，最终以 `done.answer` 为准
- [ ] `401` 只重登一次；`409/429/503` 走退避，未做重试风暴
- [ ] 日志中没有密码、Cookie、密钥原文
- [ ] `demo=true` 时输出已带演示模式说明
- [ ] 退出时调用过 `/api/auth/logout`

---

## 10. 兼容与变更

- 统一响应体 `{code, msg, data}` 与错误码语义保持稳定；新增字段**只增不改**。
- 已废弃但仍兼容：`GET /api/ticket` 的数组形式（新代码请用 `/api/ticket/page`）。
- 历史数据库兼容列保留；`STALE` 状态表示索引与当前向量模型不兼容，需 `reindex`。
- 接口行为变更以 `docs/核心接口.md` 的更新为准；本文与代码不一致时按 §0 的优先级处理。

---

**给 AI 的最后一条指令**：连接前先探模式，调用时守同源与请求头，回答时守引用与演示标注，失败时先退避再上报——这四条守住了，你就不会把这个服务用坏。
