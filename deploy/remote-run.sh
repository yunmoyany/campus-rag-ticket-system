#!/usr/bin/env bash
# 服务器端一键部署：装 Docker -> 生成 .env -> 构建镜像 -> 起容器 -> 健康检查
# 已在 deploy.ps1 里自动调用；也可以 SSH 进服务器手动执行：
#   sudo bash /opt/campus-qa/deploy/remote-run.sh
#   sudo HTTP_PORT=8080 bash /opt/campus-qa/deploy/remote-run.sh   # 指定对外端口
set -Eeuo pipefail

APP_DIR=$(cd "$(dirname "$0")/.." && pwd)
SKIP_DOCKER="${SKIP_DOCKER:-0}"
NO_BUILD="${NO_BUILD:-0}"
PORT_OVERRIDE="${HTTP_PORT:-}"
COMPOSE_FILE="deploy/docker-compose.yml"

log() { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
die() { printf '\033[1;31m[失败] %s\033[0m\n' "$*" >&2; exit 1; }

if [ "$(id -u)" -ne 0 ]; then
  log "需要 root，改用 sudo 重跑"
  exec sudo -E bash "$0" "$@"
fi

cd "$APP_DIR"
[ -d backend/src ] || die "目录结构不正确：$APP_DIR 下没有 backend/src"
[ -f "$COMPOSE_FILE" ] || die "缺少 $COMPOSE_FILE"

# ---------- 1. Docker ----------
MIRROR="${MIRROR:-}"
if [ "$SKIP_DOCKER" != "1" ]; then
  if [ -n "$MIRROR" ]; then
    bash deploy/install-docker.sh --mirror "$MIRROR"
  else
    bash deploy/install-docker.sh
  fi
fi
docker info >/dev/null 2>&1 || die "Docker 不可用，请先 bash deploy/install-docker.sh"
docker compose version >/dev/null 2>&1 || die "缺少 docker compose v2 插件"

# ---------- 2. 环境变量 ----------
[ -f deploy/.env ] || bash deploy/init-env.sh
if [ -n "$PORT_OVERRIDE" ]; then
  if grep -qE '^HTTP_PORT=' deploy/.env; then
    sed -i "s/^HTTP_PORT=.*/HTTP_PORT=${PORT_OVERRIDE}/" deploy/.env
  else
    printf 'HTTP_PORT=%s\n' "$PORT_OVERRIDE" >> deploy/.env
  fi
fi
grep -qE '^HTTP_PORT=' deploy/.env || printf 'HTTP_PORT=80\n' >> deploy/.env
grep -E '^(HTTP_PORT|DB_NAME|DB_USER|COOKIE_SECURE|CHAT_MODEL|EMBED_MODEL)=' deploy/.env || true

# ---------- 3. 构建并启动 ----------
export DOCKER_BUILDKIT=1
export COMPOSE_DOCKER_CLI_BUILD=1
if [ "$NO_BUILD" = "1" ]; then
  log "跳过构建，直接用已有镜像启动"
  docker compose -f "$COMPOSE_FILE" up -d
else
  log "构建镜像并启动（首次会拉基础镜像 + 编译前后端，约 3~10 分钟）"
  docker compose -f "$COMPOSE_FILE" up -d --build
fi

# ---------- 4. 健康检查 ----------
PORT_NOW=$(grep -E '^HTTP_PORT=' deploy/.env | tail -n1 | cut -d= -f2)
log "等待服务就绪（本机端口 $PORT_NOW）"
ok=0
for _ in $(seq 1 60); do
  if curl -fsS "http://127.0.0.1:${PORT_NOW}/healthz" >/dev/null 2>&1; then ok=1; break; fi
  sleep 3
  printf '.'
done
echo

docker compose -f "$COMPOSE_FILE" ps

if [ "$ok" -ne 1 ]; then
  echo
  echo "---- backend 最近 60 行日志 ----"
  docker compose -f "$COMPOSE_FILE" logs --tail=60 backend || true
  echo "---- mysql 最近 30 行日志 ----"
  docker compose -f "$COMPOSE_FILE" logs --tail=30 mysql || true
  die "服务未在 180 秒内就绪，请按上面的日志排查"
fi

if docker ps --filter name=campus-qa-backend --format '{{.Status}}' | grep -qi 'unhealthy'; then
  docker compose -f "$COMPOSE_FILE" logs --tail=60 backend || true
  die "backend 容器状态 unhealthy"
fi

IP_GUESS=$(hostname -I 2>/dev/null | awk '{print $1}')
ADMIN_PASS=$(grep -E '^ADMIN_PASSWORD=' deploy/.env | tail -n1 | cut -d= -f2-)
STUDENT_PASS=$(grep -E '^STUDENT_PASSWORD=' deploy/.env | tail -n1 | cut -d= -f2-)

cat <<EOF

部署完成
  访问地址：http://${IP_GUESS:-<服务器IP>}:${PORT_NOW}/
  管理员  ：admin   / ${ADMIN_PASS}
  学生    ：student / ${STUDENT_PASS}

常用命令：
  docker compose -f $COMPOSE_FILE logs -f backend      # 后端日志（首次启动会建表、初始化账号）
  docker compose -f $COMPOSE_FILE restart backend      # 改完 .env 后重启
  docker compose -f $COMPOSE_FILE down                  # 停服务（数据在命名卷，不丢）
  docker compose -f $COMPOSE_FILE up -d --build         # 更新代码后重新部署
EOF
