# 服务器 Docker 部署（远程安装 + 上线）

把本毕设（Spring Boot 3 后端 + Vue 3 前端 + MySQL 8）整套塞进 Docker，在 Linux 服务器上一键跑起来。
前端 Nginx 静态托管，`/api` 反向代理到后端（SSE 已关缓冲），MySQL 数据与上传资料都在命名卷里。

```
浏览器 ──▶ frontend(Nginx:80) ──/api──▶ backend(Spring Boot:8080) ──▶ mysql:3306
```

## 1. 服务器要求

| 项 | 要求 |
|---|---|
| 系统 | Ubuntu 20.04+/Debian 11+，或 CentOS 7+/Alma/Rocky，或阿里云/腾讯云 Linux |
| 配置 | 建议 2 核 4G 起（首次构建要跑 Maven + Vite；1 核 2G 需加 swap） |
| 磁盘 | ≥ 15G 可用（镜像 + Maven 依赖 + MySQL 数据） |
| 网络 | 能访问 `get.docker.com` 与镜像加速站；云服务器安全组放行 80（或你自定义的端口） |
| 账号 | root，或有免密 sudo 的普通用户 |
| 本机 | Windows + PowerShell 7 + OpenSSH 客户端（`ssh`/`scp`，Win10 起自带） |

## 2. 一键部署（推荐）

在仓库根目录：

```powershell
# 密钥登录（推荐，先 ssh-copy-id 或把公钥写进服务器）
.\deploy\deploy.ps1 -Server root@1.2.3.4

# 密码登录：会提示输入两次（scp 一次、ssh 一次）
.\deploy\deploy.ps1 -Server root@1.2.3.4

# 自定义端口 / 自带镜像加速 / 服务器已装好 Docker 只更新代码
.\deploy\deploy.ps1 -Server root@1.2.3.4 -HttpPort 8080
.\deploy\deploy.ps1 -Server root@1.2.3.4 -Mirror https://docker.m.daocloud.io
.\deploy\deploy.ps1 -Server ubuntu@10.0.0.8 -IdentityFile ~\.ssh\id_ed25519 -SkipDockerInstall
```

脚本做的事（顺序）：

1. 校验本机 ssh/scp/tar，探测服务器系统与磁盘；
2. 打包源码（**不含** `node_modules`、`target`、`data`、本地密钥）传到 `/tmp`；
3. 上传并在服务器执行 `/tmp/campus-qa-deploy.sh`：解开到 `/opt/campus-qa`，保留已有 `deploy/.env`；
4. 远程装 Docker Engine + Compose v2（幂等，已装则跳过），写 `/etc/docker/daemon.json`（加速 + 日志轮转）；
5. 首次生成 `deploy/.env`（随机 JWT 密钥、MySQL 口令、管理员/学生初始密码）；
6. `docker compose up -d --build`，等 `/healthz` 通，打印访问地址与账号密码。

常用参数：`-AppDir`（默认 `/opt/campus-qa`）、`-Port`（SSH 端口）、`-NoBuild`、`-DryRun`。

## 3. 手动部署（不想用 PowerShell 脚本）

本机打包上传：

```powershell
tar -czf campus-qa-src.tar.gz backend/pom.xml backend/src frontend/package.json frontend/package-lock.json frontend/index.html frontend/vite.config.js frontend/src deploy README.md
scp campus-qa-src.tar.gz root@1.2.3.4:/tmp/
```

服务器上：

```bash
mkdir -p /opt/campus-qa && tar -xzf /tmp/campus-qa-src.tar.gz -C /opt/campus-qa
cd /opt/campus-qa
sudo bash deploy/install-docker.sh          # 装 Docker + Compose v2
sudo bash deploy/init-env.sh                # 生成 deploy/.env，打印口令
sudo HTTP_PORT=80 bash deploy/remote-run.sh # 构建 + 启动 + 健康检查
```

## 4. 访问与账号

访问 `http://服务器IP:端口/`。账号来自 `deploy/.env`（`init-env.sh` 每次跑都会打印）：

- 管理员：`admin` / `ADMIN_PASSWORD`
- 学生：`student`、`student02` / `STUDENT_PASSWORD`

初始密码只在**库里没有该用户名**时创建，之后改 `.env` 不会改已有账号；改密请走页面「修改密码」。

## 5. 配置

全部在 `/opt/campus-qa/deploy/.env`，改完 `docker compose -f deploy/docker-compose.yml up -d` 生效：

