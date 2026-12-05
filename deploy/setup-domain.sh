#!/usr/bin/env bash
# ============================================================
# 校园问答与工单系统 · 域名上线 + 正式 HTTPS 一键切换
#
# 在服务器上以 root 执行（域名先解析到本机公网 IP，备案接入已通过）：
#
#   bash /opt/campus-qa/domain-setup/setup-domain.sh \
#        --domain www.example.com --email you@example.com
#
# 域名可以是裸域也可以是 www 前缀；脚本按「实际解析结果」决定签哪些名字：
#   - 输入 www.x / 裸域 x 时，两个都会尝试，只有解析到本机的才进证书
#   - 只解析了 www，就只有 www 进证书；之后给裸域加 A 记录后重跑即可扩展
#
# 可选参数：
#   --no-www        只处理输入的那一个名字（不去尝试裸域/www 的另一半）
#   --conf-only     只按现有证书重新渲染 nginx 配置并 reload，不重新申请证书
#   --wait-dns SEC  先等解析生效（轮询候选域名，默认 600 秒超时），再签发
#   --force         解析指向与本机公网 IP 不一致时仍继续
#   --staging       用 Let's Encrypt 测试环境签发（不消耗正式额度，浏览器不信任）
#   --rollback      回滚到上一次的 nginx 配置（证书文件保留）
#   --conf PATH     指定渲染用的模板（默认与本脚本同目录的 nginx-domain.conf）
#
# 做的事（任一步失败都不会把站点留在半死状态）：
#   1. 检查运行环境（root / docker / campus-web 容器 / 模板文件）
#   2. 检查每个候选域名的 A 记录是否指向本机公网 IP
#   3. 安装 acme.sh（已装则复用）
#   4. webroot 方式申请证书：写宿主机 /opt/campus-qa/web/.well-known/acme-challenge
#      —— 该目录正是容器里 nginx 的静态根，不用开额外端口、不用停容器
#   5. install-cert 到 /opt/campus-qa/nginx/certs/{fullchain.pem,privkey.pem}
#      并注册续期后的 reload 命令
#   6. 备份旧配置 → 渲染 nginx-domain.conf → nginx -t 校验 → reload
#      （nginx -t 失败立刻把旧配置写回）
#   7. 本地验证：HTTP 301、HTTPS 200、证书链、后端接口
# ============================================================
set -Eeuo pipefail

RUN_DIR="${RUN_DIR:-/opt/campus-qa}"
WEB_ROOT="$RUN_DIR/web"
CONF_DST="$RUN_DIR/nginx/default.conf"
CERT_DIR="$RUN_DIR/nginx/certs"
NGINX_CONTAINER="${NGINX_CONTAINER:-campus-web}"
ACME_HOME="${ACME_HOME:-/root/.acme.sh}"

DOMAIN=""
EMAIL=""
INCLUDE_WWW=1
FORCE=0
STAGING=0
ROLLBACK=0
CONF_ONLY=0
WAIT_DNS=0
CONF_SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/nginx-domain.conf"

log()  { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
ok()   { printf '\033[1;32m[ok]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[警告]\033[0m %s\n' "$*"; }
die()  { printf '\033[1;31m[失败]\033[0m %s\n' "$*" >&2; exit 1; }

while [ $# -gt 0 ]; do
  case "$1" in
    --domain)   DOMAIN="${2:-}"; shift 2 ;;
    --email)    EMAIL="${2:-}"; shift 2 ;;
    --conf)     CONF_SRC="${2:-}"; shift 2 ;;
    --no-www)   INCLUDE_WWW=0; shift ;;
    --force)    FORCE=1; shift ;;
    --staging)  STAGING=1; shift ;;
    --conf-only) CONF_ONLY=1; shift ;;
    --wait-dns)  WAIT_DNS="${2:-600}"; shift 2 ;;
    --rollback) ROLLBACK=1; shift ;;
    -h|--help)  sed -n '2,30p' "$0"; exit 0 ;;
    *) die "未知参数：$1（用 --help 看用法）" ;;
  esac
done

[ "$(id -u)" -eq 0 ] || exec sudo -E bash "$0" "$@"
command -v docker >/dev/null || die "服务器没有 docker"
docker ps --format '{{.Names}}' | grep -qx "$NGINX_CONTAINER" \
  || die "找不到运行中的容器 $NGINX_CONTAINER（先 docker ps 看一眼）"
