# 域名上线与正式 HTTPS

适用当前线上环境：华为云 ECS `YOUR_SERVER_IP`（`hcss-ecs-9aeb`），容器 `campus-web`（nginx 1.27，80/443）→ `campus-app` → `campus-mysql` / `campus-redis`。

> **2026-11-12 已落地**：线上对外地址已从 `https://YOUR_SERVER_IP/`（IP + 自签证书，浏览器报"不安全"）
> 切换为 **https://www.example.edu.cn/**（Let's Encrypt 正式证书，HTTP 与旧 IP 均 301 跳转）。
> 落地记录与实测结果见文末第 12 节；其他章节保留为可复现的通用流程（换域名、换机器时照做）。

IP + 自签证书阶段的问题是：IP 签不出受信任证书，浏览器必然提示"不安全"。
Domain 买好、备案通过之后，要做的只有四件事：**解析 → 备案接入确认 → 签证书 → 换 nginx 配置**。
签证书和换配置已经脚本化了，实际动手只有一条命令。

---

## 0. 需要准备的信息

| 项 | 例子 | 说明 |
|---|---|---|
| 域名 | `campus.example.edu.cn` | 裸域；`www.` 会自动一起签 |
| 邮箱 | `you@example.com` | ACME 账号与证书到期提醒，不是敏感信息 |
| 服务器公网 IP | `YOUR_SERVER_IP` | 已确认，A 记录指向它 |

---

## 1. DNS 解析（在买域名的服务商控制台做）

加两条 **A 记录**，都指向 `YOUR_SERVER_IP`：

| 主机记录 | 类型 | 值 | TTL |
|---|---|---|---|
| `@`（或留空） | A | YOUR_SERVER_IP | 600 |
| `www` | A | YOUR_SERVER_IP | 600 |

生效验证（本机或服务器都行）：

```powershell
dig +short A 你的域名
# 期望输出：YOUR_SERVER_IP
```

> 不要开 CDN / 云解析代理（橙云）后再申请证书：代理会把 80 端口挑战请求转走，HTTP-01 验证失败。
> 想用 CDN 就先把证书签下来、再上 CDN，或改用 DNS-01 方式（acme.sh 支持华为云 DNS API）。

---

## 2. 备案接入确认（最容易被漏掉的一步）

"备案成功"有两种情况，处理完全不同：

- **在华为云备的案、且备案时填的就是这台 ECS** → 直接可用，跳过本节。
- **在别的服务商（阿里云/腾讯云/新网…）备的案** → 域名指向华为云服务器属于跨服务商，必须在 **华为云控制台 → 备案 → 新增接入**，把这个域名接入到这台 ECS 所在的账号。接入通过前，80 端口会被拦成备案提示页，表现就是"证书签发失败/网站打不开但 DNS 是对的"。

自查：

```bash
# 服务器上，看 80 端口对外返回的是不是我们自己的站点
curl -s -o /dev/null -w '%{http_code}\n' -H 'Host: 你的域名' http://127.0.0.1/
curl -sI http://你的域名/ | head -3      # 从本机跑，看是不是备案拦截页
```

---

## 3. 安全组与防火墙

已有 `443` 在跑，说明华为云安全组和 ufw 的 80/443 都是通的；**换域名不需要改端口**。
若这台机器是新开的，需要：控制台安全组入方向放行 TCP `80`、`443`（源 `0.0.0.0/0`）。

---

## 4. 一条命令切换（推荐）

脚本已随仓库提供：`deploy/setup-domain.sh` + 模板 `deploy/nginx-domain.conf`。
把它们放到服务器 `/opt/campus-qa/domain-setup/`，然后：

```bash
bash /opt/campus-qa/domain-setup/setup-domain.sh \
     --domain 你的域名 \
     --email 你的邮箱
```

脚本按顺序做什么：

1. 检查 root / docker / `campus-web` 容器 / 模板；
2. 查 `dig +short A 你的域名` 是否等于本机公网 IP（不一致会拒绝，确认无误可 `--force`）；
3. **webroot 预检**：往 `/opt/campus-qa/web/.well-known/acme-challenge/` 写一个探针文件，
   用 `Host: 你的域名` 请求 `127.0.0.1` 看 nginx 能否原样吐回来；
