#!/bin/bash
# 一次性修复：清除卡死的 iptables-persistent，装回 ufw
export DEBIAN_FRONTEND=noninteractive
export DEBCONF_NONINTERACTIVE_SEEN=true

echo "=== 1. 杀死所有阻塞进程 ==="
pkill -9 -f 'iptables-persistent' 2>/dev/null
pkill -9 -f 'debconf/frontend' 2>/dev/null
pkill -9 -f 'dpkg --configure' 2>/dev/null
pkill -9 -f 'needrestart' 2>/dev/null
kill -9 23276 23277 23298 2>/dev/null
sleep 2

echo "=== 2. 解锁 dpkg ==="
rm -f /var/lib/dpkg/lock-frontend /var/lib/dpkg/lock /var/lib/apt/lists/lock /var/cache/apt/archives/lock
rm -f /var/lib/dpkg/updates/*
dpkg --configure --force-confnew --trivial-only 2>/dev/null || true

echo "=== 3. 强制移除 iptables-persistent（debconf 死锁的元凶）==="
dpkg --remove --force-remove-reinstreq --force-depends iptables-persistent 2>&1 | tail -5
dpkg --purge --force-remove-reinstreq --force-depends iptables-persistent 2>&1 | tail -5

echo "=== 4. 屏蔽 needrestart 交互（防止再次阻塞）==="
if [ -f /etc/needrestart/needrestart.conf ]; then
  sed -i "s/^#*\$nrconf{restart}.*/\$nrconf{restart} = 'a';/" /etc/needrestart/needrestart.conf 2>/dev/null || true
fi
echo 'APT::Get::Assume-Yes "true";' > /etc/apt/apt.conf.d/99noninteractive
echo 'Dpkg::Options { "--force-confdef"; "--force-confold"; };' >> /etc/apt/apt.conf.d/99noninteractive

echo "=== 5. 修完剩下的半配置包 ==="
DEBIAN_FRONTEND=noninteractive dpkg --configure -a 2>&1 | tail -8
echo "--- audit ---"
dpkg --audit 2>&1 | head -8

echo "=== 6. 安装 ufw ==="
DEBIAN_FRONTEND=noninteractive apt-get install -y --reinstall ufw 2>&1 | tail -6
echo "--- binary ---"
ls -la /usr/sbin/ufw 2>&1 && /usr/sbin/ufw --version

echo "=== FIX-APT DONE ==="