[ -f "$CONF_DST" ] || die "找不到线上 nginx 配置 $CONF_DST"

# ------------------------------------------------------------ 回滚
if [ "$ROLLBACK" = "1" ]; then
  log "回滚 nginx 配置"
  latest=$(ls -1t "$RUN_DIR/nginx"/default.conf.bak-* 2>/dev/null | head -n1 || true)
  [ -n "$latest" ] || die "$RUN_DIR/nginx 下没有 default.conf.bak-* 备份"
  cat "$latest" > "$CONF_DST"
  docker exec "$NGINX_CONTAINER" nginx -t
  docker exec "$NGINX_CONTAINER" nginx -s reload
  ok "已回滚到 $latest 并 reload（IP 自签证书仍可用）"
  exit 0
fi

[ -n "$DOMAIN" ] || die "缺少 --domain（例：--domain www.example.com）"
if [ "$CONF_ONLY" = "0" ]; then
  [ -n "$EMAIL" ] || die "缺少 --email（ACME 账号与到期提醒，普通邮箱即可）"
fi
[ -f "$CONF_SRC" ] || die "找不到模板 $CONF_SRC"

DOMAIN=$(printf '%s' "$DOMAIN" | tr 'A-Z' 'a-z' | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' -e 's/\.$//')
case "$DOMAIN" in
  *[!a-z0-9.-]*) die "域名格式不对：$DOMAIN（只允许字母数字、点、连字符）" ;;
  .*|*.)         die "域名格式不对：$DOMAIN" ;;
  *..*)          die "域名格式不对：$DOMAIN" ;;
  *.*)           : ;;
  *)             die "域名至少要有两级，形如 example.com / www.example.com" ;;
esac

if [[ "$DOMAIN" == www.* ]]; then APEX="${DOMAIN#www.}"; else APEX="$DOMAIN"; fi
WWW_HOST="www.$APEX"

# ------------------------------------------------------------ 1. 解析检查
log "检查域名解析"
pubip=""
for src in https://api.ipify.org https://ifconfig.me/ip https://ipinfo.io/ip https://myip.ipip.net; do
  cand=$(curl -4 -s --max-time 6 "$src" 2>/dev/null | tr -d '[:space:]' || true)
  if [[ "$cand" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}$ ]]; then pubip="$cand"; break; fi
done
echo "    本机公网 IP : ${pubip:-探测失败（不影响签发，只看域名解析）}"

resolve_a() { dig +short A "$1" 2>/dev/null | grep -E '^[0-9]{1,3}(\.[0-9]{1,3}){3}$' | head -n1 || true; }

if [ "$INCLUDE_WWW" = "1" ]; then
  if [ "$APEX" = "$DOMAIN" ]; then CANDIDATES=("$APEX" "$WWW_HOST"); else CANDIDATES=("$APEX" "$DOMAIN"); fi
else
  CANDIDATES=("$DOMAIN")
fi

# 可选：等 DNS 记录生效（刚在控制台加完记录时用，避免抢跑签失败）
if [ "${WAIT_DNS:-0}" -gt 0 ] 2>/dev/null; then
  log "等待解析生效（最多 ${WAIT_DNS}s，每 10s 复查一次）"
  end_at=$(( $(date +%s) + WAIT_DNS ))
  while [ "$(date +%s)" -lt "$end_at" ]; do
    all_ok=1
    for h in "${CANDIDATES[@]}"; do
      [ -n "$(resolve_a "$h")" ] || all_ok=0
    done
    if [ "$all_ok" = "1" ]; then ok "候选域名已全部解析"; break; fi
    printf '.'
    sleep 10
  done
  echo
fi

CERT_HOSTS=()
for h in "${CANDIDATES[@]}"; do
  r=$(resolve_a "$h")
  if [ -z "$r" ]; then
    warn "跳过 $h：没有 A 记录，不签进证书（加了解析后重跑本脚本即可扩展）"
    continue
  fi
  if [ -n "$pubip" ] && [ "$r" != "$pubip" ]; then
    if [ "$FORCE" = "1" ]; then
      warn "$h 解析到 $r，与本机 $pubip 不一致，按 --force 继续"
    else
      die "$h 解析到 $r，不是本机 $pubip。确认是否挂了 CDN 或解析还没生效；确认无误加 --force"
    fi
  fi
  ok "$h -> $r"
  CERT_HOSTS+=("$h")
