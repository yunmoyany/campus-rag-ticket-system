#!/usr/bin/env bash
# 生成 deploy/.env（不存在时）并补齐缺失项；已存在的值不会被覆盖。
# 用法： bash deploy/init-env.sh [--force-rotate]
set -Eeuo pipefail

APP_DIR=$(cd "$(dirname "$0")/.." && pwd)
ENV_FILE="$APP_DIR/deploy/.env"
EXAMPLE="$APP_DIR/deploy/.env.example"

rand() { # rand <字节数>
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -hex "$1"
  else
    head -c "$1" /dev/urandom | od -An -tx1 | tr -d ' \n'
  fi
}

# 生成满足后端策略的初始密码：大小写 + 数字，>=10 位
gen_password() {
  local r; r=$(rand 8)
  printf 'Cq%s9%s' "$(echo "$r" | cut -c1-4)" "$(echo "$r" | cut -c5-8)"
}

# 长度 >=32 字节的 JWT 密钥
gen_jwt() { rand 48; }

if [ ! -f "$ENV_FILE" ]; then
  [ -f "$EXAMPLE" ] || { echo "缺少 $EXAMPLE" >&2; exit 1; }
  cp "$EXAMPLE" "$ENV_FILE"
  echo "已创建 $ENV_FILE（来自 .env.example）"
fi

set_kv() { # set_kv KEY VALUE —— 仅当当前值为空或还是 CHANGE_ME 才写入
  local key="$1" value="$2" current
  current=$(grep -E "^${key}=" "$ENV_FILE" | tail -n1 | cut -d= -f2- || true)
  case "$current" in
    ""|CHANGE_ME*)
      if grep -qE "^${key}=" "$ENV_FILE"; then
        # 用 awk 避免 sed 对 / & 的转义问题
        awk -v k="$key" -v v="$value" 'BEGIN{FS=OFS="="} $1==k{print k "=" v; next} {print}' "$ENV_FILE" > "$ENV_FILE.tmp"
        mv "$ENV_FILE.tmp" "$ENV_FILE"
      else
        printf '%s=%s\n' "$key" "$value" >> "$ENV_FILE"
      fi
      ;;
  esac
}

set_kv DB_PASSWORD "$(gen_password)"
set_kv MYSQL_ROOT_PASSWORD "$(gen_password)"
set_kv JWT_SECRET "$(gen_jwt)"
set_kv ADMIN_PASSWORD "$(gen_password)"
set_kv STUDENT_PASSWORD "$(gen_password)"

chmod 600 "$ENV_FILE"

# 后端口令跟随数据库口令，避免 3382/3306 被占时改端口还要改两处
DB_PASS_NOW=$(grep -E '^DB_PASSWORD=' "$ENV_FILE" | cut -d= -f2-)

echo
echo "---------------- 部署凭据（请自行保存）----------------"
echo "配置文件：$ENV_FILE"
echo "MySQL   ：root / $(grep -E '^MYSQL_ROOT_PASSWORD=' "$ENV_FILE" | cut -d= -f2-)   业务账号 $(grep -E '^DB_USER=' "$ENV_FILE" | cut -d= -f2-) / $DB_PASS_NOW"
echo "管理员  ：admin   / $(grep -E '^ADMIN_PASSWORD=' "$ENV_FILE" | cut -d= -f2-)"
echo "学生    ：student / $(grep -E '^STUDENT_PASSWORD=' "$ENV_FILE" | cut -d= -f2-)"
echo "-----------------------------------------------------"
echo "提示：账号只在首次启动、库里没有该用户名时创建；后续改 .env 的密码不会覆盖已有账号。"
echo
