#!/bin/bash
set -x

echo "=== 1. 杀掉卡住的 apt/debconf 交互进程 ==="
kill -9 20834 2>/dev/null
pkill -9 -f 'iptables-persistent.postinst' 2>/dev/null
pkill -9 -f 'debconf/frontend' 2>/dev/null
pkill -9 -f 'iptables-persistent.config' 2>/dev/null
sleep 2
pgrep -af 'apt-get|dpkg|debconf' || echo "no apt process left"

echo "=== 2. 清理锁 ==="
rm -f /var/lib/dpkg/lock-frontend /var/lib/dpkg/lock /var/cache/apt/archives/lock
dpkg --configure -a 2>&1 | tail -5

echo "=== 3. 非交互预置 debconf，避免再次卡住 ==="
export DEBIAN_FRONTEND=noninteractive
echo "iptables-persistent iptables-persistent/autosave_v4 boolean true" | debconf-set-selections
echo "iptables-persistent iptables-persistent/autosave_v6 boolean true" | debconf-set-selections

echo "=== 4. 完成 iptables-persistent 配置 ==="
DEBIAN_FRONTEND=noninteractive dpkg --configure iptables-persistent 2>&1 | tail -5
dpkg --audit 2>&1 | head -5 || echo "audit clean"

echo "=== 5. 重装 ufw ==="
DEBIAN_FRONTEND=noninteractive apt-get install -y --reinstall -o Dpkg::Options::=--force-confold ufw 2>&1 | tail -6
ls -la /usr/sbin/ufw && /usr/sbin/ufw --version

echo "=== STEP-DONE ==="