done
[ "${#CERT_HOSTS[@]}" -gt 0 ] \
  || die "没有任何候选域名解析到本机，无法签发。先在 DNS 加 A 记录指向服务器公网 IP"

PRIMARY="${CERT_HOSTS[0]}"
SERVER_NAMES="${CERT_HOSTS[*]}"
DOMAINS=()
for h in "${CERT_HOSTS[@]}"; do DOMAINS+=(-d "$h"); done
echo "    证书域名    : ${CERT_HOSTS[*]}"
echo "    对外主域名  : $PRIMARY"

# ------------------------------------------------------------ 2. webroot 预检
if [ "$CONF_ONLY" = "1" ]; then
  log "只换配置（--conf-only）：跳过申请与安装证书"
  [ -f "$CERT_DIR/fullchain.pem" ] || die "没有现成证书 $CERT_DIR/fullchain.pem，去掉 --conf-only 重新签发"
  ok "复用现有证书，到期：$(openssl x509 -in "$CERT_DIR/fullchain.pem" -noout -enddate | cut -d= -f2)"
else
log "检查 ACME 验证目录（不重启容器）"
mkdir -p "$WEB_ROOT/.well-known/acme-challenge"
probe="acme-probe-$RANDOM$RANDOM"
printf '%s' "$probe" > "$WEB_ROOT/.well-known/acme-challenge/$probe"
got=$(curl -s --max-time 5 -H "Host: $PRIMARY" "http://127.0.0.1/.well-known/acme-challenge/$probe" || true)
rm -f "$WEB_ROOT/.well-known/acme-challenge/$probe"
if [ "$got" = "$probe" ]; then
  ok "nginx 能取到 $WEB_ROOT/.well-known/acme-challenge 下的验证文件"
else
  warn "本地预检没取到探针内容（拿到了别的响应）。若 web 目录与 nginx root 一致可继续；"
  warn "签发失败时先看下面 acme.sh 的输出。"
fi

# ------------------------------------------------------------ 3. 安装 acme.sh
log "准备 acme.sh"
if [ ! -x "$ACME_HOME/acme.sh" ]; then
  if ! curl -sS --max-time 60 https://get.acme.sh | sh -s "email=$EMAIL" >/dev/null 2>&1; then
    warn "get.acme.sh 装不上，改用 gitee 镜像"
    rm -rf /opt/acme.sh-src
    git clone --depth 1 https://gitee.com/neilpang/acme.sh /opt/acme.sh-src \
      || die "acme.sh 安装失败（服务器出网受限？可用云厂商免费 DV 证书，见 docs/域名上线与HTTPS.md 第 9 节）"
    ( cd /opt/acme.sh-src && ./acme.sh --install -m "$EMAIL" >/dev/null )
  fi
fi
[ -x "$ACME_HOME/acme.sh" ] || die "acme.sh 未就绪：$ACME_HOME/acme.sh"
ok "acme.sh 就绪：$($ACME_HOME/acme.sh --version 2>/dev/null | head -n1)"

# ------------------------------------------------------------ 4. 申请证书
log "申请证书：${CERT_HOSTS[*]}"
if [ "$STAGING" = "1" ]; then
  "$ACME_HOME/acme.sh" --set-default-ca --server letsencrypt_test >/dev/null
  warn "使用 Let's Encrypt 测试环境，浏览器不会信任这张证书"
else
  "$ACME_HOME/acme.sh" --set-default-ca --server letsencrypt >/dev/null
fi

"$ACME_HOME/acme.sh" --issue --webroot "$WEB_ROOT" "${DOMAINS[@]}" \
  --keylength ec-256 --force \
  || die "证书签发失败。常见原因：80 端口被安全组挡住 / 备案未接入导致 80 被云厂商拦截 / DNS 未生效。见 docs/域名上线与HTTPS.md"
ok "证书签发成功"

