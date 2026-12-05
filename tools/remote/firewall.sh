#!/bin/bash
set -e

echo "=== 1. ufw 默认策略 + 放行必要端口（先放行再启用，避免锁死）==="
ufw --force reset >/dev/null 2>&1 || true
ufw default deny incoming
ufw default allow outgoing
ufw allow 22/tcp    comment 'SSH'
ufw allow 80/tcp    comment 'HTTP (301 -> HTTPS)'
ufw allow 443/tcp   comment 'HTTPS'
# Docker 内部网段：容器间互访 + docker-proxy 回源
ufw allow in on docker0  comment 'docker bridge'
echo "--- rules before enable ---"
ufw show added

echo "=== 2. 启用 ==="
ufw --force enable
ufw status verbose

echo "=== 3. DOCKER-USER 链：只允许 22/80/443 对外，其余容器端口一律丢弃 ==="
# Docker 会把自己的 DNAT 规则插在 filter 链之前，绕过 ufw；
# 用 DOCKER-USER 作为兜底，防止将来误加端口映射把数据库暴露到公网。
if ! iptables -C DOCKER-USER -j CAMPUS_GUARD 2>/dev/null; then
  iptables -N CAMPUS_GUARD 2>/dev/null || iptables -F CAMPUS_GUARD
  # 已建立连接放行
  iptables -A CAMPUS_GUARD -m conntrack --ctstate ESTABLISHED,RELATED -j RETURN
  # 仅放行对外端口
  iptables -A CAMPUS_GUARD -p tcp -m multiport --dports 22,80,443 -j RETURN
  # 其余（含 3306、8080 等容器端口）丢弃
  iptables -A CAMPUS_GUARD -j DROP
  iptables -I DOCKER-USER 1 -j CAMPUS_GUARD
fi
echo "--- DOCKER-USER ---"
iptables -L DOCKER-USER -n --line-numbers | head -8
iptables -L CAMPUS_GUARD -n --line-numbers

echo "=== 4. 持久化 iptables 规则 ==="
apt-get install -y -qq iptables-persistent >/dev/null 2>&1 || true
mkdir -p /etc/iptables
if command -v netfilter-persistent >/dev/null 2>&1; then
  netfilter-persistent save >/dev/null 2>&1 && echo "netfilter-persistent saved"
else
  iptables-save > /etc/iptables/rules.v4 && echo "iptables-save written"
fi

echo "=== FIREWALL DONE ==="
