$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$registryFile = Join-Path $projectRoot '.runtime/processes.json'
if (-not (Test-Path -LiteralPath $registryFile)) { Write-Output 'No tracked project services.'; return }
$registry = Get-Content -Raw -LiteralPath $registryFile | ConvertFrom-Json
function Stop-Descendants([int]$ParentId) {
    $children = Get-CimInstance Win32_Process -Filter "ParentProcessId=$ParentId" -ErrorAction SilentlyContinue
    foreach ($child in $children) {
        Stop-Descendants -ParentId ([int]$child.ProcessId)
        Stop-Process -Id $child.ProcessId -Force -ErrorAction SilentlyContinue
    }
}
foreach ($tracked in $registry.processes) {
    $owned = Get-Process -Id $tracked.id -ErrorAction SilentlyContinue
    if (-not $owned) { continue }
    if ($owned.StartTime.ToUniversalTime().Ticks.ToString() -ne $tracked.startTicks) {
        Write-Output "Skipped reused process ID: $($tracked.id)"; continue
    }
    Stop-Descendants -ParentId $owned.Id
    Stop-Process -Id $owned.Id -Force -ErrorAction SilentlyContinue
}
Remove-Item -LiteralPath $registryFile
Write-Output 'Tracked project services stopped.'

