$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$targetPath = Join-Path $projectRoot 'backend/config/local-secrets.properties'
if (Test-Path -LiteralPath $targetPath) {
    Write-Output "Configuration already exists; no changes made: $targetPath"
    exit 0
}
$template = Get-Content -Raw -Encoding utf8 -LiteralPath (Join-Path $projectRoot 'backend/config/local-secrets.properties.example')
function New-RandomValue([int]$Length) {
    $bytes = New-Object byte[] $Length
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    return [Convert]::ToBase64String($bytes)
}
$template = $template.Replace('JWT_SECRET=', ('JWT_SECRET=' + (New-RandomValue 48)))
$template = $template.Replace('ADMIN_PASSWORD=', ('ADMIN_PASSWORD=' + (New-RandomValue 18)))
$template = $template.Replace('STUDENT_PASSWORD=', ('STUDENT_PASSWORD=' + (New-RandomValue 18)))
[IO.File]::WriteAllText($targetPath,$template,(New-Object System.Text.UTF8Encoding($false)))
Write-Output "Created local configuration: $targetPath"
Write-Output 'Edit LLM_API_KEY and EMBED_API_KEY locally. Generated account passwords are in this file.'
Write-Output 'Then run: .\scripts\start-backend.ps1 -Profile local-ai'

