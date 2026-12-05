#Requires -Version 7.0
<#
.SYNOPSIS
  本地 SSH 隧道：把云服务器的 MySQL / Redis 映射到本机回环端口，绕开「公网 IP 白名单」。
  服务器公网只放行 22/80/443，3306/6379 靠安全组 + ufw 白名单；本机出口 IP（联通/移动热点）一变就断，
  这条隧道走 22 端口，IP 怎么变都不受影响。

.EXAMPLE
  pwsh -NoProfile -File .\scripts\db-tunnel.ps1 status     # 看当前是否已通
  pwsh -NoProfile -File .\scripts\db-tunnel.ps1 start      # 后台建立 127.0.0.1:13306 / 16379
  pwsh -NoProfile -File .\scripts\db-tunnel.ps1 stop
  pwsh -NoProfile -File .\scripts\db-tunnel.ps1 restart
#>
param(
    [ValidateSet('start', 'stop', 'status', 'restart')][string]$Action = 'start',
    [string]$HostAlias = 'hwsrv',          # ~/.ssh/config 里的别名（含 IdentityFile / User / Port）
    [int]$LocalMySqlPort = 13306,
    [int]$LocalRedisPort = 16379,
    [int]$WaitSeconds = 5
)

$ErrorActionPreference = 'Stop'
$pidFile = Join-Path $env:LOCALAPPDATA 'campus-qa\db-tunnel.pid'

function Test-LocalPort {
    param([int]$Port, [int]$TimeoutMs = 3000)
    $c = [System.Net.Sockets.TcpClient]::new()
    try {
        $iar = $c.BeginConnect('127.0.0.1', $Port, $null, $null)
        if (-not $iar.AsyncWaitHandle.WaitOne($TimeoutMs)) { return $false }
        $c.EndConnect($iar)
        return $true
    } catch { return $false } finally { $c.Close() }
}

function Get-TunnelPid {
    if (-not (Test-Path $pidFile)) { return $null }
    $raw = (Get-Content $pidFile -ErrorAction SilentlyContinue | Select-Object -First 1)
    if (-not $raw) { return $null }
    $p = Get-Process -Id ([int]$raw) -ErrorAction SilentlyContinue
    if ($p -and $p.ProcessName -eq 'ssh') { return $p.Id }
    return $null
}

function Stop-Tunnel {
    $id = Get-TunnelPid
    if ($id) {
        Stop-Process -Id $id -Force -ErrorAction SilentlyContinue
        Write-Host "[stop] 已关闭隧道进程 PID=$id"
    } else {
        Write-Host '[stop] 没有本脚本创建的隧道进程'
    }
    Remove-Item $pidFile -ErrorAction SilentlyContinue
}

function Start-Tunnel {
    $existing = Get-TunnelPid
    if ($existing) { Write-Host "[start] 隧道已在运行 PID=$existing（先 stop 再 start 可重建）"; return }

    if (Test-LocalPort -Port $LocalMySqlPort) {
        Write-Host "[start] 本机 $LocalMySqlPort 已被其它进程占用（可能是此前留下的常驻隧道），直接可用："
        Write-Host "        Navicat → 127.0.0.1:$LocalMySqlPort"
        return
    }

    $sshArgs = @(
        '-N',
        '-L', "$($LocalMySqlPort):127.0.0.1:3306",
        '-L', "$($LocalRedisPort):127.0.0.1:6379",
        '-o', 'ServerAliveInterval=15',
        '-o', 'ServerAliveCountMax=6',
        '-o', 'TCPKeepAlive=yes',
        '-o', 'ConnectTimeout=10',
        '-o', 'ExitOnForwardFailure=yes',
        '-o', 'LogLevel=ERROR',
        $HostAlias
    )
    $proc = Start-Process -FilePath 'ssh.exe' -ArgumentList $sshArgs -PassThru -WindowStyle Hidden
    New-Item -ItemType Directory -Force -Path (Split-Path $pidFile) | Out-Null
    Set-Content -Path $pidFile -Value $proc.Id -Encoding utf8

    for ($i = 0; $i -lt $WaitSeconds; $i++) {
        Start-Sleep -Seconds 1
        if (Test-LocalPort -Port $LocalMySqlPort) {
            Write-Host "[start] 隧道就绪 PID=$($proc.Id)"
            Write-Host "        MySQL  Navicat/后端 → 127.0.0.1:$LocalMySqlPort"
            Write-Host "        Redis  → 127.0.0.1:$LocalRedisPort"
            return
        }
        if ($proc.HasExited) { break }
    }
    Write-Warning "[start] 隧道未就绪（PID=$($proc.Id) 已退出？检查 ssh $HostAlias 能否直连）"
    Stop-Tunnel
}

function Show-Status {
    $id = Get-TunnelPid
    $mysql = Test-LocalPort -Port $LocalMySqlPort
    $redis = Test-LocalPort -Port $LocalRedisPort
    Write-Host ("进程: {0}" -f $(if ($id) { "PID=$id" } else { '无（本脚本未管理）' }))
    Write-Host ("127.0.0.1:{0,-5} {1}" -f $LocalMySqlPort, $(if ($mysql) { 'OPEN  ← Navicat 连这个' } else { 'CLOSED' }))
    Write-Host ("127.0.0.1:{0,-5} {1}" -f $LocalRedisPort, $(if ($redis) { 'OPEN' } else { 'CLOSED' }))
}

switch ($Action) {
    'start' { Start-Tunnel }
    'stop' { Stop-Tunnel }
    'restart' { Stop-Tunnel; Start-Sleep -Seconds 1; Start-Tunnel }
    'status' { Show-Status }
}
