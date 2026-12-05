#!/bin/bash
set -e

echo "=== 1. 清理部署过程产生的临时脚本/日志 ==="
rm -f /root/docker-setup.sh /root/probe.sh /root/addkey.sh /root/addkey2.sh \
      /root/firewall.sh /root/firewall2.sh /root/fix-apt.sh /root/fix-apt2.sh \
      /root/ssh-harden.sh /root/ufw-enable.sh /root/guard-persist.sh \
      /root/docker-setup.log /root/fw.log /root/fix-apt2.log /root/ufw.log \
      /root/mysql-pull.log /tmp/lib-test.txt /tmp/ck.txt
ls -la /root/ | grep -vE '^total|^d' | head -20

echo "=== 2. 敏感文件权限 ==="
chmod 600 /opt/campus-qa/.env
chmod 600 /opt/campus-qa/nginx/certs/server.key
chmod 644 /opt/campus-qa/nginx/certs/server.crt
chmod 700 /opt/campus-qa/data 2>/dev/null || true
ls -la /opt/campus-qa/.env /opt/campus-qa/nginx/certs/

echo "=== 3. root 的 .ssh 权限 ==="
chmod 700 /root/.ssh
chmod 600 /root/.ssh/authorized_keys
ls -la /root/.ssh/

echo "=== 4. 清理 apt 缓存 ==="
apt-get clean
apt-get autoremove -y >/dev/null 2>&1 || true

echo "=== 5. 磁盘 ==="
df -h / | tail -1

echo "=== 6. 最终容器状态 ==="
docker ps --format "{{.Names}}\t{{.Status}}\t{{.Ports}}"

echo "=== CLEANUP DONE ==="
