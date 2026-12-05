#!/usr/bin/env bash
# 在 Linux 服务器上安装 Docker Engine + Compose v2（幂等，可重复执行）
# 用法：
#   sudo bash deploy/install-docker.sh                 # 默认：官方脚本 + 阿里云镜像源 + 国内 registry 加速
#   sudo bash deploy/install-docker.sh --no-mirror     # 不加 registry 加速（服务器在海外时）
#   sudo bash deploy/install-docker.sh --mirror https://docker.m.daocloud.io
set -Eeuo pipefail

MIRRORS=()
USE_DEFAULT_MIRRORS=1

while [ $# -gt 0 ]; do
  case "$1" in
    --mirror) MIRRORS+=("$2"); USE_DEFAULT_MIRRORS=0; shift 2 ;;
    --no-mirror) USE_DEFAULT_MIRRORS=0; shift ;;
    -h|--help) sed -n '2,9p' "$0"; exit 0 ;;
    *) echo "未知参数：$1" >&2; exit 2 ;;
  esac
done

log() { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
warn() { printf '\033[1;33m[warn] %s\033[0m\n' "$*" >&2; }

if [ "$(id -u)" -ne 0 ]; then
  log "需要 root 权限，改用 sudo 重跑"
  exec sudo -E bash "$0" "$@"
fi

if [ -r /etc/os-release ]; then
  . /etc/os-release
  echo "系统：${PRETTY_NAME:-unknown}  内核：$(uname -r)"
fi

docker_ok() { command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; }
compose_ok() { docker compose version >/dev/null 2>&1; }

# ---------- 1. 安装 Docker ----------
if docker_ok; then
  log "已检测到可用的 Docker：$(docker version --format '{{.Server.Version}}')，跳过安装"
else
  log "安装 Docker Engine（优先官方脚本 + 阿里云镜像源）"
  try_official() {
    command -v curl >/dev/null 2>&1 || return 1
    curl -fsSL https://get.docker.com -o /tmp/get-docker.sh || return 1
    sh /tmp/get-docker.sh --mirror Aliyun || sh /tmp/get-docker.sh || return 1
  }
  try_distro() {
    if command -v apt-get >/dev/null 2>&1; then
      apt-get update -y && DEBIAN_FRONTEND=noninteractive apt-get install -y docker.io
    elif command -v dnf >/dev/null 2>&1; then
      dnf install -y docker
    elif command -v yum >/dev/null 2>&1; then
      yum install -y docker
    else
      return 1
    fi
  }
  if ! try_official; then
    warn "官方脚本失败，回退到发行版软件源"
    try_distro || { echo "Docker 安装失败：请检查网络或手动安装 docker-ce 后重跑。" >&2; exit 1; }
  fi

  if command -v systemctl >/dev/null 2>&1; then
    systemctl enable --now docker
  else
    service docker start || true
  fi
fi

if ! docker_ok; then
  echo "Docker 守护进程未启动，请执行 systemctl start docker 后重跑。" >&2
  exit 1
fi

# ---------- 2. Compose v2 ----------
if compose_ok; then
  log "Compose：$(docker compose version --short 2>/dev/null || docker compose version)"
else
  log "安装 docker compose 插件"
  if command -v apt-get >/dev/null 2>&1; then
    DEBIAN_FRONTEND=noninteractive apt-get install -y docker-compose-plugin || true
  elif command -v dnf >/dev/null 2>&1; then
    dnf install -y docker-compose-plugin || true
  elif command -v yum >/dev/null 2>&1; then
    yum install -y docker-compose-plugin || true
  fi
  if ! compose_ok; then
    # 兜底：直接放二进制到 CLI 插件目录
    mkdir -p /usr/local/lib/docker/cli-plugins
    ARCH=$(uname -m); case "$ARCH" in x86_64) A=x86_64 ;; aarch64|arm64) A=aarch64 ;; *) A=x86_64 ;; esac
    URL="https://github.com/docker/compose/releases/latest/download/docker-compose-linux-${A}"
    if curl -fsSL "$URL" -o /usr/local/lib/docker/cli-plugins/docker-compose; then
      chmod +x /usr/local/lib/docker/cli-plugins/docker-compose
    else
      warn "Compose 插件下载失败，可手动安装后重跑（需要 docker compose v2）。"
    fi
  fi
  compose_ok && log "Compose：$(docker compose version)" || warn "Compose 仍不可用"
fi

# ---------- 3. 守护进程配置（加速 + 日志轮转）----------
if [ "$USE_DEFAULT_MIRRORS" -eq 1 ] && [ ${#MIRRORS[@]} -eq 0 ]; then
  # 境内的公共镜像代理；失效时用 --mirror 换成你自己的
  MIRRORS=(https://docker.m.daocloud.io https://docker.1ms.run https://dockerproxy.net)
fi

mkdir -p /etc/docker
if [ ${#MIRRORS[@]} -gt 0 ]; then
  JSON_MIRRORS=$(printf '"%s",' "${MIRRORS[@]}"); JSON_MIRRORS="[${JSON_MIRRORS%,}]"
  log "写入 registry 加速：${JSON_MIRRORS}"
  cat > /etc/docker/daemon.json <<EOF
{
  "registry-mirrors": ${JSON_MIRRORS},
  "log-driver": "json-file",
  "log-opts": { "max-size": "50m", "max-file": "3" },
  "live-restore": true
}
EOF
else
  log "不配置 registry 加速"
  cat > /etc/docker/daemon.json <<'EOF'
{
  "log-driver": "json-file",
  "log-opts": { "max-size": "50m", "max-file": "3" },
  "live-restore": true
}
EOF
fi

if command -v systemctl >/dev/null 2>&1; then
  systemctl restart docker
  sleep 2
else
  service docker restart || true
fi

# ---------- 4. 验收 ----------
log "自检"
docker version --format 'Docker Server {{.Server.Version}}'
compose_ok && docker compose version || true

if docker pull hello-world >/dev/null 2>&1; then
  echo "镜像拉取：OK"
  docker rmi hello-world >/dev/null 2>&1 || true
else
  warn "hello-world 拉取失败：多数是镜像代理不可用。可重跑：sudo bash deploy/install-docker.sh --mirror <你的加速地址>"
fi

echo
echo "Docker 安装完成。下一步：sudo bash deploy/remote-run.sh（或 cd 到仓库根目录执行 docker compose -f deploy/docker-compose.yml up -d --build）"
