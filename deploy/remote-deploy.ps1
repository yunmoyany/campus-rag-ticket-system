#Requires -Version 7.0
<#
.SYNOPSIS
  一键发布：本机 git push 后，SSH 到服务器执行 deploy/server-deploy.sh（拉代码→构建→替换→重启→健康检查）。

.EXAMPLE
  # 最常用：先提交推送，再远程部署
  .\deploy\remote-deploy.ps1 -Server root@YOUR_SERVER_IP -IdentityFile ~\.ssh\campus_server

.EXAMPLE
  # 代码已经推过了，只做远程部署
  .\deploy\remote-deploy.ps1 -Server root@YOUR_SERVER_IP -IdentityFile ~\.ssh\campus_server -SkipPush

.EXAMPLE
  # 回滚到服务器上一次部署
  .\deploy\remote-deploy.ps1 -Server root@YOUR_SERVER_IP -IdentityFile ~\.ssh\campus_server -Rollback
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position = 0)][string]$Server,      # user@host
    [string]$IdentityFile,                                     # 服务器私钥
    [string]$RepoDir = '/opt/campus-qa/repo',                  # 服务器上的仓库路径
    [switch]$SkipPush,
    [switch]$SkipBuild,
    [switch]$Rollback,
    [switch]$PushOnly,
    [string]$Message = ''
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path

$sshBase = @('-o', 'BatchMode=yes', '-o', 'ConnectTimeout=20', '-o', 'ServerAliveInterval=30', '-o', 'StrictHostKeyChecking=accept-new')
if ($IdentityFile) {
    $key = (Resolve-Path $IdentityFile -ErrorAction SilentlyContinue)
    if (-not $key) { throw "找不到私钥：$IdentityFile" }
    $sshBase += @('-i', $key.Path, '-o', 'IdentitiesOnly=yes')
}

function Invoke-Remote([string]$Command) {
    & ssh @sshBase $Server $Command
    if ($LASTEXITCODE -ne 0) { throw "远程命令失败（exit $LASTEXITCODE）：$Command" }
}

# ---------- 1. 本机提交并推送 ----------
if (-not $SkipPush) {
    Push-Location $repoRoot
    try {
        $dirty = git status --porcelain
        if ($dirty) {
            if (-not $Message) { $Message = "更新：$(Get-Date -Format 'yyyy-MM-dd HH:mm')" }
            Write-Host "==> 提交改动：$Message" -ForegroundColor Cyan
            git add -A
            git commit -m $Message | Out-Null
        }
        else {
            Write-Host '==> 工作区干净，无需提交' -ForegroundColor DarkGray
        }

        Write-Host '==> 推送到远程' -ForegroundColor Cyan
        git push
        if ($LASTEXITCODE -ne 0) { throw 'git push 失败' }
        git log --oneline -1
    }
    finally { Pop-Location }
}

if ($PushOnly) { Write-Host '已推送，未执行远程部署' -ForegroundColor Green; return }

# ---------- 2. 远程部署 ----------
$argParts = @()
if ($SkipBuild) { $argParts += '--skip-build' }
if ($Rollback)  { $argParts += '--rollback' }
if ($SkipPush -and -not $Rollback) { $argParts += '--no-pull' }
$argLine = $argParts -join ' '

Write-Host "==> 远程执行 $RepoDir/deploy/server-deploy.sh $argLine" -ForegroundColor Cyan
Invoke-Remote "bash $RepoDir/deploy/server-deploy.sh $argLine"

Write-Host ''
Write-Host '完成。后端日志：docker compose -f /opt/campus-qa/docker-compose.yml logs -f --tail=100 app' -ForegroundColor Green
