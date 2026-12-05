#Requires -Version 7.0
<#
.SYNOPSIS
  把本毕设（Spring Boot 3 + Vue 3）部署到 Linux 服务器：远程装 Docker、上传源码、构建镜像、起容器、健康检查。

.EXAMPLE
  # 最常用：密钥登录，默认部署到 /opt/campus-qa，80 端口
  .\deploy\deploy.ps1 -Server root@1.2.3.4

.EXAMPLE
  # 密码登录（会提示两次：scp 一次、ssh 一次）、自定义端口、用自有加速镜像
  .\deploy\deploy.ps1 -Server root@1.2.3.4 -HttpPort 8080 -Mirror https://docker.m.daocloud.io

.EXAMPLE
  # 服务器已装好 Docker，只更新代码
  .\deploy\deploy.ps1 -Server ubuntu@10.0.0.8 -IdentityFile ~\.ssh\id_ed25519 -SkipDockerInstall
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position = 0)]
    [string]$Server,                       # user@host
    [int]$Port = 22,
    [string]$IdentityFile,
    [string]$AppDir = '/opt/campus-qa',
    [string]$HttpPort = '',                # 留空 = 沿用服务器 .env 里的 HTTP_PORT
    [string]$Mirror,                       # 指定 registry 加速地址；留空用脚本内置候选
    [switch]$SkipDockerInstall,
    [switch]$NoBuild,
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$packName = 'campus-qa-src.tar.gz'
$packPath = Join-Path ([System.IO.Path]::GetTempPath()) $packName
$remotePack = "/tmp/$packName"

$sshArgs = @('-p', "$Port", '-o', 'StrictHostKeyChecking=accept-new', '-o', 'ConnectTimeout=20', '-o', 'ServerAliveInterval=30')
$scpArgs = @('-P', "$Port", '-o', 'StrictHostKeyChecking=accept-new', '-o', 'ConnectTimeout=20')
if ($IdentityFile) {
    $key = (Resolve-Path $IdentityFile -ErrorAction SilentlyContinue)
    if (-not $key) { throw "找不到私钥文件：$IdentityFile" }
    $sshArgs += @('-i', $key.Path); $scpArgs += @('-i', $key.Path)
}

function Invoke-Step([string]$Title, [scriptblock]$Action) {
    Write-Host ''
    Write-Host "==> $Title" -ForegroundColor Cyan
    if ($DryRun) { Write-Host '    [dry-run] 跳过实际执行' -ForegroundColor DarkGray; return }
    & $Action
    if ($LASTEXITCODE -ne 0) { throw "步骤失败：$Title（exit $LASTEXITCODE）" }
}

function Invoke-Ssh([string]$Command) {
    & ssh @sshArgs $Server $Command
}

# ---------------------------------------------------------------- 0. 预检
Write-Host "部署目标：$Server（端口 $Port）" -ForegroundColor Green
Write-Host "服务器目录：$AppDir"

Invoke-Step '检查本机工具链（ssh / scp / tar）' {
    foreach ($t in 'ssh', 'scp', 'tar') {
        if (-not (Get-Command $t -ErrorAction SilentlyContinue)) { throw "本机缺少 $t，请先安装 OpenSSH 客户端" }
    }
    ssh -V 2>&1 | Out-Null
}

Invoke-Step '检查服务器连通性与系统信息' {
    Invoke-Ssh 'uname -srm; (. /etc/os-release 2>/dev/null && echo "$PRETTY_NAME") || true; echo "disk:"; df -h / | tail -n1; echo "docker:"; command -v docker || echo none; command -v curl || echo no-curl'
}

# ---------------------------------------------------------------- 1. 打包源码
Invoke-Step '打包源码（只带运行必需文件，不含 node_modules / target / 本地数据）' {
    if (Test-Path $packPath) { Remove-Item $packPath -Force }
    $items = @(
        'backend/pom.xml', 'backend/src',
        'frontend/package.json', 'frontend/package-lock.json', 'frontend/index.html', 'frontend/vite.config.js', 'frontend/src',
        'deploy', 'README.md'
    ) | Where-Object { Test-Path (Join-Path $repoRoot $_) }
    if ($items -notcontains 'deploy') { throw '缺少 deploy 目录' }
    & tar -czf $packPath -C $repoRoot @items
    if (-not (Test-Path $packPath)) { throw '打包失败：未生成压缩包' }
    $mb = [math]::Round((Get-Item $packPath).Length / 1MB, 2)
    Write-Host "    已生成 $packName（$mb MB）"
}

# ---------------------------------------------------------------- 2. 上传
Invoke-Step "上传到 $Server$remotePack" {
    & scp @scpArgs $packPath "$Server`:$remotePack"
}

# ---------------------------------------------------------------- 3. 远程执行
$dockerStep = if ($SkipDockerInstall) { 'SKIP_DOCKER=1' } else { 'SKIP_DOCKER=0' }
$buildStep = if ($NoBuild) { 'NO_BUILD=1' } else { 'NO_BUILD=0' }
$portStep = if ($HttpPort) { "HTTP_PORT=$HttpPort" } else { '' }
$mirrorStep = if ($Mirror) { "MIRROR='$Mirror'" } else { '' }

$remote = @'
set -e
APP_DIR="__APPDIR__"
mkdir -p "$APP_DIR"
if [ -f "$APP_DIR/deploy/.env" ]; then cp "$APP_DIR/deploy/.env" /tmp/campus-qa.env.bak; fi
rm -rf "$APP_DIR/backend" "$APP_DIR/frontend" "$APP_DIR/deploy"
tar -xzf /tmp/__PACK__ -C "$APP_DIR"
if [ -f /tmp/campus-qa.env.bak ]; then mv /tmp/campus-qa.env.bak "$APP_DIR/deploy/.env"; fi
rm -f /tmp/__PACK__
cd "$APP_DIR"
__MIRROR__ __DOCKER__ __BUILD__ __PORT__ bash deploy/remote-run.sh
'@
$remote = $remote.Replace('__APPDIR__', $AppDir).Replace('__PACK__', $packName).Replace('__MIRROR__', $mirrorStep).
    Replace('__DOCKER__', $dockerStep).Replace('__BUILD__', $buildStep).Replace('__PORT__', $portStep)

$remoteScript = '/tmp/campus-qa-deploy.sh'
Invoke-Step '上传远程执行脚本' {
    $localScript = Join-Path ([System.IO.Path]::GetTempPath()) 'campus-qa-deploy.sh'
    # 远程端 CRLF 会让 bash 报 $'\r' 错误，写成 LF
    [System.IO.File]::WriteAllText($localScript, ($remote -replace "`r`n", "`n"))
    & scp @scpArgs $localScript "$Server`:$remoteScript"
}

Invoke-Step '远程安装 Docker + 构建 + 启动 + 健康检查' {
    Invoke-Ssh "bash $remoteScript; rc=`$?; rm -f $remoteScript; exit `$rc"
}

Invoke-Step '清理本机临时包' {
    if (Test-Path $packPath) { Remove-Item $packPath -Force }
}

Write-Host ''
Write-Host '完成。若上面没打印访问地址，用下面两条自查：' -ForegroundColor Green
Write-Host "  ssh $(if ($IdentityFile) { "-i $IdentityFile " })$Server `"docker compose -f $AppDir/deploy/docker-compose.yml ps`""
Write-Host "  ssh $(if ($IdentityFile) { "-i $IdentityFile " })$Server `"docker compose -f $AppDir/deploy/docker-compose.yml logs -f backend`""
