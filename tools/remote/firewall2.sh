#!/bin/bash
set -e

echo "=== 1. 清理残留的 ufw 跳转（ufw 包已被移除，链只剩空跳转）==="
for chain in INPUT FORWARD OUTPUT; do
  while iptables -S $chain 2>/dev/null | grep -q 'ufw'; do
    rule=$(iptables -S $chain | grep 'ufw' | head -1 | sed 's/^-A //')
    iptables -D $rule 2>/dev/null || break
  done
done
echo "--- INPUT after cleanup ---"
iptables -S INPUT

echo "=== 2. 清理空的 ufw-* 自定义链 ==="
for c in ufw-before-logging-input ufw-before-input ufw-after-input ufw-after-logging-input \
         ufw-reject-input ufw-track-input \
         ufw-before-logging-forward ufw-before-forward ufw-after-forward \
         ufw-after-logging-forward ufw-reject-forward ufw-track-forward \
         ufw-before-logging-output ufw-before-output ufw-after-output \
         ufw-after-logging-output ufw-reject-output ufw-track-output; do
  iptables -F $c 2>/dev/null && iptables -X $c 2>/dev/null && echo "removed $c" || true
done

echo "=== 3. 重装 ufw ==="
export DEBIAN_FRONTEND=noninteractive
apt-get install -y --reinstall ufw 2>&1 | tail -3
which ufw || ls -la /usr/sbin/ufw
ufw --version

echo "=== 4. 配置 ufw（先放行再启用）==="
ufw --force reset >/dev/null 2>&1 || true
ufw default deny incoming
ufw default allow outgoing
ufw allow 22/tcp  comment 'SSH'
ufw allow 80/tcp  comment 'HTTP->HTTPS'
ufw allow 443/tcp comment 'HTTPS'
echo "--- rules ---"
ufw show added

echo "=== 5. 启用（带超时保护：失败则自动回滚）==="
if timeout 60 ufw --force enable; then
  echo "ufw enabled"
else
  echo "ENABLE FAILED - rolling back"
  ufw --force disable 2>/dev/null || true
fi
sleep 1
ufw status verbose

echo "=== 6. 再次确认 DOCKER-USER 兜底仍在 ==="
iptables -C DOCKER-USER -j CAMPUS_GUARD 2>/dev/null && echo "CAMPUS_GUARD present" || {
  iptables -N CAMPUS_GUARD 2>/dev/null || iptables -F CAMPUS_GUARD
  iptables -A CAMPUS_GUARD -m conntrack --ctstate ESTABLISHED,RELATED -j RETURN
  iptables -A CAMPUS_GUARD -p tcp -m multiport --dports 22,80,443 -j RETURN
  iptables -A CAMPUS_GUARD -j DROP
  iptables -I DOCKER-USER 1 -j CAMPUS_GUARD
  echo "CAMPUS_GUARD restored"
}

echo "=== FIREWALL2 DONE ==="