4. 装 `acme.sh`（已装则复用；`get.acme.sh` 不通时自动走 gitee 镜像）；
5. `--issue --webroot /opt/campus-qa/web -d 域名 -d www.域名 --keylength ec-256`；
6. `--install-cert` 把证书放到 `/opt/campus-qa/nginx/certs/{fullchain.pem,privkey.pem}`，
   并把续期后的动作注册成 `docker exec campus-web nginx -s reload`；
7. 备份旧配置 → 渲染 `nginx-domain.conf` → `docker exec campus-web nginx -t` 校验 → reload
   （**`nginx -t` 失败会立刻把旧配置写回**，站点不会半死）；
8. 本地验证 HTTP 301、HTTPS `/healthz` 200、`/api/system/status`、证书到期日与 SAN；
9. 兜底检查 `acme.sh --cron` 定时任务。

为什么不需要停容器、不需要额外挂载：`campus-web` 把宿主机 `./web` 挂到 `/usr/share/nginx/html`（只读），
宿主机往 `web/.well-known/acme-challenge/` 写文件，容器内的 nginx 立刻就能作为静态文件返回。
`deploy/server-deploy.sh` 会清空 `web/` 内容，但 acme.sh 每次续期都会自己重建挑战目录，不受影响。

---

## 5. 手工等价流程（排错时用，脚本跑挂了照这个重做）

```bash
# 1) 装 acme.sh
curl -sS https://get.acme.sh | sh -s email=你的邮箱
~/.acme.sh/acme.sh --set-default-ca --server letsencrypt

# 2) 签发（webroot 指向 nginx 的静态根在宿主机的位置）
mkdir -p /opt/campus-qa/web/.well-known/acme-challenge
~/.acme.sh/acme.sh --issue --webroot /opt/campus-qa/web \
    -d 你的域名 -d www.你的域名 --keylength ec-256

# 3) 安装证书 + 注册 reload
~/.acme.sh/acme.sh --install-cert -d 你的域名 --ecc \
    --key-file       /opt/campus-qa/nginx/certs/privkey.pem \
    --fullchain-file /opt/campus-qa/nginx/certs/fullchain.pem \
    --reloadcmd      "docker exec campus-web nginx -s reload"
chmod 600 /opt/campus-qa/nginx/certs/privkey.pem

# 4) 换配置（渲染模板 → 就地覆盖，不要 mv 换 inode）
cp -p /opt/campus-qa/nginx/default.conf /opt/campus-qa/nginx/default.conf.bak-$(date +%F-%H%M%S)
sed -e 's|__SERVER_NAMES__|www.你的域名 你的域名|g' -e 's|__PRIMARY__|www.你的域名|g' \
    /opt/campus-qa/domain-setup/nginx-domain.conf > /tmp/new.conf
cat /tmp/new.conf > /opt/campus-qa/nginx/default.conf
docker exec campus-web nginx -t && docker exec campus-web nginx -s reload
```

新配置的三个 server 行为：

| 请求 | 结果 |
|---|---|
| `http://你的域名/` | 301 → `https://你的域名/...` |
| `http://YOUR_SERVER_IP/`（旧链接） | 301 → `https://你的域名/...`（老书签自动迁移） |
| `http://你的域名/.well-known/acme-challenge/<token>` | 直接返回验证文件（续期用） |
| `https://你的域名/...` | 主站点，证书 `fullchain.pem` |
| `https://YOUR_SERVER_IP/...` | 落 default_server（域名证书），浏览器报域名不匹配，点"继续前往"仍能进 |

---

## 6. 验证清单

```bash
# 证书链受信任（不加 -k，能 200 就说明链没问题）
curl -s -o /dev/null -w '%{http_code}\n' https://你的域名/healthz
# 证书主体与 SAN
echo | openssl s_client -connect 你的域名:443 -servername 你的域名 2>/dev/null \
  | openssl x509 -noout -subject -dates -ext subjectAltName
# HTTP 必须 301
curl -sI http://你的域名/ | head -3
# 证书续期演练（不会真的续，只跑流程）
~/.acme.sh/acme.sh --cron --force
```

浏览器侧逐项过一遍（这是评审最直观的部分）：

