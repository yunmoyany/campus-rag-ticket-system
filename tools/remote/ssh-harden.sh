#!/bin/bash
set -e
export DEBIAN_FRONTEND=noninteractive

echo "=== 1. 备份 sshd 配置 ==="
cp -a /etc/ssh/sshd_config /etc/ssh/sshd_config.bak.$(date +%Y%m%d%H%M%S)
ls -1 /etc/ssh/sshd_config.bak.* | tail -3

echo "=== 2. 写加固 drop-in（优先级高于 sshd_config.d/50-cloud-init.conf 之外的默认项）==="
# 95- 前缀保证在 50-cloud-init.conf 之后加载，覆盖其 PasswordAuthentication yes
cat > /etc/ssh/sshd_config.d/95-hardening.conf <<'EOF'
# 校园问答系统部署加固
PermitRootLogin prohibit-password
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
ChallengeResponseAuthentication no
PermitEmptyPasswords no
MaxAuthTries 4
LoginGraceTime 30
ClientAliveInterval 300
ClientAliveCountMax 2
X11Forwarding no
AllowAgentForwarding no
EOF
chmod 600 /etc/ssh/sshd_config.d/95-hardening.conf
cat /etc/ssh/sshd_config.d/95-hardening.conf

echo "=== 3. 语法校验 ==="
sshd -t && echo "sshd config OK"

echo "=== 4. 安装 fail2ban ==="
apt-get install -y -qq fail2ban >/dev/null 2>&1
cat > /etc/fail2ban/jail.local <<'EOF'
[DEFAULT]
bantime  = 3600
findtime = 600
maxretry = 5
backend  = systemd

[sshd]
enabled = true
port    = ssh
filter  = sshd
maxretry = 4
bantime  = 7200
EOF
systemctl enable --now fail2ban
sleep 2
fail2ban-client status sshd 2>&1 | head -10

echo "=== 5. 重载 sshd（不中断现有会话）==="
systemctl reload ssh 2>/dev/null || systemctl reload sshd 2>/dev/null || true
sleep 1
ss -lntp | grep ':22 '
echo "=== sshd harden DONE ==="