| 变量 | 说明 |
|---|---|
| `HTTP_PORT` | 对外端口，默认 80 |
| `JWT_SECRET` | ≥32 字节随机串，**别改**（改了所有人都掉登录） |
| `ADMIN_PASSWORD` / `STUDENT_PASSWORD` | 初始账号密码（首次启动有效） |
| `LLM_API_KEY` / `EMBED_API_KEY` | 对话/向量模型密钥；不填能在页面看到「模型未配置」 |
| `CHAT_MODEL` / `EMBED_MODEL` / `EMBED_DIM` | 模型名与维度；换向量模型必须重建全部资料索引 |
| `COOKIE_SECURE` | 走 HTTPS 时设 `true` |
| `MAVEN_MIRROR` / `NPM_REGISTRY` | 构建加速源 |

MySQL 不对外映射端口，只在 compose 内网 `mysql:3306` 可达。

## 6. HTTPS / 域名（可选）

后端不直接处理证书，两种做法：

**A. 宿主机 Nginx/Caddy 反代到 80 端口**（最简单，Caddy 自动证书）：

```caddyfile
qa.example.com {
    reverse_proxy 127.0.0.1:80
}
```

**B. 把 compose 的 `HTTP_PORT` 改 `127.0.0.1:8080`**，再让宿主 Nginx 反代到它：

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_buffering off;            # SSE 必须
    proxy_read_timeout 300s;
}
```

上 HTTPS 后记得 `COOKIE_SECURE=true` 并重启，否则登录 Cookie 带不上。

## 7. 数据、备份、更新

```bash
cd /opt/campus-qa

# 备份数据库
docker exec campus-qa-mysql sh -c 'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" campus_qa' > backup-$(date +%F).sql

# 上传的资料文件在命名卷 campus-qa_backend-data，备份卷
docker run --rm -v campus-qa_backend-data:/data -v $PWD:/out alpine tar czf /out/uploads-$(date +%F).tar.gz -C /data .

# 更新代码（重新跑 deploy.ps1 最省事；或服务器上 git pull 后重建）
docker compose -f deploy/docker-compose.yml up -d --build

# 看日志 / 重启 / 停止
docker compose -f deploy/docker-compose.yml logs -f backend
docker compose -f deploy/docker-compose.yml restart backend
docker compose -f deploy/docker-compose.yml down
```

`down` 不会删命名卷；要清库才用 `down -v`（会丢数据）。

## 8. 排错

| 现象 | 处理 |
|---|---|
| 拉基础镜像超时 / `failed to resolve source` | 镜像加速失效。`sudo bash deploy/install-docker.sh --mirror https://docker.m.daocloud.io`，或换阿里云容器镜像服务的专属加速地址 |
| `permission denied while trying to connect to the Docker daemon` | 用 root 执行，或 `sudo usermod -aG docker $USER` 后重新登录 |
| 80 端口起不来 `address already in use` | 宿主已有 Nginx。改 `HTTP_PORT=8080` 或用第 6 节的做法 |
| 后端日志 `Access denied for user` | `.env` 里 `DB_PASSWORD` 与 MySQL 卷里已初始化的密码不一致（改过密码但卷没重建）。恢复原密码，或 `down -v` 后重建（丢数据） |
| 后端日志 `please set ADMIN_PASSWORD` | `.env` 缺 `ADMIN_PASSWORD`/`STUDENT_PASSWORD` 或不足 10 位 |
| 页面能开、登录 401/接口 403 | 检查是否直连了 8080 而不是前端 80；`X-Requested-With` 头由前端统一加，走了别的反代要保留请求头 |
| 问答要等全部结束才出字 | 反代没关 `proxy_buffering`（见 `deploy/nginx.conf` 与第 6 节 B） |
| 构建被 OOM kill | 加 swap，或分两次构建：`docker compose -f deploy/docker-compose.yml build backend` 再 `build frontend` |
| 时间差 8 小时 | 容器已设 `TZ=Asia/Shanghai`；宿主若是 UTC，`timedatectl set-timezone Asia/Shanghai` |

## 9. 只部署演示模式（不用 MySQL，最快）

只想给答辩演示、不要 MySQL 的话，改 `deploy/docker-compose.yml` 里 backend 的环境变量：

```yaml
environment:
  SPRING_PROFILES_ACTIVE: demo
  # 其余 DB_* / ADMIN_PASSWORD 等可删
```

`demo` 用 H2 文件库（在 `backend-data` 卷里），内置虚构演示资料，账号固定 `Admin@123456` / `Student@123456`，不需要 MySQL 与任何 API Key。
文件结构不用改，`docker compose -f deploy/docker-compose.yml up -d --build` 即可。

## 10. Docker 直接构建（本机已装 Docker 时）

```powershell
Copy-Item deploy\.env.example deploy\.env   # 把 CHANGE_ME 换成真实值
docker compose -f deploy/docker-compose.yml up -d --build
# 访问 http://localhost/
```