1. 地址栏显示锁 + 域名，无"不安全"提示；
2. 登录 admin / student，Cookie 里 `SameSite=Strict; Secure`，`HttpOnly`；
3. 问答页发一个问题，**流式**逐字返回（SSE 不被缓冲）；
4. 上传一份 TXT/PDF 资料，20MB 以内；
5. 提交工单 → 管理员工单工作台回复 → 学生看到已解决；
6. `http://YOUR_SERVER_IP/` 访问会跳到域名（旧链接兼容）。

---

## 7. 续期

- 证书 90 天有效，`acme.sh` 装好时会写 crontab：`17 3 * * * ~/.acme.sh/acme.sh --cron`，剩余 30 天自动续；
- 续期成功后自动执行 `docker exec campus-web nginx -s reload`，不用手工干预；
- 查状态：`~/.acme.sh/acme.sh --list`、`crontab -l | grep acme`；
- 证书文件在 `/opt/campus-qa/nginx/certs/`，属主 root、私钥 600，**不要提交到 Git**（`.gitignore` 已忽略）。

---

## 8. 回滚

```bash
# 回到 IP + 自签证书版（旧证书 server.crt/server.key 一直留着，没有删）
bash /opt/campus-qa/domain-setup/setup-domain.sh --rollback
```

回滚只换 nginx 配置、不删证书；再切回来重跑第 4 节那条命令即可（已签的证书会被 `--force` 复用/重签）。

---

## 9. 常见坑

| 现象 | 原因 | 处理 |
|---|---|---|
| acme.sh 报 `Invalid response ... 404` / timeout | 80 端口没通、备案未接入、CDN 代理了 80 | 按第 2 节确认备案接入；关掉橙云；安全组放行 80 |
| `nginx -t` 报 `cannot load certificate ... fullchain.pem` | 证书没装到 `certs/` 或文件名不符 | 先跑 `--install-cert`，确认两个文件都在 |
| 换完配置整站 403 / 白屏 | 用了 `mv`/`rm` 替换 `default.conf`（单文件 bind mount 换了 inode） | 必须 `cat 新内容 > default.conf` 就地覆盖；`server-deploy.sh` 清 `web/` 目录只清内容也是同一个原因 |
| 浏览器仍显示"不安全" | 还在访问 IP，或旧标签页缓存 | 用域名访问；HSTS 头 `max-age` 已设，刷新后强制 HTTPS |
| 登录后立刻掉登录态 | Cookie `Secure` 但页面走 http | 站点全量 301 到 https 后正常；后端 `application-prod.yml` 已 `app.cookie-secure: true` |
| 证书签下来但浏览器不信任 | 用了 `--staging` | 重跑正式签发（去掉 `--staging`） |
| 服务器不能出网，装不上 acme.sh | 出口被限 | 改用华为云"SSL 证书管理"的免费 DV 证书：DNS 验证 → 下载 Nginx 格式 → 覆盖 `certs/` 里的 `fullchain.pem`/`privkey.pem` → `nginx -s reload`；续期手工做 |

---

## 10. 切换后要同步更新的地方

- `deploy/.env`（服务器 `/opt/campus-qa/.env`）加两行，`server-deploy.sh` 的健康检查会读它：

  ```bash
  DOMAIN=你的域名
  SITE_URL=https://你的域名
  ```

- 服务器上手工跑部署脚本时也可以直接：`PUBLIC_URL=https://你的域名 bash /opt/campus-qa/repo/deploy/server-deploy.sh`
- 对外材料里的访问地址：`README.md`、`docs/服务器部署说明.md`、任务书/论文/答辩 PPT 中的 `https://YOUR_SERVER_IP/` 全部改成 `https://你的域名/`。

---

## 11. 和现有部署流程的关系

- **日常发版流程不变**：`git push` → 服务器 `bash /opt/campus-qa/repo/deploy/server-deploy.sh`。
  该脚本只替换 `app/app.jar` 和 `web/` 内容，**不碰 `nginx/default.conf` 与 `nginx/certs/`**，所以域名配置在发版后依然有效。
- 如果哪天误把 `default.conf` 覆盖回 IP 版，跑一次 `setup-domain.sh`（证书已存在，会很快）或 `--rollback` 前先备份的 `.bak-*` 就能回来。
- 仓库里两份 nginx 配置各管一摊：
  - `deploy/nginx-online.conf` —— IP + 自签证书版（历史，回滚用）；
  - `deploy/nginx-domain.conf` —— 域名 + 正式证书版（当前目标，`__SERVER_NAMES__` / `__PRIMARY__` 占位）。