# ------------------------------------------------------------ 5. 安装证书
log "安装证书到 $CERT_DIR"
mkdir -p "$CERT_DIR"
"$ACME_HOME/acme.sh" --install-cert -d "$PRIMARY" --ecc \
  --key-file       "$CERT_DIR/privkey.pem" \
  --fullchain-file "$CERT_DIR/fullchain.pem" \
  --reloadcmd      "docker exec $NGINX_CONTAINER nginx -s reload"
chmod 600 "$CERT_DIR/privkey.pem"
chmod 644 "$CERT_DIR/fullchain.pem"
ok "证书文件就位（续期成功会自动 reload nginx）"
fi

# ------------------------------------------------------------ 6. 切换 nginx 配置
STAMP=$(date +%Y%m%d-%H%M%S)
log "备份并切换 nginx 配置"
cp -p "$CONF_DST" "$RUN_DIR/nginx/default.conf.bak-$STAMP"
ok "已备份：$RUN_DIR/nginx/default.conf.bak-$STAMP"

# 关键：default.conf 是容器的单文件 bind mount，必须「就地覆盖内容」，
# 不能 mv/rename 换 inode，否则容器仍指向旧文件（与 web 目录 403 那个坑同源）。
tmp=$(mktemp)
sed -e "s|__SERVER_NAMES__|$SERVER_NAMES|g" -e "s|__PRIMARY__|$PRIMARY|g" "$CONF_SRC" > "$tmp"
cat "$tmp" > "$CONF_DST"
rm -f "$tmp"

if ! docker exec "$NGINX_CONTAINER" nginx -t >/tmp/nginx-t.log 2>&1; then
  cat /tmp/nginx-t.log
  cat "$RUN_DIR/nginx/default.conf.bak-$STAMP" > "$CONF_DST"
  die "nginx -t 校验失败，已把旧配置写回（站点未受影响）"
fi
ok "nginx -t 通过"
docker exec "$NGINX_CONTAINER" nginx -s reload
sleep 1
ok "nginx 已 reload 新配置"

# ------------------------------------------------------------ 7. 验证
log "验证"
code_http=$(curl -s -o /dev/null -w '%{http_code}' -m 5 -H "Host: $PRIMARY" http://127.0.0.1/ || true)
echo "    http  -> https 跳转 : $code_http（应为 301）"
code_https=$(curl -s -o /dev/null -w '%{http_code}' -m 8 --resolve "$PRIMARY:443:127.0.0.1" \
  "https://$PRIMARY/healthz" || true)
echo "    https /healthz      : $code_https（应为 200；不加 -k 拿到 200 说明证书链受信任）"
code_api=$(curl -s -o /dev/null -w '%{http_code}' -m 8 --resolve "$PRIMARY:443:127.0.0.1" \
  -H 'X-Requested-With: CampusQA' "https://$PRIMARY/api/system/status" || true)
echo "    https /api/status   : $code_api（应为 200/401/403）"
echo "    证书到期            : $(openssl x509 -in "$CERT_DIR/fullchain.pem" -noout -enddate | cut -d= -f2)"
echo "    证书 SAN            : $(openssl x509 -in "$CERT_DIR/fullchain.pem" -noout -ext subjectAltName | tail -n1 | tr -d ' ')"

# 续期计划任务兜底（acme.sh 安装时一般已写入）
if ! crontab -l 2>/dev/null | grep -q 'acme.sh --cron'; then
  ( crontab -l 2>/dev/null; echo '17 3 * * * "/root/.acme.sh"/acme.sh --cron --home "/root/.acme.sh" > /dev/null' ) | crontab -
  ok "已添加 acme.sh 续期定时任务（每天 03:17 检查，剩余 30 天自动续）"
else
  ok "acme.sh 续期定时任务已在"
fi

cat <<EOF

============================================================
切换完成。对外地址：https://$PRIMARY/
回滚到 IP 自签版：bash $0 --rollback
nginx 日志：docker logs --tail 50 $NGINX_CONTAINER
仍需人工确认：
  1) 华为云控制台「安全组」入方向放行 TCP 80 / 443（源 0.0.0.0/0）
  2) 华为云「备案」里该域名的接入信息指向这台 ECS
     —— 备案在别的服务商做的，要先在华为云做「新增接入」，否则 80 会被拦
  3) 想把裸域/另一半也纳入：加好 A 记录后重跑本脚本
============================================================
EOF
