#!/bin/bash
# 启用 ufw，带自动回滚
set -x

echo "=== 1. 重置到干净状态 ==="
ufw --force reset 2>&1 | tail -3

echo "=== 2. 默认策略 ==="
ufw default deny incoming
ufw default allow outgoing
ufw default deny routed

echo "=== 3. 放行必要端口 ==="
ufw allow 22/tcp  comment 'SSH'
ufw allow 80/tcp  comment 'HTTP'
ufw allow 443/tcp comment 'HTTPS'

echo "=== 4. 放行 docker 网桥（容器互访用）==="
# 容器到宿主/容器之间走 docker0，不对外
ufw allow in on docker0 2>/dev/null || true
ufw allow out on docker0 2>/dev/null || true

echo "=== 5. 摊开规则供检查 ==="
ufw show added

echo "=== 6. 启用（60s 超时保护）==="
if timeout 60 ufw --force enable; then
  echo "ENABLED_OK"
else
  echo "ENABLE_TIMEOUT_ROLLBACK"
  ufw --force disable 2>/dev/null
  exit 1
fi

sleep 2
echo "=== 7. 验证 ==="
ufw status verbose
echo "--- INPUT chain ---"
iptables -S INPUT | head -10

echo "=== 8. 确认 CAMPUS_GUARD 仍在 DOCKER-USER（docker 会绕过 ufw）==="
if iptables -C DOCKER-USER -j CAMPUS_GUARD 2>/dev/null; then
  echo "CAMPUS_GUARD_OK"
else
  iptables -N CAMPUS_GUARD 2>/dev/null || iptables -F CAMPUS_GUARD
  iptables -A CAMPUS_GUARD -m conntrack --ctstate ESTABLISHED,RELATED -j RETURN
  iptables -A CAMPUS_GUARD -p tcp -m multiport --dports 22,80,443 -j RETURN
  iptables -A CAMPUS_GUARD -j DROP
  iptables -I DOCKER-USER 1 -j CAMPUS_GUARD
  echo "CAMPUS_GUARD_RESTORED"
fi

echo "=== 9. 持久化 ==="
ufw reload 2>/dev/null
iptables-save > /etc/iptables/rules.v4 2>/dev/null && echo "rules.v4 saved"

echo "=== UFW DONE ==="
