#!/usr/bin/env bash
# ============================================================
# 服务器端 Git 部署：git pull -> 构建 jar 与前端 dist -> 替换 -> 重启 -> 健康检查
# 构建失败不动线上；替换后健康检查失败自动回滚到上一版。
#
# 用法（服务器上，root）：
#   bash /opt/campus-qa/repo/deploy/server-deploy.sh              # 拉取 + 构建 + 部署
#   bash /opt/campus-qa/repo/deploy/server-deploy.sh --no-pull    # 不拉代码，直接构建
#   bash /opt/campus-qa/repo/deploy/server-deploy.sh --skip-build # 只重启，不构建
#   bash /opt/campus-qa/repo/deploy/server-deploy.sh --rollback   # 回滚到上一次部署
#
# 目录约定：
#   /opt/campus-qa/repo   git clone 的源码（本脚本所在仓库）
#   /opt/campus-qa        运行目录：app/app.jar、web/、docker-compose.yml、.env
# ============================================================
set -Eeuo pipefail

REPO_DIR="${REPO_DIR:-/opt/campus-qa/repo}"
RUN_DIR="${RUN_DIR:-/opt/campus-qa}"
BACKUP_ROOT="$RUN_DIR/backups"
COMPOSE="$RUN_DIR/docker-compose.yml"
MAVEN_IMAGE="${MAVEN_IMAGE:-maven:3.9-eclipse-temurin-17}"
NODE_IMAGE="${NODE_IMAGE:-node:20-alpine}"
M2_VOLUME="${M2_VOLUME:-campus-qa-m2}"
# 健康检查地址：优先 PUBLIC_URL，其次运行目录 .env 里的 SITE_URL（域名上线后由
# setup-domain.sh 提示写入），最后回退本机回环。回环地址永远不会因为域名/证书问题误判。
PUBLIC_URL="${PUBLIC_URL:-}"
if [ -z "$PUBLIC_URL" ] && [ -f "$RUN_DIR/.env" ]; then
  PUBLIC_URL=$(grep -E '^SITE_URL=' "$RUN_DIR/.env" | tail -n1 | cut -d= -f2- || true)
fi
PUBLIC_URL="${PUBLIC_URL:-https://127.0.0.1}"

SKIP_PULL=0
SKIP_BUILD=0
ROLLBACK=0

for arg in "$@"; do
  case "$arg" in
    --no-pull)    SKIP_PULL=1 ;;
    --skip-build) SKIP_BUILD=1 ;;
    --rollback)   ROLLBACK=1 ;;
    -h|--help)    sed -n '2,18p' "$0"; exit 0 ;;
    *) echo "未知参数：$arg" >&2; exit 2 ;;
  esac
done

log() { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
ok()  { printf '\033[1;32m[ok]\033[0m %s\n' "$*"; }
warn(){ printf '\033[1;33m[警告]\033[0m %s\n' "$*"; }
die() { printf '\033[1;31m[失败]\033[0m %s\n' "$*" >&2; exit 1; }

[ "$(id -u)" -eq 0 ] || exec sudo -E bash "$0" "$@"
[ -f "$COMPOSE" ] || die "找不到 $COMPOSE"
[ -f "$RUN_DIR/.env" ] || die "找不到 $RUN_DIR/.env（线上密钥）"
command -v docker >/dev/null || die "服务器没有 docker"

rollback_to() {
  local dir="$1"
  [ -f "$dir/app.jar" ] || die "回滚目录缺少 app.jar：$dir"
  cp -f "$dir/app.jar" "$RUN_DIR/app/app.jar"
  if [ -f "$dir/web.tar.gz" ]; then
    replace_web_dir
    tar -xzf "$dir/web.tar.gz" -C "$RUN_DIR/web"
    chmod -R 755 "$RUN_DIR/web"; find "$RUN_DIR/web" -type f -exec chmod 644 {} +
  fi
  docker compose -f "$COMPOSE" restart app >/dev/null
  ok "已回滚到 $dir"
}

# 只清空目录内容，不删除目录本身：web/ 被 nginx 容器 bind mount，
# rm -rf 目录会让容器继续指向已被删除的旧 inode，表现为整站 403。
replace_web_dir() {
  mkdir -p "$RUN_DIR/web"
  find "$RUN_DIR/web" -mindepth 1 -maxdepth 1 -exec rm -rf {} +
}

if [ "$ROLLBACK" = "1" ]; then
  target=$(ls -1d "$BACKUP_ROOT"/deploy-* 2>/dev/null | sort | tail -n1 || true)
  [ -n "$target" ] || die "$BACKUP_ROOT 下没有可回滚的 deploy-* 备份"
  rollback_to "$target"
  exit 0
fi

# ---------------------------------------------------------- 1. 拉代码
cd "$REPO_DIR" || die "找不到源码目录 $REPO_DIR"
if [ "$SKIP_PULL" = "0" ]; then
  log "更新源码（git pull --ff-only）"
  before=$(git rev-parse HEAD)
  git fetch --all --prune -q
  git pull --ff-only
  after=$(git rev-parse HEAD)
  if [ "$before" = "$after" ]; then
    ok "代码无变化（$(git log -1 --pretty='%h %s')）"
  else
    ok "代码更新：${before:0:7} -> ${after:0:7}"
    git --no-pager log --oneline "$before..$after" | sed 's/^/    /'
    # 本脚本自己也被更新过时，bash 仍在读旧文件内容，重新加载后再执行
    if git diff --name-only "$before" "$after" | grep -qx 'deploy/server-deploy.sh'; then
      ok "部署脚本已更新，重新加载"
      reargs=(--no-pull)
      [ "$SKIP_BUILD" = "1" ] && reargs+=(--skip-build)
      exec bash "$REPO_DIR/deploy/server-deploy.sh" "${reargs[@]}"
    fi
  fi
else
  ok "跳过 git pull（当前 $(git log -1 --pretty='%h %s')）"
fi

VERSION=$(git log -1 --pretty='%h %ad' --date=short)

# ---------------------------------------------------------- 2. 构建（失败不影响线上）
# 优先用宿主机工具链（快、不用拉镜像）；没有 JDK/Maven/Node 时回退到 Docker。
have_host_backend() { command -v mvn >/dev/null 2>&1 && command -v java >/dev/null 2>&1; }
have_host_frontend() { command -v npm >/dev/null 2>&1; }

build_backend() {
  if have_host_backend; then
    log "构建后端 jar（宿主机 mvn $(mvn -v 2>/dev/null | sed -n 1p | grep -oE '[0-9]+\.[0-9]+\.[0-9]+' | head -1)）"
    ( cd "$REPO_DIR/backend" && \
      MAVEN_OPTS="${MAVEN_OPTS:--Xmx640m -XX:MaxMetaspaceSize=256m -Dfile.encoding=UTF-8}" \
      mvn -B -q -s "$REPO_DIR/deploy/maven-settings.xml" -DskipTests clean package ) \
      || die "后端构建失败（线上未改动）"
  else
    log "构建后端 jar（docker + maven，首次约 3~8 分钟）"
    docker run --rm \
      -v "$REPO_DIR/backend:/src" \
      -v "$M2_VOLUME:/root/.m2" \
      -v "$REPO_DIR/deploy/maven-settings.xml:/build-settings.xml:ro" \
      -w /src \
      -e MAVEN_OPTS="-Xmx640m -Dfile.encoding=UTF-8" \
      -e TZ=Asia/Shanghai \
      "$MAVEN_IMAGE" \
      mvn -B -q -s /build-settings.xml -DskipTests clean package \
      || die "后端构建失败（线上未改动）"
  fi
  local jar
  jar=$(ls -1 "$REPO_DIR"/backend/target/*.jar 2>/dev/null | grep -v original | head -n1 || true)
  [ -n "$jar" ] || die "构建结束但没找到 target/*.jar"
  ok "jar 构建完成：$(basename "$jar")（$(du -h "$jar" | cut -f1)）"
  JAR_PATH="$jar"
}

build_frontend() {
  if have_host_frontend; then
    log "构建前端 dist（宿主机 node $(node -v)）"
    ( cd "$REPO_DIR/frontend" && \
      npm ci --no-audit --no-fund --registry=https://registry.npmmirror.com && \
      npm run build ) \
      || die "前端构建失败（线上未改动）"
  else
    log "构建前端 dist（docker + node）"
    docker run --rm \
      -v "$REPO_DIR/frontend:/src" \
      -w /src \
      -e TZ=Asia/Shanghai \
      "$NODE_IMAGE" \
      sh -c "npm ci --no-audit --no-fund --registry=https://registry.npmmirror.com && npm run build" \
      || die "前端构建失败（线上未改动）"
  fi
  [ -f "$REPO_DIR/frontend/dist/index.html" ] || die "构建结束但没找到 frontend/dist/index.html"
  ok "dist 构建完成（$(du -sh "$REPO_DIR/frontend/dist" | cut -f1)）"
}

if [ "$SKIP_BUILD" = "0" ]; then
  JAR_PATH=""
  build_backend
  build_frontend
  JAR="$JAR_PATH"
fi

# ---------------------------------------------------------- 3. 备份现状
STAMP=$(date +%Y%m%d-%H%M%S)
BACKUP_DIR="$BACKUP_ROOT/deploy-$STAMP"
log "备份当前线上产物到 $BACKUP_DIR"
mkdir -p "$BACKUP_DIR"
[ -f "$RUN_DIR/app/app.jar" ] && cp -f "$RUN_DIR/app/app.jar" "$BACKUP_DIR/app.jar"
[ -d "$RUN_DIR/web" ] && tar -czf "$BACKUP_DIR/web.tar.gz" -C "$RUN_DIR/web" .
cp -f "$RUN_DIR/docker-compose.yml" "$BACKUP_DIR/docker-compose.yml" 2>/dev/null || true
ok "备份完成（$(du -sh "$BACKUP_DIR" | cut -f1)）"

restore() {
  printf '\033[1;31m[回滚]\033[0m 部署失败，恢复上一版\n'
  rollback_to "$BACKUP_DIR" || true
}
trap restore ERR

# ---------------------------------------------------------- 4. 替换并重启
if [ "$SKIP_BUILD" = "0" ]; then
  log "替换运行产物"
  install -m 644 "$JAR" "$RUN_DIR/app/app.jar"
  replace_web_dir
  cp -a "$REPO_DIR/frontend/dist/." "$RUN_DIR/web/"
  chmod -R 755 "$RUN_DIR/web"
  find "$RUN_DIR/web" -type f -exec chmod 644 {} +
  ok "已替换 jar 与 dist"
else
  log "跳过构建，直接重启现有产物"
fi

log "重启后端容器"
docker compose -f "$COMPOSE" up -d --no-deps app >/dev/null
docker compose -f "$COMPOSE" restart app >/dev/null

# ---------------------------------------------------------- 5. 健康检查
log "健康检查"
code=""
for _ in $(seq 1 40); do
  code=$(curl -k -s -o /dev/null -w '%{http_code}' -m 5 "$PUBLIC_URL/api/system/status" -H 'X-Requested-With: CampusQA' || true)
  case "$code" in 200|401|403) break ;; esac
  sleep 3
  printf '.'
done
echo
case "$code" in
  200|401|403) ok "后端就绪（HTTP $code）" ;;
  *)
    echo "---- backend 最近 60 行日志 ----"
    docker compose -f "$COMPOSE" logs --tail=60 app || true
    restore
    die "后端未就绪（HTTP $code），已回滚"
    ;;
esac

hz=$(curl -k -s -o /dev/null -w '%{http_code}' -m 5 "$PUBLIC_URL/healthz" || true)
if [ "$hz" = "200" ]; then ok "站点 /healthz 正常"; else warn "/healthz 返回 $hz"; fi

trap - ERR

# ---------------------------------------------------------- 6. 收尾
log "当前状态"
docker compose -f "$COMPOSE" ps
echo
echo "版本：$VERSION"
echo "回滚：bash $REPO_DIR/deploy/server-deploy.sh --rollback"
echo "日志：docker compose -f $COMPOSE logs -f --tail=100 app"
ls -1d "$BACKUP_ROOT"/deploy-* 2>/dev/null | sort | head -n -5 | xargs -r rm -rf || true
ok "部署完成"
