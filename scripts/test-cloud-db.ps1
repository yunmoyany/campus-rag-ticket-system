# 本机直连云服务器 MySQL / Redis 的连通性自检（纯 TCP，不走 HTTP 代理）
# 用法：pwsh -NoProfile -File .\scripts\test-cloud-db.ps1 [-Server YOUR_SERVER_IP] [-RedisPassword ...]
# 密码来源优先级：-RedisPassword 参数 > 环境变量 REDIS_PASSWORD > backend/config/local-secrets.properties
# （该 secrets 文件已被 .gitignore 忽略，不要把密码写进本脚本）
param(
    [string]$Server = 'YOUR_SERVER_IP',
    [int]$MySqlPort = 3306,
    [int]$RedisPort = 6379,
    [string]$RedisPassword = $env:REDIS_PASSWORD,
    [int]$TimeoutMs = 8000
)

if (-not $RedisPassword) {
    $secrets = Join-Path $PSScriptRoot '..\backend\config\local-secrets.properties'
    if (Test-Path $secrets) {
        $line = Get-Content $secrets -ErrorAction SilentlyContinue | Where-Object { $_ -match '^\s*REDIS_PASSWORD\s*=' } | Select-Object -First 1
        if ($line) { $RedisPassword = ($line -split '=', 2)[1].Trim() }
    }
}
if (-not $RedisPassword) {
    Write-Host '[WARN] 未取得 Redis 密码（-RedisPassword / REDIS_PASSWORD / local-secrets.properties 都为空），只验证端口可达性。'
}

function Test-Port {
    param([string]$Target, [int]$Port, [int]$Timeout = 8000)
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $iar = $client.BeginConnect($Target, $Port, $null, $null)
        if (-not $iar.AsyncWaitHandle.WaitOne($Timeout)) { return @{ ok = $false; note = 'connect timeout' } }
        $client.EndConnect($iar)
        return @{ ok = $true; note = 'connected' }
    } catch {
        return @{ ok = $false; note = $_.Exception.Message }
    } finally { $client.Close() }
}

function Get-BannerBytes {
    param([string]$Target, [int]$Port, [byte[]]$Payload, [int]$Timeout = 8000)
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $iar = $client.BeginConnect($Target, $Port, $null, $null)
        if (-not $iar.AsyncWaitHandle.WaitOne($Timeout)) { return @{ ok = $false; note = 'connect timeout'; text = '' } }
        $client.EndConnect($iar)
        $stream = $client.GetStream()
        $stream.ReadTimeout = $Timeout
        if ($Payload) { $stream.Write($Payload, 0, $Payload.Length); $stream.Flush() }
        Start-Sleep -Milliseconds 300
        $buffer = New-Object byte[] 512
        try { $n = $stream.Read($buffer, 0, $buffer.Length) }
        catch { return @{ ok = $false; note = $_.Exception.Message; text = '' } }
        if ($n -le 0) { return @{ ok = $false; note = 'connection closed without reply'; text = '' } }
        $ascii = -join ($buffer[0..([Math]::Min($n, 120) - 1)] | ForEach-Object {
                if ($_ -ge 32 -and $_ -le 126) { [char]$_ } else { '.' } })
        return @{ ok = $true; note = "got $n bytes"; text = $ascii }
    } finally { $client.Close() }
}

$failures = @()

Write-Host "== TCP 探测 $Server =="

$mysql = Get-BannerBytes -Target $Server -Port $MySqlPort -Payload $null -Timeout $TimeoutMs
if ($mysql.ok) {
    Write-Host ("[OK]   MySQL {0}:{1} — {2}，服务端握手包: {3}" -f $Server, $MySqlPort, $mysql.note, $mysql.text)
} else {
    Write-Host ("[FAIL] MySQL {0}:{1} — {2}" -f $Server, $MySqlPort, $mysql.note)
    $failures += "MySQL $MySqlPort"
}

$resp = if ($RedisPassword) { "AUTH $RedisPassword`r`nPING`r`n" } else { "PING`r`n" }
$redis = Get-BannerBytes -Target $Server -Port $RedisPort -Payload ([Text.Encoding]::ASCII.GetBytes($resp)) -Timeout $TimeoutMs
if ($redis.ok -and $redis.text -match 'PONG') {
    Write-Host ("[OK]   Redis {0}:{1} — {2}" -f $Server, $RedisPort, $(if ($RedisPassword) { 'AUTH+PING 正常' } else { 'PING 正常（无密码）' }))
} elseif ($redis.ok) {
    Write-Host ("[WARN] Redis {0}:{1} — 有回包但不含 PONG: {2}" -f $Server, $RedisPort, $redis.text)
} else {
    Write-Host ("[FAIL] Redis {0}:{1} — {2}" -f $Server, $RedisPort, $redis.note)
    $failures += "Redis $RedisPort"
}

if ($failures.Count -gt 0) {
    Write-Host ""
    Write-Host ("未通过: {0}" -f ($failures -join ', '))
    Write-Host "排查顺序：1) 华为云控制台 → 安全组 → 入方向是否放行 TCP $MySqlPort/$RedisPort 给本机公网 IP；"
    Write-Host "          2) 服务器 ufw 与 CAMPUS_GUARD 白名单是否包含本机公网 IP（/etc/campus-guard/db-allow.list）；"
    Write-Host "          3) 本机出口 IP 是否变化（联通宽带会换）：curl https://myip.ipip.net"
    exit 1
}

Write-Host ""
Write-Host "全部通过：本地后端可用 -Profile mysql 直连云服务器 MySQL + Redis。"
exit 0