---

## 12. 本次落地记录（2026-11-12）

### 12.1 输入条件

| 项 | 值 |
|---|---|
| 域名 | `www.example.edu.cn`（A 记录 → `YOUR_SERVER_IP`，TTL 300，本地与服务器解析一致） |
| 裸域 `example.edu.cn` | **无 A 记录**，因此未签进证书（脚本自动跳过并告警） |
| ACME 账号邮箱 | `acme@hhhyun.icu`（仅用于到期提醒，后续可在 acme.sh 里改） |
| 出网连通性 | `get.acme.sh` / `github.com` / `raw.githubusercontent.com` / `gitee.com` / Let's Encrypt 目录接口全部 200 |

### 12.2 实际执行的两条命令

```bash
# 1) 签发证书 + 安装证书 + 切 nginx 配置（13:49:57 完成）
bash /opt/campus-qa/domain-setup/setup-domain.sh \
     --domain www.example.edu.cn --email acme@hhhyun.icu

# 2) 补上 HTTPS 侧的 /healthz（原来只会回退 index.html，是假 200），复用证书不重签
bash /opt/campus-qa/domain-setup/setup-domain.sh \
     --domain www.example.edu.cn --conf-only
```

### 12.3 产物

| 路径 | 内容 |
|---|---|
| `/opt/campus-qa/nginx/certs/fullchain.pem` | Let's Encrypt 完整链，有效期至 **2027-02-10** |
| `/opt/campus-qa/nginx/certs/privkey.pem` | 私钥（600） |
| `/opt/campus-qa/nginx/default.conf` | 渲染后的域名版配置 |
| `/opt/campus-qa/nginx/default.conf.bak-20261112-134957` | 切换前的 IP 自签版（第一次签发时） |
| `/opt/campus-qa/nginx/default.conf.bak-20261112-135026` | 切换前的版本（补 /healthz 前） |
| `/opt/campus-qa/.env` | 新增 `DOMAIN=` 与 `SITE_URL=https://www.example.edu.cn`，`server-deploy.sh` 健康检查改打这个地址 |
| `/root/.acme.sh/` | acme.sh 主体与 `www.example.edu.cn_ecc/` 证书目录；crontab 已有 `--cron` |

### 12.4 公网实测（从本机 curl，非服务器本机）

```
https://www.example.edu.cn/            200，HTML 正常（<title>知校园 · 校园咨询服务</title>）
https://www.example.edu.cn/healthz     ok（真健康检查，非 index.html）
https://www.example.edu.cn/assets/…    200（1.1 MB 主包）
https://www.example.edu.cn/api/system/status  401（未登录，符合预期；纠错头正确）
http://www.example.edu.cn/             301 → https://www.example.edu.cn/
http://YOUR_SERVER_IP/                       301 → https://www.example.edu.cn/（旧链接兼容）
证书链                                       curl 不加 -k 直接 200，浏览器无警告
TLS / ALPN                                   TLSv1.3 + TLS_AES_256_GCM_SHA384，ALPN 协商为 h2（HTTP/2 生效）
证书详情                                     subject=CN=www.example.edu.cn，issuer=Let's Encrypt YE1，2026-11-12 → 2027-02-10
响应头                                       Strict-Transport-Security / X-Frame-Options / X-Content-Type-Options / Referrer-Policy 齐全
真实浏览器（Chromium）                        首页正常渲染，导航 /chat /tickets /修改密码 /恢复码 均在
```

### 12.5 还没做的两件事（需要你在控制台点）

1. **裸域解析**：想用 `https://example.edu.cn/`（不带 www），去 DNS 加一条 `@` A 记录指向 `YOUR_SERVER_IP`，
   等 `dig` 生效后重跑 12.2 的第 1 条命令（会重签，把裸域并入同一张证书），配置里 `server_name` 也会自动多一项。
2. **备案接入核对**：公网 80 现在能正常 301，说明当前链路没被备案拦截；但请确认华为云「备案」里该域名的接入
   信息确实指向这台 ECS，否则换域名/换机器时容易再踩。

