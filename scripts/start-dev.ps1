param([ValidateSet('demo','local-ai','mysql','deepseek-test')][string]$Profile = 'demo')
$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$runtimeDir = Join-Path $projectRoot '.runtime'
$registryFile = Join-Path $runtimeDir 'processes.json'
$jarPath = Join-Path $projectRoot 'backend/target/campus-qa-1.0.0.jar'
if (-not (Test-Path -LiteralPath $jarPath)) { throw 'Build the backend JAR first: mvn package' }
if (-not (Test-Path -LiteralPath (Join-Path $projectRoot 'frontend/node_modules/.bin/vite.cmd'))) {
    throw 'Install frontend dependencies first: cd frontend; npm install'
}
$javaPath = (Get-Command java -ErrorAction Stop).Source
if (Test-Path -LiteralPath $registryFile) {
    $previous = Get-Content -Raw -LiteralPath $registryFile | ConvertFrom-Json
    foreach ($tracked in $previous.processes) {
        $existing = Get-Process -Id $tracked.id -ErrorAction SilentlyContinue
        if ($existing -and $existing.StartTime.ToUniversalTime().Ticks.ToString() -eq $tracked.startTicks) {
            throw 'This project is already running. Use scripts/stop-dev.ps1 before restarting.'
        }
    }
}
$listeners = [System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
foreach ($port in @(8080,5173)) {
    if ($listeners | Where-Object { $_.Port -eq $port }) { throw "Port $port is occupied. Stop its existing service first." }
}
New-Item -ItemType Directory -Force -Path $runtimeDir | Out-Null
$ownedProcesses = @()
function Save-ProcessRegistry {
    @{ profile = $Profile; processes = $script:ownedProcesses } | ConvertTo-Json -Depth 4 |
        Set-Content -LiteralPath $registryFile -Encoding utf8
}
try {
    $backendProcess = Start-Process -FilePath $javaPath -ArgumentList @('-jar', ('"' + $jarPath + '"'), '--server.address=127.0.0.1', "--spring.profiles.active=$Profile") -WorkingDirectory (Join-Path $projectRoot 'backend') -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtimeDir 'backend.log') -RedirectStandardError (Join-Path $runtimeDir 'backend-error.log')
    $ownedProcesses += @{ id = $backendProcess.Id; startTicks = $backendProcess.StartTime.ToUniversalTime().Ticks.ToString() }
    Save-ProcessRegistry
    $frontendProcess = Start-Process -FilePath $env:ComSpec -ArgumentList @('/d','/c','npm.cmd run dev -- --host 127.0.0.1 --strictPort') -WorkingDirectory (Join-Path $projectRoot 'frontend') -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtimeDir 'frontend.log') -RedirectStandardError (Join-Path $runtimeDir 'frontend-error.log')
    $ownedProcesses += @{ id = $frontendProcess.Id; startTicks = $frontendProcess.StartTime.ToUniversalTime().Ticks.ToString() }
    Save-ProcessRegistry
    $ready = $false
    $deadline = [DateTime]::UtcNow.AddSeconds(120)
    while ([DateTime]::UtcNow -lt $deadline) {
        $backendProcess.Refresh(); $frontendProcess.Refresh()
        if ($backendProcess.HasExited -or $frontendProcess.HasExited) { throw "A service exited. Check logs in $runtimeDir" }
        try {
            $backendInfo = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/auth/info' -TimeoutSec 2
            $page = Invoke-WebRequest -Uri 'http://127.0.0.1:5173/' -TimeoutSec 2 -UseBasicParsing
            if ($backendInfo.code -eq 200 -and $page.StatusCode -eq 200) { $ready = $true; break }
        } catch {}
        Start-Sleep -Milliseconds 500
    }
    if (-not $ready) { throw "Startup timed out. Check logs in $runtimeDir" }
    Write-Output "Ready: http://127.0.0.1:5173/ (profile: $Profile)"
    Write-Output 'Stop with: .\scripts\stop-dev.ps1'
} catch {
    $failure = $_
    if (Test-Path -LiteralPath $registryFile) { & (Join-Path $PSScriptRoot 'stop-dev.ps1') }
    throw $failure
}


